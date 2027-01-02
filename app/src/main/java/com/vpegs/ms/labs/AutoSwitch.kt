package com.vpegs.ms.labs

import android.content.Context
import android.os.SystemClock
import com.vpegs.ms.core.DebugLog
import com.vpegs.ms.data.Prefs
import com.vpegs.ms.data.ServerNode
import com.vpegs.ms.vpn.VpEgsVpnService
import kotlinx.coroutines.*
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Persisted AutoSwitch settings (defaults: OFF). */
object AutoSwitchPrefs {
    private const val P = "as_"

    fun enabled(ctx: Context) = Prefs.spPublic(ctx).getBoolean(P + "on", false)
    fun setEnabled(ctx: Context, v: Boolean) =
        Prefs.spPublic(ctx).edit().putBoolean(P + "on", v).apply()

    fun intervalSec(ctx: Context) =
        Prefs.spPublic(ctx).getInt(P + "interval", 60).coerceIn(10, 3600)
    fun setIntervalSec(ctx: Context, v: Int) {
        Prefs.spPublic(ctx).edit().putInt(P + "interval", v.coerceIn(10, 3600)).apply()
        AutoSwitchEngine.notifySettingsChanged()
    }

    fun scope(ctx: Context) = Prefs.spPublic(ctx).getString(P + "scope", "all") ?: "all"
    fun setScope(ctx: Context, v: String) {
        Prefs.spPublic(ctx).edit().putString(P + "scope", v).apply()
        AutoSwitchEngine.notifySettingsChanged()
    }

    fun thresholdMs(ctx: Context) =
        Prefs.spPublic(ctx).getInt(P + "threshold", 25).coerceIn(5, 500)
    fun setThresholdMs(ctx: Context, v: Int) {
        Prefs.spPublic(ctx).edit().putInt(P + "threshold", v.coerceIn(5, 500)).apply()
        AutoSwitchEngine.notifySettingsChanged()
    }

    fun failCount(ctx: Context) =
        Prefs.spPublic(ctx).getInt(P + "fails", 2).coerceIn(1, 10)
    fun setFailCount(ctx: Context, v: Int) {
        Prefs.spPublic(ctx).edit().putInt(P + "fails", v.coerceIn(1, 10)).apply()
        AutoSwitchEngine.notifySettingsChanged()
    }

    fun cooldownSec(ctx: Context) =
        Prefs.spPublic(ctx).getInt(P + "cooldown", 120).coerceIn(30, 3600)
    fun setCooldownSec(ctx: Context, v: Int) {
        Prefs.spPublic(ctx).edit().putInt(P + "cooldown", v.coerceIn(30, 3600)).apply()
        AutoSwitchEngine.notifySettingsChanged()
    }

    fun excludedIds(ctx: Context): Set<String> =
        Prefs.spPublic(ctx).getStringSet(P + "exclude", emptySet()) ?: emptySet()
    fun setExcludedIds(ctx: Context, ids: Set<String>) {
        Prefs.spPublic(ctx).edit().putStringSet(P + "exclude", HashSet(ids)).apply()
        AutoSwitchEngine.notifySettingsChanged()
    }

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
 * Single-loop AutoSwitch. Prefs re-read every cycle; settings change wakes sleep early.
 */
object AutoSwitchEngine {
    private val running = AtomicBoolean(false)
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settingsGen = AtomicInteger(0)

    @Volatile var status: String = "Выкл"
    @Volatile var lastCheckAt: Long = 0L
    @Volatile var lastBestName: String = "—"
    @Volatile var lastBestPing: Int = -1
    @Volatile var checkedCount: Int = 0
    @Volatile var lastReason: String = "—"
    private var lastSwitchElapsed: Long = 0L
    private var currentFailStreak: Int = 0

    fun isRunning() = running.get()

    /** Call after any pref change so the loop reloads config / shortens wait. */
    fun notifySettingsChanged() {
        settingsGen.incrementAndGet()
        DebugLog.i("autoswitch: settings changed gen=${settingsGen.get()}")
    }

    fun stop() {
        running.set(false)
        settingsGen.incrementAndGet()
        job?.cancel()
        job = null
        status = "Выкл"
        DebugLog.i("autoswitch: stop")
    }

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
        if (!running.compareAndSet(false, true)) {
            // already running — just refresh settings
            notifySettingsChanged()
            return
        }
        status = "Запуск…"
        job = scope.launch {
            DebugLog.i("autoswitch: loop start")
            while (isActive && running.get() && AutoSwitchPrefs.enabled(ctx)) {
                val genAtStart = settingsGen.get()
                try {
                    if (!VpEgsVpnService.isConnected) {
                        status = "Ожидание VPN"
                        currentFailStreak = 0
                        interruptibleDelay(3000L, genAtStart)
                        continue
                    }
                    status = "Проверка…"
                    // Always read live prefs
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
                        if (settingsGen.get() != genAtStart) break // settings changed mid-scan
                        val ms = tcpProbe(s.address, s.port)
                        probes += ProbeResult(s.id, ms ?: -1, ms != null)
                    }
                    lastCheckAt = System.currentTimeMillis()

                    // Drop results if settings changed during scan
                    if (settingsGen.get() != genAtStart) {
                        status = "Настройки обновлены"
                        continue
                    }

                    val curId = currentId()
                    val curProbe = probes.find { it.id == curId }
                    val curMs = curProbe?.latencyMs ?: -1
                    if (curProbe != null && !curProbe.ok) currentFailStreak++ else currentFailStreak = 0

                    val ranked = probes.filter { it.ok && it.latencyMs > 0 }
                        // Prefer realistic RTT: if ms < 5, push score up (worse) unless all are low
                        .map { p ->
                            val adj = if (p.latencyMs in 1..4) p.latencyMs + 80 else p.latencyMs
                            val score = SmartServerSelector.score(listOf(adj, adj)).score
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
                        // MANUAL lock: never switch if user disabled AutoSwitch mid-loop
                        if (!AutoSwitchPrefs.enabled(ctx) || !running.get()) {
                            status = "Выкл"
                            break
                        }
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

                    interruptibleDelay(interval, genAtStart)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    DebugLog.e("autoswitch loop", e)
                    status = "Ошибка: ${e.message?.take(40)}"
                    interruptibleDelay(5000L, genAtStart)
                }
            }
            running.set(false)
            status = "Выкл"
            DebugLog.i("autoswitch: loop end")
        }
    }

    /** Sleep up to [ms], but wake early if settingsGen changes. */
    private suspend fun interruptibleDelay(ms: Long, genAtStart: Int) {
        val step = 500L
        var left = ms
        while (left > 0 && running.get()) {
            if (settingsGen.get() != genAtStart) return
            val d = minOf(step, left)
            delay(d)
            left -= d
        }
    }

    private fun tcpProbe(host: String, port: Int, timeoutMs: Int = 2500): Int? {
        val r = com.vpegs.ms.core.PingEngine.tcpPing(host, port, timeoutMs)
        // Do not treat SUSPICIOUS sub-5ms as best candidate alone
        return r.tcpMs
    }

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
