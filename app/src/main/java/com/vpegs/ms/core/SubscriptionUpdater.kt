package com.vpegs.ms.core

import android.content.Context
import com.vpegs.ms.data.Prefs
import com.vpegs.ms.data.ServerNode
import com.vpegs.ms.data.Subscription
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shared subscription refresh for UI + WorkManager background.
 * Single-flight: concurrent callers share one in-flight update.
 */
object SubscriptionUpdater {

    data class Result(
        val subId: String,
        val ok: Boolean,
        val serversCount: Int = 0,
        val error: String? = null
    )

    private val lock = Any()
    private val running = AtomicBoolean(false)

    private fun client(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * @return empty list if another update is already running (caller should not wipe UI).
     */
    fun updateAll(ctx: Context, onlyAutoUpdate: Boolean = true): List<Result> {
        if (!running.compareAndSet(false, true)) {
            DebugLog.w("updateAll skipped — already running")
            return emptyList()
        }
        return try {
            synchronized(lock) {
                val subs = Prefs.loadSubscriptions(ctx)
                val targets = if (onlyAutoUpdate) subs.filter { it.autoUpdate } else subs
                val out = mutableListOf<Result>()
                // Remember selection endpoint before any mutation
                val prevSelectedId = Prefs.loadSelectedId(ctx)
                val allBefore = Prefs.loadServers(ctx)
                val prevSelected = allBefore.firstOrNull { it.id == prevSelectedId }
                    ?: allBefore.firstOrNull { it.isSelected }
                val prevEndpoint = prevSelected?.let { "${it.address}|${it.port}|${it.protocol.name}" }

                for (sub in targets) {
                    out += if (sub.id == BuiltInConfigSources.SUB_ID) {
                        updateBuiltinLocked(ctx)
                    } else {
                        updateOneLocked(ctx, sub)
                    }
                }

                // Final selection repair across all subs
                repairSelection(ctx, prevSelectedId, prevEndpoint)
                out
            }
        } finally {
            running.set(false)
        }
    }

    fun updateOne(ctx: Context, sub: Subscription): Result {
        synchronized(lock) {
            val prevSelectedId = Prefs.loadSelectedId(ctx)
            val prev = Prefs.loadServers(ctx).firstOrNull { it.id == prevSelectedId }
            val endpoint = prev?.let { "${it.address}|${it.port}|${it.protocol.name}" }
            val r = if (sub.id == BuiltInConfigSources.SUB_ID) updateBuiltinLocked(ctx)
            else updateOneLocked(ctx, sub)
            repairSelection(ctx, prevSelectedId, endpoint)
            return r
        }
    }

    private fun updateOneLocked(ctx: Context, sub: Subscription): Result {
        return try {
            val fr = fetch(ctx, sub.url)
            val parsed = LinkParser.parseSubscriptionBody(fr.body, sub.id, sub.name)
            if (parsed.isEmpty()) {
                DebugLog.w("sub ${sub.name}: parse returned 0 nodes (body ${fr.body.length} chars)")
                // Do NOT wipe existing servers on empty parse
                return Result(sub.id, false, 0, "empty parse")
            }

            val oldServers = Prefs.loadServers(ctx)
            val oldByKey = oldServers
                .filter { it.subscriptionId == sub.id }
                .associateBy { endpointKey(it) }
            val selectedId = Prefs.loadSelectedId(ctx)

            val nodes = parsed.map { item ->
                val key = endpointKey(item.node)
                val prev = oldByKey[key]
                val id = prev?.id ?: item.node.id
                item.node.copy(
                    id = id,
                    subscriptionId = sub.id,
                    isFavorite = prev?.isFavorite == true,
                    isSelected = id == selectedId || prev?.isSelected == true ||
                        (prev != null && prev.id == selectedId)
                )
            }

            val configs = Prefs.loadConfigs(ctx).toMutableMap()
            // Remove only configs for servers we're replacing
            oldServers.filter { it.subscriptionId == sub.id }.forEach { configs.remove(it.id) }
            parsed.forEachIndexed { idx, item ->
                val node = nodes[idx]
                configs[node.id] = item.configJson
                // also store under parser id if different
                if (item.node.id != node.id) configs[item.node.id] = item.configJson
            }

            val otherServers = oldServers.filter { it.subscriptionId != sub.id }
            val merged = otherServers + nodes
            Prefs.saveServers(ctx, merged)
            Prefs.saveConfigs(ctx, configs)

            val updatedSub = sub.copy(
                serversCount = nodes.size,
                lastUpdated = System.currentTimeMillis(),
                uploadBytes = fr.upload,
                downloadBytes = fr.download,
                totalBytes = fr.total,
                expireAt = fr.expire,
                announce = fr.announce.ifBlank { sub.announce }
            )
            Prefs.saveSubscriptions(
                ctx,
                Prefs.loadSubscriptions(ctx).map { if (it.id == sub.id) updatedSub else it }
            )

            val sel = nodes.firstOrNull { it.isSelected }
            DebugLog.i(
                "sub ${sub.name}: updated ${nodes.size} servers, configs=${configs.size}" +
                    if (sel != null) ", selected=${sel.name}" else ""
            )
            Result(sub.id, true, nodes.size)
        } catch (e: Exception) {
            DebugLog.e("sub ${sub.name}: ${e.message}")
            Result(sub.id, false, error = e.message)
        }
    }

    private fun updateBuiltinLocked(ctx: Context): Result {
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
            if (links.isEmpty()) {
                DebugLog.w("builtin: 0 links — keep previous servers")
                return Result(BuiltInConfigSources.SUB_ID, false, 0, "empty builtin")
            }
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
            Prefs.saveServers(
                ctx,
                oldServers.filter { it.subscriptionId != BuiltInConfigSources.SUB_ID } + nodes
            )
            Prefs.saveConfigs(ctx, configs)
            Prefs.saveSubscriptions(
                ctx,
                Prefs.loadSubscriptions(ctx).map {
                    if (it.id == BuiltInConfigSources.SUB_ID) it.copy(
                        serversCount = nodes.size,
                        lastUpdated = System.currentTimeMillis(),
                        announce = "VpEgs Config ⭐ · ${nodes.size} серверов",
                        url = BuiltInConfigSources.SUB_URL
                    ) else it
                }
            )
            DebugLog.i("builtin: ${nodes.size} servers")
            Result(BuiltInConfigSources.SUB_ID, true, nodes.size)
        } catch (e: Exception) {
            DebugLog.w("builtin: ${e.message}")
            Result(BuiltInConfigSources.SUB_ID, false, error = e.message)
        }
    }

