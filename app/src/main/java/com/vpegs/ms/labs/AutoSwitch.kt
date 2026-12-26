package com.vpegs.ms.labs

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.vpegs.ms.core.DebugLog
import com.vpegs.ms.data.Prefs
import com.vpegs.ms.data.ServerNode
import com.vpegs.ms.vpn.VpEgsVpnService
import kotlinx.coroutines.*
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

/** Persisted AutoSwitch settings (defaults: OFF). */
object AutoSwitchPrefs {
    private const val P = "as_"

    fun enabled(ctx: Context) = Prefs.spPublic(ctx).getBoolean(P + "on", false)
    fun setEnabled(ctx: Context, v: Boolean) =
        Prefs.spPublic(ctx).edit().putBoolean(P + "on", v).apply()

    /** Interval seconds 10..3600, default 60 */
    fun intervalSec(ctx: Context) =
        Prefs.spPublic(ctx).getInt(P + "interval", 60).coerceIn(10, 3600)
    fun setIntervalSec(ctx: Context, v: Int) =
        Prefs.spPublic(ctx).edit().putInt(P + "interval", v.coerceIn(10, 3600)).apply()

    /** all | current_sub | favorites */
    fun scope(ctx: Context) = Prefs.spPublic(ctx).getString(P + "scope", "all") ?: "all"
    fun setScope(ctx: Context, v: String) =
        Prefs.spPublic(ctx).edit().putString(P + "scope", v).apply()

    /** Min ping advantage ms to switch, default 25 */
    fun thresholdMs(ctx: Context) =
        Prefs.spPublic(ctx).getInt(P + "threshold", 25).coerceIn(5, 500)
    fun setThresholdMs(ctx: Context, v: Int) =
        Prefs.spPublic(ctx).edit().putInt(P + "threshold", v.coerceIn(5, 500)).apply()

    /** Failures before considering current bad, default 2 */
    fun failCount(ctx: Context) =
        Prefs.spPublic(ctx).getInt(P + "fails", 2).coerceIn(1, 10)
    fun setFailCount(ctx: Context, v: Int) =
        Prefs.spPublic(ctx).edit().putInt(P + "fails", v.coerceIn(1, 10)).apply()

    /** Cooldown between switches sec, default 120 */
    fun cooldownSec(ctx: Context) =
        Prefs.spPublic(ctx).getInt(P + "cooldown", 120).coerceIn(30, 3600)
    fun setCooldownSec(ctx: Context, v: Int) =
        Prefs.spPublic(ctx).edit().putInt(P + "cooldown", v.coerceIn(30, 3600)).apply()

    fun excludedIds(ctx: Context): Set<String> =
        Prefs.spPublic(ctx).getStringSet(P + "exclude", emptySet()) ?: emptySet()
    fun setExcludedIds(ctx: Context, ids: Set<String>) =
        Prefs.spPublic(ctx).edit().putStringSet(P + "exclude", HashSet(ids)).apply()

    fun switchCount(ctx: Context) = Prefs.spPublic(ctx).getInt(P + "switch_n", 0)
    fun incSwitchCount(ctx: Context) {
        val n = switchCount(ctx) + 1
        Prefs.spPublic(ctx).edit().putInt(P + "switch_n", n).apply()
    }

    fun appendHistory(ctx: Context, line: String) {
        val sp = Prefs.spPublic(ctx)
        val prev = sp.getString(P + "history", "") ?: ""
        val lines = (line + "\n" + prev).lines().filter { it.isNotBlank() }.take(40)
        sp.edit().putString(P + "history", lines.joinToString("\n")).apply()
    }

    fun history(ctx: Context): List<String> =
        (Prefs.spPublic(ctx).getString(P + "history", "") ?: "")
            .lines().filter { it.isNotBlank() }
}

data class ProbeResult(val id: String, val latencyMs: Int, val ok: Boolean)

/**
 * Background auto server switch. Single loop; off by default.
 * Does not rewrite VPN core — uses callbacks provided by host.
 */
object AutoSwitchEngine {
    private val running = AtomicBoolean(false)
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile var status: String = "Выкл"
    @Volatile var lastCheckAt: Long = 0L
    @Volatile var lastBestName: String = "—"
    @Volatile var lastBestPing: Int = -1
    @Volatile var checkedCount: Int = 0
    @Volatile var lastReason: String = "—"
    private var lastSwitchElapsed: Long = 0L
    private var currentFailStreak: Int = 0

    fun isRunning() = running.get()

    fun stop() {
        running.set(false)
        job?.cancel()
        job = null
        status = "Выкл"
        DebugLog.i("autoswitch: stop")
    }

