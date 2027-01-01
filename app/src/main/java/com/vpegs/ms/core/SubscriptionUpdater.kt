package com.vpegs.ms.core

import android.content.Context
import com.vpegs.ms.data.Prefs
import com.vpegs.ms.data.ServerNode
import com.vpegs.ms.data.Subscription
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Единый механизм обновления подписок для UI, Worker, launch и виджета.
 * Single-flight: повторные вызовы ждут текущую операцию и получают тот же результат.
 */
object SubscriptionUpdater {

    data class Result(
        val subId: String,
        val ok: Boolean,
        val serversCount: Int = 0,
        val error: String? = null,
        val opId: String = ""
    )

    private val lock = Any()
    private val inFlight = AtomicReference<CompletableFuture<List<Result>>?>(null)

    private fun client(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /** Ручное / авто / worker — один код. */
    fun updateAll(ctx: Context, onlyAutoUpdate: Boolean = true, source: String = "unknown"): List<Result> {
        // Join existing operation instead of skipping
        while (true) {
            val existing = inFlight.get()
            if (existing != null) {
                DebugLog.i("updateAll[$source] join in-flight")
                return try {
                    existing.get(120, TimeUnit.SECONDS)
                } catch (e: Exception) {
                    DebugLog.e("updateAll[$source] join failed", e)
                    emptyList()
                }
            }
            val future = CompletableFuture<List<Result>>()
            if (!inFlight.compareAndSet(null, future)) continue
            val opId = UUID.randomUUID().toString().take(8)
            return try {
                DebugLog.i("updateAll[$source] start op=$opId")
                val results = synchronized(lock) { doUpdateAll(ctx, onlyAutoUpdate, opId) }
                future.complete(results)
                DebugLog.i("updateAll[$source] done op=$opId ok=${results.count { it.ok }}/${results.size}")
                results
            } catch (e: Exception) {
                DebugLog.e("updateAll[$source] op=$opId", e)
                future.completeExceptionally(e)
                listOf(Result("", false, error = e.message, opId = opId))
            } finally {
                inFlight.compareAndSet(future, null)
            }
        }
    }

    fun updateOne(ctx: Context, sub: Subscription, source: String = "manual"): Result {
        val opId = UUID.randomUUID().toString().take(8)
        synchronized(lock) {
            val prevId = Prefs.loadSelectedId(ctx)
            val prevEp = Prefs.loadServers(ctx).firstOrNull { it.id == prevId }?.let { endpointKey(it) }
            val r = if (sub.id == BuiltInConfigSources.SUB_ID) {
                updateBuiltinLocked(ctx, opId)
            } else {
                updateOneLocked(ctx, sub, opId)
            }
            repairSelection(ctx, prevId, prevEp, opId)
            return r
        }
    }

    private fun doUpdateAll(ctx: Context, onlyAutoUpdate: Boolean, opId: String): List<Result> {
        val subs = Prefs.loadSubscriptions(ctx)
        val targets = if (onlyAutoUpdate) subs.filter { it.autoUpdate } else subs
        val prevSelectedId = Prefs.loadSelectedId(ctx)
        val allBefore = Prefs.loadServers(ctx)
        val prevSelected = allBefore.firstOrNull { it.id == prevSelectedId }
            ?: allBefore.firstOrNull { it.isSelected }
        val prevEndpoint = prevSelected?.let { endpointKey(it) }
        // Preserve latency map by endpoint
        val latencyByEp = allBefore.mapNotNull { s ->
            s.latencyMs?.let { endpointKey(s) to it }
        }.toMap()

        val out = mutableListOf<Result>()
        for (sub in targets) {
            out += try {
                if (sub.id == BuiltInConfigSources.SUB_ID) updateBuiltinLocked(ctx, opId)
                else updateOneLocked(ctx, sub, opId, latencyByEp)
            } catch (e: Exception) {
                DebugLog.e("op=$opId sub ${sub.name}", e)
                Result(sub.id, false, error = e.message, opId = opId)
            }
        }
        repairSelection(ctx, prevSelectedId, prevEndpoint, opId)
        return out
    }

    private fun updateOneLocked(
        ctx: Context,
        sub: Subscription,
        opId: String,
        latencyByEp: Map<String, Int> = emptyMap()
    ): Result {
        return try {
            DebugLog.i("op=$opId fetch sub=${sub.name.take(24)}")
            val fr = fetch(ctx, sub.url)
            val parsed = LinkParser.parseSubscriptionBody(fr.body, sub.id, sub.name)
            if (parsed.isEmpty()) {
                DebugLog.w("op=$opId sub ${sub.name}: empty parse — keep previous servers")
                return Result(sub.id, false, 0, "empty parse", opId)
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
                val lat = prev?.latencyMs ?: latencyByEp[key]
                item.node.copy(
                    id = id,
                    subscriptionId = sub.id,
                    isFavorite = prev?.isFavorite == true,
                    isSelected = id == selectedId || prev?.isSelected == true,
                    latencyMs = lat
                )
            }

            val configs = Prefs.loadConfigs(ctx).toMutableMap()
            oldServers.filter { it.subscriptionId == sub.id }.forEach { configs.remove(it.id) }
            parsed.forEachIndexed { idx, item ->
                val node = nodes[idx]
                configs[node.id] = item.configJson
                if (item.node.id != node.id) configs[item.node.id] = item.configJson
            }

            val merged = oldServers.filter { it.subscriptionId != sub.id } + nodes
            Prefs.saveServers(ctx, merged)
            Prefs.saveConfigs(ctx, configs)
            Prefs.saveSubscriptions(
                ctx,
                Prefs.loadSubscriptions(ctx).map {
                    if (it.id != sub.id) it
                    else it.copy(
                        serversCount = nodes.size,
                        lastUpdated = System.currentTimeMillis(),
                        uploadBytes = fr.upload,
                        downloadBytes = fr.download,
                        totalBytes = fr.total,
                        expireAt = fr.expire,
                        announce = fr.announce.ifBlank { it.announce }
                    )
                }
            )
            DebugLog.i("op=$opId sub ${sub.name}: nodes=${nodes.size} configs=${configs.size}")
            Result(sub.id, true, nodes.size, opId = opId)
        } catch (e: Exception) {
            DebugLog.e("op=$opId sub ${sub.name}", e)
            Result(sub.id, false, error = e.message, opId = opId)
        }
    }

    private fun updateBuiltinLocked(ctx: Context, opId: String): Result {
        return try {
            val http = client()
            var body: String? = null
            var lastErr: Exception? = null
            for (url in BuiltInConfigSources.candidateUrls()) {
                try {
                    DebugLog.i("op=$opId builtin fetch ${url.substringAfter("://").substringBefore("?")}")
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "VpEgs/2.4")
                        .header("Accept", "application/json, text/plain, */*")
                        .build()
                    body = http.newCall(req).execute().use { r ->
                        if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
                        r.body?.string().orEmpty()
                    }
                    if (!body.isNullOrBlank()) break
                } catch (e: Exception) {
                    lastErr = e
                    DebugLog.w("op=$opId builtin try fail: ${e.message}")
                }
            }
            if (body.isNullOrBlank()) {
                throw lastErr ?: IllegalStateException("empty builtin body")
            }
            val links = extractLinks(body).take(BuiltInConfigSources.MAX_SERVERS)
            if (links.isEmpty()) {
                DebugLog.w("op=$opId builtin empty — keep previous")
                return Result(BuiltInConfigSources.SUB_ID, false, 0, "empty builtin", opId)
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
            DebugLog.i("op=$opId builtin nodes=${nodes.size}")
            Result(BuiltInConfigSources.SUB_ID, true, nodes.size, opId = opId)
        } catch (e: Exception) {
            // Builtin failure must not break user subscriptions
            DebugLog.w("op=$opId builtin: ${e.message}")
            Result(BuiltInConfigSources.SUB_ID, false, error = e.message, opId = opId)
        }
    }

    private fun repairSelection(ctx: Context, prevId: String?, prevEndpoint: String?, opId: String) {
        val servers = Prefs.loadServers(ctx)
        val configs = Prefs.loadConfigs(ctx)
        if (servers.isEmpty()) return

        fun hasCfg(id: String) = !configs[id].isNullOrBlank()

        var pick = prevId?.let { id -> servers.firstOrNull { it.id == id && hasCfg(it.id) } }
        if (pick == null && !prevEndpoint.isNullOrBlank()) {
            pick = servers.firstOrNull { endpointKey(it) == prevEndpoint && hasCfg(it.id) }
        }
        if (pick == null) {
            pick = servers.firstOrNull { it.isSelected && hasCfg(it.id) }
        }
        // Never pick random "Unknown" without config
        if (pick == null) {
            pick = servers.firstOrNull { hasCfg(it.id) && !it.name.contains("Unknown", true) }
                ?: servers.firstOrNull { hasCfg(it.id) }
        }
        if (pick != null) {
            Prefs.saveSelectedId(ctx, pick.id)
            Prefs.saveServers(ctx, servers.map { it.copy(isSelected = it.id == pick.id) })
            DebugLog.i("op=$opId selection → ${pick.name.take(40)} (${pick.id.take(8)})")
        } else {
            DebugLog.w("op=$opId selection repair: no server with config")
        }
    }

    private fun endpointKey(s: ServerNode) =
        "${s.address.lowercase()}|${s.port}|${s.protocol.name}"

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
            listOf("INCY/3.7.0", "Happ/1.0", "Happ/3.0.0", "v2rayNG/1.8.19", "VpEgs/2.7.5")
        } else {
            listOf("Happ/1.0", "Happ/1.0.0", "Happ/3.0.0", "v2rayNG/1.8.19", "clash-meta/1.0", "VpEgs/2.7.5")
        }
        var last: Exception? = null
        for (ua in agents) {
            try {
                val rb = Request.Builder().url(url)
                    .header("User-Agent", ua)
                    .header("Accept", "*/*")
                hwidHeaders.forEach { (k, v) -> rb.header(k, v) }
                client().newCall(rb.build()).execute().use { resp ->
                    val code = resp.code
                    if (code == 401) throw IllegalStateException("HTTP 401 auth")
                    if (code == 530) throw IllegalStateException("HTTP 530 origin down")
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP $code")
                    val body = resp.body?.string().orEmpty()
                    if (body.isBlank()) throw IllegalStateException("empty body")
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
                val msg = e.message.orEmpty()
                // Don't retry auth failures with other UAs endlessly for same host
                if (msg.contains("401") || msg.contains("530")) break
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
