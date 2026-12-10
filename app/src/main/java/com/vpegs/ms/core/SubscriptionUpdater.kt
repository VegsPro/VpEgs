package com.vpegs.ms.core

import android.content.Context
import com.vpegs.ms.data.Prefs
import com.vpegs.ms.data.ServerNode
import com.vpegs.ms.data.Subscription
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Shared subscription refresh for UI + WorkManager background.
 * Updates servers, configs, traffic limits and announce from remote URL.
 */
object SubscriptionUpdater {

    data class Result(
        val subId: String,
        val ok: Boolean,
        val serversCount: Int = 0,
        val error: String? = null
    )

    private fun client(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun updateAll(ctx: Context, onlyAutoUpdate: Boolean = true): List<Result> {
        val subs = Prefs.loadSubscriptions(ctx)
        val targets = if (onlyAutoUpdate) subs.filter { it.autoUpdate } else subs
        val out = mutableListOf<Result>()
        for (sub in targets) {
            out += if (sub.id == BuiltInConfigSources.SUB_ID) {
                updateBuiltin(ctx)
            } else {
                updateOne(ctx, sub)
            }
        }
        return out
    }

    fun updateOne(ctx: Context, sub: Subscription): Result {
        return try {
            if (sub.id == BuiltInConfigSources.SUB_ID) return updateBuiltin(ctx)
            val fr = fetch(ctx, sub.url)
            val parsed = LinkParser.parseSubscriptionBody(fr.body, sub.id, sub.name)
            // Keep favorite / selection flags where possible
            val oldServers = Prefs.loadServers(ctx)
            val oldByKey = oldServers
                .filter { it.subscriptionId == sub.id }
                .associateBy { "${it.address}:${it.port}|${it.protocol.name}" }
            val selectedId = Prefs.loadSelectedId(ctx)
            val nodes = parsed.map { item ->
                val key = "${item.node.address}:${item.node.port}|${item.node.protocol.name}"
                val prev = oldByKey[key]
                // Prefer stable id from parser; keep previous id if match (legacy random ids)
                val id = prev?.id ?: item.node.id
                item.node.copy(
                    id = id,
                    subscriptionId = sub.id,
                    isFavorite = prev?.isFavorite == true,
                    isSelected = id == selectedId || prev?.isSelected == true
                )
            }
            val configs = Prefs.loadConfigs(ctx).toMutableMap()
            oldServers.filter { it.subscriptionId == sub.id }.forEach { configs.remove(it.id) }
            // Map configs by final node id
            parsed.forEachIndexed { idx, item ->
                val node = nodes.getOrNull(idx) ?: return@forEachIndexed
                configs[node.id] = item.configJson
            }
            // Also key by parser stable id
            parsed.forEach { configs[it.node.id] = it.configJson }

            val otherServers = oldServers.filter { it.subscriptionId != sub.id }
            val merged = otherServers + nodes
            Prefs.saveServers(ctx, merged)
            Prefs.saveConfigs(ctx, configs)

            // Keep selection pointing at a real server with config
            val newSelected = nodes.firstOrNull { it.isSelected }
                ?: nodes.firstOrNull { it.id == selectedId }
                ?: merged.firstOrNull { it.id == selectedId }
            if (newSelected != null) {
                Prefs.saveSelectedId(ctx, newSelected.id)
                DebugLog.i("sub ${sub.name}: selected → ${newSelected.name} (${newSelected.id.take(8)})")
            } else {
                DebugLog.w("sub ${sub.name}: no selected after update (${nodes.size} nodes)")
            }
            DebugLog.i("sub ${sub.name}: updated ${nodes.size} servers, configs=${configs.size}")

            val updatedSub = sub.copy(
                serversCount = nodes.size,
                lastUpdated = System.currentTimeMillis(),
                uploadBytes = fr.upload,
                downloadBytes = fr.download,
                totalBytes = fr.total,
                expireAt = fr.expire,
                announce = fr.announce.ifBlank { sub.announce }
            )
            val newSubs = Prefs.loadSubscriptions(ctx).map {
                if (it.id == sub.id) updatedSub else it
            }
            Prefs.saveSubscriptions(ctx, newSubs)
            Result(sub.id, true, nodes.size)
        } catch (e: Exception) {
            Result(sub.id, false, error = e.message)
        }
    }

    fun updateBuiltin(ctx: Context): Result {
        return try {
            val http = client()
            val url = BuiltInConfigSources.resolveDownloadUrl(http)
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "VpEgs/1.0")
                .header("Accept", "application/json, text/plain, */*")
                .build()
            val body = http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
                r.body?.string().orEmpty()
            }
            val links = extractLinks(body).take(BuiltInConfigSources.MAX_SERVERS)
            val parsed = LinkParser.parseSubscriptionBody(
                links.joinToString("\n"),
                BuiltInConfigSources.SUB_ID,
                BuiltInConfigSources.SUB_NAME
            )
            val oldServers = Prefs.loadServers(ctx)
            val configs = Prefs.loadConfigs(ctx).toMutableMap()
            oldServers.filter { it.subscriptionId == BuiltInConfigSources.SUB_ID }
                .forEach { configs.remove(it.id) }
            val nodes = parsed.map { it.node.copy(subscriptionId = BuiltInConfigSources.SUB_ID) }
            parsed.forEach { configs[it.node.id] = it.configJson }
            Prefs.saveServers(ctx, oldServers.filter { it.subscriptionId != BuiltInConfigSources.SUB_ID } + nodes)
            Prefs.saveConfigs(ctx, configs)
            val subs = Prefs.loadSubscriptions(ctx).map {
                if (it.id == BuiltInConfigSources.SUB_ID) it.copy(
                    serversCount = nodes.size,
                    lastUpdated = System.currentTimeMillis(),
                    announce = "VpEgs Config ⭐ · ${nodes.size} серверов",
                    url = BuiltInConfigSources.SUB_URL
                ) else it
            }
            Prefs.saveSubscriptions(ctx, subs)
            Result(BuiltInConfigSources.SUB_ID, true, nodes.size)
        } catch (e: Exception) {
            Result(BuiltInConfigSources.SUB_ID, false, error = e.message)
        }
    }

    private data class Fetch(
        val body: String,
        val upload: Long = 0,
        val download: Long = 0,
        val total: Long = 0,
        val expire: Long = 0,
        val announce: String = ""
    )

    private fun fetch(ctx: Context, url: String): Fetch {
        if (url.startsWith("vless://") || url.startsWith("vmess://") ||
            url.startsWith("trojan://") || url.startsWith("ss://")
        ) return Fetch(body = url)

        val hwidOn = Prefs.loadSendHwid(ctx)
        val hwidHeaders = if (hwidOn) HwidHelper.requestHeaders(ctx) else emptyMap()
        val agents = if (hwidOn) {
            listOf("INCY/3.7.0", "Happ/1.0", "v2rayNG/1.8.19")
        } else {
            listOf("Happ/1.0", "Happ/1.0.0", "v2rayNG/1.8.19")
        }
        var last: Exception? = null
        for (ua in agents) {
            try {
                val rb = Request.Builder().url(url)
                    .header("User-Agent", ua)
                    .header("Accept", "*/*")
                hwidHeaders.forEach { (k, v) -> rb.header(k, v) }
                client().newCall(rb.build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    if (body.isBlank()) throw IllegalStateException("empty")
                    var up = 0L; var down = 0L; var total = 0L; var exp = 0L
                    val ui = resp.header("subscription-userinfo")
                        ?: resp.header("Subscription-Userinfo")
                    if (ui != null) {
                        ui.split(";").forEach { part ->
                            val kv = part.trim().split("=")
                            if (kv.size == 2) {
                                val v = kv[1].trim().toLongOrNull() ?: 0L
                                when (kv[0].trim().lowercase()) {
                                    // store expire as Unix seconds (same as ViewModel)
                                    "upload" -> up = v
                                    "download" -> down = v
                                    "total" -> total = v
                                    "expire" -> exp = v
                                }
                            }
                        }
                    }
                    fun hdr(name: String) =
                        resp.header(name) ?: resp.header(name.lowercase()) ?: ""
                    // Decode base64 announce / title — raw base64 was shown as "error" in UI
                    val announce = SubMeta.decodeHeader(hdr("announce"))
                        .ifBlank { SubMeta.decodeHeader(hdr("profile-title")) }
                    return Fetch(body, up, down, total, exp, announce)
                }
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IllegalStateException("fetch failed")
    }

    private fun extractLinks(body: String): List<String> {
        val trimmed = body.trim()
        if (trimmed.startsWith("{")) {
            try {
                val obj = JSONObject(trimmed)
                val arr = obj.optJSONArray("configs")
                    ?: obj.optJSONArray("servers")
                    ?: obj.optJSONArray("list")
                if (arr != null) {
                    val out = ArrayList<String>(arr.length())
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i).trim()
                        if (s.isNotEmpty()) out.add(s)
                    }
                    if (out.isNotEmpty()) return out
                }
            } catch (_: Exception) {}
        }
        return trimmed.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }
}