    /**
     * @param listProviders servers + config presence filter done by host
     * @param onSwitch called on Main with chosen server id; host performs reconnect
     */
    fun start(
        ctx: Context,
        listProviders: () -> List<ServerNode>,
        currentId: () -> String?,
        configs: (String) -> String?,
        onSwitch: suspend (ServerNode, reason: String) -> Boolean
    ) {
        if (!AutoSwitchPrefs.enabled(ctx)) {
            stop()
            return
        }
        if (!running.compareAndSet(false, true)) return
        status = "Запуск…"
        job = scope.launch {
            DebugLog.i("autoswitch: loop start")
            while (isActive && running.get() && AutoSwitchPrefs.enabled(ctx)) {
                try {
                    if (!VpEgsVpnService.isConnected) {
                        status = "Ожидание VPN"
                        currentFailStreak = 0
                        delay(3000)
                        continue
                    }
                    status = "Проверка…"
                    val interval = AutoSwitchPrefs.intervalSec(ctx) * 1000L
                    val threshold = AutoSwitchPrefs.thresholdMs(ctx)
                    val cooldown = AutoSwitchPrefs.cooldownSec(ctx) * 1000L
                    val needFails = AutoSwitchPrefs.failCount(ctx)
                    val excluded = AutoSwitchPrefs.excludedIds(ctx)
                    val scopeMode = AutoSwitchPrefs.scope(ctx)

                    var servers = listProviders()
                    when (scopeMode) {
                        "favorites" -> servers = servers.filter { it.isFavorite }
                        "current_sub" -> {
                            val cur = currentId()?.let { id -> servers.find { it.id == id }?.subscriptionId }
                            if (cur != null) servers = servers.filter { it.subscriptionId == cur }
                        }
                    }
                    servers = servers.filter { it.id !in excluded && !configs(it.id).isNullOrBlank() }
                    checkedCount = servers.size

                    val probes = mutableListOf<ProbeResult>()
                    for (s in servers.take(40)) {
                        if (!isActive || !running.get()) break
                        val ms = tcpProbe(s.address, s.port)
                        probes += ProbeResult(s.id, ms ?: -1, ms != null)
                    }
                    lastCheckAt = System.currentTimeMillis()

                    val curId = currentId()
                    val curProbe = probes.find { it.id == curId }
                    val curMs = curProbe?.latencyMs ?: -1
                    if (curProbe != null && !curProbe.ok) currentFailStreak++ else currentFailStreak = 0

                    val ranked = probes.filter { it.ok }
                        .map { p ->
                            val score = SmartServerSelector.score(listOf(p.latencyMs, p.latencyMs)).score
                            p to score
                        }
                        .sortedBy { it.second }

                    val best = ranked.firstOrNull()?.first
                    if (best != null) {
                        val node = servers.find { it.id == best.id }
                        lastBestName = node?.name ?: best.id.take(8)
                        lastBestPing = best.latencyMs
                    }

                    val nowEl = SystemClock.elapsedRealtime()
                    val cooled = nowEl - lastSwitchElapsed >= cooldown
                    var shouldSwitch = false
                    var reason = ""

                    if (best != null && best.id != curId && cooled) {
                        if (curMs < 0 || currentFailStreak >= needFails) {
                            shouldSwitch = true
                            reason = "текущий недоступен (fails=$currentFailStreak)"
                        } else if (best.latencyMs >= 0 && curMs - best.latencyMs >= threshold) {
                            shouldSwitch = true
                            reason = "лучше на ${curMs - best.latencyMs}ms (≥$threshold)"
                        }
                    }

                    if (shouldSwitch && best != null) {
                        val node = servers.find { it.id == best.id }
                        if (node != null) {
                            status = "Переключение → ${node.name}"
                            lastReason = reason
                            val ok = try {
                                onSwitch(node, reason)
                            } catch (e: Exception) {
                                DebugLog.e("autoswitch switch", e)
                                false
                            }
                            if (ok) {
                                lastSwitchElapsed = SystemClock.elapsedRealtime()
                                currentFailStreak = 0
                                AutoSwitchPrefs.incSwitchCount(ctx)
                                val line = "${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())}: ${curId?.take(6)} → ${node.name} ($reason)"
                                AutoSwitchPrefs.appendHistory(ctx, line)
                                status = "Переключено: ${node.name}"
                            } else {
                                status = "Сбой переключения"
                            }
                        }
                    } else {
                        status = when {
                            best == null -> "Нет доступных"
                            else -> "OK · best ${lastBestName} ${lastBestPing}ms"
                        }
                    }

                    delay(interval)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    DebugLog.e("autoswitch loop", e)
                    status = "Ошибка: ${e.message?.take(40)}"
                    delay(5000)
                }
            }
            running.set(false)
            status = "Выкл"
            DebugLog.i("autoswitch: loop end")
        }
    }

    private fun tcpProbe(host: String, port: Int, timeoutMs: Int = 2500): Int? {
        if (host.isBlank() || port <= 0) return null
        return try {
            val t0 = SystemClock.elapsedRealtime()
            Socket().use { s ->
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(host, port), timeoutMs)
            }
            (SystemClock.elapsedRealtime() - t0).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            null
        }
    }

    /** One-shot scan without switch. */
    suspend fun scanNow(
        servers: List<ServerNode>,
        configs: (String) -> String?
    ): List<ProbeResult> = withContext(Dispatchers.IO) {
        servers.filter { !configs(it.id).isNullOrBlank() }.take(50).map { s ->
            val ms = tcpProbe(s.address, s.port)
            ProbeResult(s.id, ms ?: -1, ms != null)
        }
    }
}