    private fun repairSelection(ctx: Context, prevId: String?, prevEndpoint: String?) {
        val servers = Prefs.loadServers(ctx)
        val configs = Prefs.loadConfigs(ctx)
        if (servers.isEmpty()) return

        fun hasCfg(id: String) = !configs[id].isNullOrBlank()

        var pick = prevId?.let { id -> servers.firstOrNull { it.id == id && hasCfg(it.id) } }
        if (pick == null && prevEndpoint != null) {
            pick = servers.firstOrNull { endpointKey(it) == prevEndpoint && hasCfg(it.id) }
        }
        if (pick == null) {
            pick = servers.firstOrNull { it.isSelected && hasCfg(it.id) }
        }
        if (pick == null) {
            pick = servers.firstOrNull { hasCfg(it.id) }
        }
        if (pick != null) {
            Prefs.saveSelectedId(ctx, pick.id)
            // mark isSelected flags
            val fixed = servers.map { it.copy(isSelected = it.id == pick.id) }
            Prefs.saveServers(ctx, fixed)
            DebugLog.i("selection repaired → ${pick.name} (${pick.id.take(8)})")
        } else {
            DebugLog.w("selection repair failed — no server with config")
        }
    }

    private fun endpointKey(s: ServerNode) =
        "${s.address}|${s.port}|${s.protocol.name}"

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
