package com.vpegs.ms.labs

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import com.vpegs.ms.BuildConfig
import com.vpegs.ms.core.DebugLog
import com.vpegs.ms.data.ConnState
import com.vpegs.ms.viewmodel.MainViewModel
import com.vpegs.ms.vpn.VpEgsVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ConsoleLine(val text: String, val kind: Kind = Kind.Normal) {
    enum class Kind { Normal, Cmd, Ok, Warn, Err, Sys, Dim }
}

/**
 * Safe internal command console — no shell, no secrets.
 */
object ServerModConsole {
    private val sessionHistory = mutableListOf<String>()

    fun history(): List<String> = sessionHistory.toList()
    fun clearHistory() { sessionHistory.clear() }

    suspend fun execute(raw: String, vm: MainViewModel, ctx: Context): List<ConsoleLine> {
        val line = raw.trim()
        if (line.isEmpty()) return emptyList()
        sessionHistory.add(line)
        if (sessionHistory.size > 100) sessionHistory.removeAt(0)

        val parts = line.split(Regex("\\s+"))
        val cmd = parts[0].lowercase()
        val args = parts.drop(1)

        return try {
            when (cmd) {
                ".help" -> help()
                ".version" -> listOf(
                    ConsoleLine("VpEgs ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", ConsoleLine.Kind.Ok),
                    ConsoleLine("Android ${Build.VERSION.RELEASE} SDK ${Build.VERSION.SDK_INT}", ConsoleLine.Kind.Sys),
                    ConsoleLine("ABI: ${Build.SUPPORTED_ABIS.joinToString()}", ConsoleLine.Kind.Sys)
                )
                ".clear" -> listOf(ConsoleLine("__CLEAR__", ConsoleLine.Kind.Sys))
                ".exit" -> listOf(ConsoleLine("__EXIT__", ConsoleLine.Kind.Sys))
                ".status", ".info" -> status(vm)
                ".history" -> {
                    if (args.firstOrNull() == "clear") {
                        clearHistory()
                        listOf(ConsoleLine("history cleared", ConsoleLine.Kind.Ok))
                    } else sessionHistory.map { ConsoleLine(it, ConsoleLine.Kind.Cmd) }
                }
                ".date" -> listOf(ConsoleLine(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date()), ConsoleLine.Kind.Sys))
                ".uptime" -> {
                    val sec = vm.sessionDurationSec()
                    listOf(ConsoleLine("VPN session: ${vm.fmtDuration(sec)}", ConsoleLine.Kind.Sys))
                }
                ".vpn" -> vpn(args, vm, ctx)
                ".servers" -> servers(args, vm)
                ".autoswitch" -> autoswitch(args, vm, ctx)
                ".subscription" -> subscription(args, vm)
                ".system" -> system(args, ctx)
                ".stats" -> stats(args, vm)
                ".diagnostic" -> diagnostic(args, vm, ctx)
                ".logs" -> logs(args)
                ".battery" -> battery(args, ctx)
                ".console" -> listOf(ConsoleLine("theme: default | timestamps: off | compact: off", ConsoleLine.Kind.Sys))
                else -> listOf(
                    ConsoleLine("Unknown command: $cmd", ConsoleLine.Kind.Err),
                    ConsoleLine("Type .help for list", ConsoleLine.Kind.Warn)
                )
            }
        } catch (e: Exception) {
            listOf(ConsoleLine("Error: ${e.message}", ConsoleLine.Kind.Err))
        }
    }

    private fun help(): List<ConsoleLine> = listOf(
        ConsoleLine("Commands:", ConsoleLine.Kind.Sys),
        ConsoleLine(".help .version .clear .exit .status .info .history .date .uptime", ConsoleLine.Kind.Normal),
        ConsoleLine(".vpn status|start|stop|restart|reconnect|current|test [quick|full]", ConsoleLine.Kind.Normal),
        ConsoleLine(".servers list|current|best|scan|ping|select [id]|exclude [id]|include [id]|history", ConsoleLine.Kind.Normal),
        ConsoleLine(".autoswitch on|off|status|scan|interval [s]|threshold [ms]|cooldown [s]|history", ConsoleLine.Kind.Normal),
        ConsoleLine(".subscription list|current|update|update all|servers|status", ConsoleLine.Kind.Normal),
        ConsoleLine(".system [cpu|memory|battery|storage|network|android|all]", ConsoleLine.Kind.Normal),
        ConsoleLine(".stats [speed|traffic|session]", ConsoleLine.Kind.Normal),
        ConsoleLine(".diagnostic [vpn|dns|server|tunnel|internet|report]", ConsoleLine.Kind.Normal),
        ConsoleLine(".logs [vpn|errors|warnings]", ConsoleLine.Kind.Normal),
        ConsoleLine(".battery status|guide", ConsoleLine.Kind.Normal),
    )

    private fun status(vm: MainViewModel): List<ConsoleLine> {
        val s = vm.selectedServer
        return listOf(
            ConsoleLine("VPN: ${vm.connState}", if (vm.connState == ConnState.CONNECTED) ConsoleLine.Kind.Ok else ConsoleLine.Kind.Warn),
            ConsoleLine("Server: ${s?.let { "${it.flag} ${it.name}" } ?: "—"}", ConsoleLine.Kind.Normal),
            ConsoleLine("Ping: ${s?.latencyMs ?: "—"} ms", ConsoleLine.Kind.Normal),
            ConsoleLine("IP: ${vm.publicIp ?: "—"}", ConsoleLine.Kind.Normal),
            ConsoleLine("AutoSwitch: ${if (AutoSwitchEngine.isRunning()) AutoSwitchEngine.status else "off"}", ConsoleLine.Kind.Sys),
        )
    }

    private suspend fun vpn(args: List<String>, vm: MainViewModel, ctx: Context): List<ConsoleLine> {
        val a = args.firstOrNull()?.lowercase() ?: "status"
        return when (a) {
            "status" -> listOf(
                ConsoleLine("state=${vm.connState}", ConsoleLine.Kind.Sys),
                ConsoleLine("tunnel=${VpEgsVpnService.isConnected}", ConsoleLine.Kind.Sys)
            )
            "start" -> {
                // Host must call prepareAndToggle from UI activity — we flag request
                vm.consoleVpnAction = "start"
                listOf(ConsoleLine("VPN start requested", ConsoleLine.Kind.Ok))
            }
            "stop" -> {
                vm.consoleVpnAction = "stop"
                listOf(ConsoleLine("VPN stop requested", ConsoleLine.Kind.Warn))
            }
            "restart", "reconnect" -> {
                vm.consoleVpnAction = "restart"
                listOf(ConsoleLine("VPN restart requested", ConsoleLine.Kind.Ok))
            }
            "current" -> {
                val s = vm.selectedServer
                listOf(ConsoleLine(s?.let { "${it.id.take(8)} ${it.flag} ${it.name} ${it.latencyMs ?: "—"}ms" } ?: "none", ConsoleLine.Kind.Normal))
            }
            "config" -> listOf(ConsoleLine("protocol=${vm.selectedServer?.protocol} host=${vm.selectedServer?.address} (secrets hidden)", ConsoleLine.Kind.Sys))
            "test" -> {
                val mode = args.getOrNull(1)?.lowercase() ?: "quick"
                if (mode == "full") {
                    val r = AdvancedNetworkDiagnostics.run(ctx)
                    listOf(
                        ConsoleLine(r.summary, ConsoleLine.Kind.Sys),
                        ConsoleLine(if (r.internetViaVpn) "internet via VPN: OK" else "internet via VPN: FAIL", if (r.internetViaVpn) ConsoleLine.Kind.Ok else ConsoleLine.Kind.Err)
                    )
                } else {
                    val s = vm.selectedServer
                    if (s == null) listOf(ConsoleLine("no server", ConsoleLine.Kind.Err))
                    else {
                        val ms = withContext(Dispatchers.IO) {
                            try {
                                val t0 = SystemClock.elapsedRealtime()
                                Socket().use { sock -> sock.connect(InetSocketAddress(s.address, s.port), 3000) }
                                (SystemClock.elapsedRealtime() - t0).toInt()
                            } catch (_: Exception) { -1 }
                        }
                        listOf(ConsoleLine(if (ms > 0) "reachable ${ms}ms" else "unreachable", if (ms > 0) ConsoleLine.Kind.Ok else ConsoleLine.Kind.Err))
                    }
                }
            }
            else -> listOf(ConsoleLine("Usage: .vpn status|start|stop|restart|current|test [quick|full]", ConsoleLine.Kind.Warn))
        }
    }

    private suspend fun servers(args: List<String>, vm: MainViewModel): List<ConsoleLine> {
        val a = args.firstOrNull()?.lowercase() ?: "list"
        return when (a) {
            "list" -> {
                vm.servers.take(30).map { s ->
                    val mark = if (s.isSelected) "*" else " "
                    ConsoleLine("$mark ${s.id.take(6)} ${s.flag} ${s.name.take(28)} ${s.latencyMs ?: "—"}ms", ConsoleLine.Kind.Normal)
                }.ifEmpty { listOf(ConsoleLine("no servers", ConsoleLine.Kind.Warn)) }
            }
            "current" -> listOf(ConsoleLine(vm.selectedServer?.let { "${it.id.take(8)} ${it.name}" } ?: "none", ConsoleLine.Kind.Sys))
            "best" -> {
                val best = vm.servers.filter { (it.latencyMs ?: -1) >= 0 }.minByOrNull { it.latencyMs!! }
                listOf(ConsoleLine(best?.let { "${it.name} ${it.latencyMs}ms" } ?: "unknown", ConsoleLine.Kind.Ok))
            }
            "scan", "ping" -> {
                listOf(ConsoleLine("scan started…", ConsoleLine.Kind.Sys)) +
                    AutoSwitchEngine.scanNow(vm.servers) { id -> vm.configJsonFor(id) }.take(15).map {
                        ConsoleLine("${it.id.take(6)} ${if (it.ok) "${it.latencyMs}ms" else "fail"}", if (it.ok) ConsoleLine.Kind.Ok else ConsoleLine.Kind.Err)
                    }
            }
            "select" -> {
                val id = args.getOrNull(1)
                if (id.isNullOrBlank()) listOf(ConsoleLine("Usage: .servers select [ID]", ConsoleLine.Kind.Warn))
                else {
                    val s = vm.servers.find { it.id.startsWith(id) || it.id == id }
                    if (s == null) listOf(ConsoleLine("server not found", ConsoleLine.Kind.Err))
                    else {
                        vm.selectServer(s)
                        listOf(ConsoleLine("selected ${s.name}", ConsoleLine.Kind.Ok))
                    }
                }
            }
            "exclude" -> {
                val id = args.getOrNull(1) ?: return listOf(ConsoleLine("Usage: .servers exclude [ID]", ConsoleLine.Kind.Warn))
                val ctx = vm.appContext ?: return listOf(ConsoleLine("no context", ConsoleLine.Kind.Err))
                val set = AutoSwitchPrefs.excludedIds(ctx).toMutableSet()
                val full = vm.servers.find { it.id.startsWith(id) }?.id ?: id
                set.add(full)
                AutoSwitchPrefs.setExcludedIds(ctx, set)
                listOf(ConsoleLine("excluded $full", ConsoleLine.Kind.Ok))
            }
            "include" -> {
                val id = args.getOrNull(1) ?: return listOf(ConsoleLine("Usage: .servers include [ID]", ConsoleLine.Kind.Warn))
                val ctx = vm.appContext ?: return listOf(ConsoleLine("no context", ConsoleLine.Kind.Err))
                val set = AutoSwitchPrefs.excludedIds(ctx).toMutableSet()
                set.removeAll { it.startsWith(id) || it == id }
                AutoSwitchPrefs.setExcludedIds(ctx, set)
                listOf(ConsoleLine("included", ConsoleLine.Kind.Ok))
            }
            "history" -> AutoSwitchPrefs.history(vm.appContext ?: return listOf(ConsoleLine("—", ConsoleLine.Kind.Sys)))
                .map { ConsoleLine(it, ConsoleLine.Kind.Sys) }
                .ifEmpty { listOf(ConsoleLine("empty", ConsoleLine.Kind.Warn)) }
            else -> listOf(ConsoleLine("Usage: .servers list|current|best|scan|select [id]|exclude|include|history", ConsoleLine.Kind.Warn))
        }
    }

    private suspend fun autoswitch(args: List<String>, vm: MainViewModel, ctx: Context): List<ConsoleLine> {
        val a = args.firstOrNull()?.lowercase() ?: "status"
        return when (a) {
            "on" -> {
                AutoSwitchPrefs.setEnabled(ctx, true)
                vm.labsAutoSwitch = true
                vm.startAutoSwitchEngine()
                listOf(ConsoleLine("AutoSwitch ON", ConsoleLine.Kind.Ok))
            }
            "off" -> {
                AutoSwitchPrefs.setEnabled(ctx, false)
                vm.labsAutoSwitch = false
                AutoSwitchEngine.stop()
                listOf(ConsoleLine("AutoSwitch OFF", ConsoleLine.Kind.Warn))
            }
            "status", "autoswitch" -> listOf(
                ConsoleLine("enabled=${AutoSwitchPrefs.enabled(ctx)} running=${AutoSwitchEngine.isRunning()}", ConsoleLine.Kind.Sys),
                ConsoleLine("status=${AutoSwitchEngine.status}", ConsoleLine.Kind.Sys),
                ConsoleLine("interval=${AutoSwitchPrefs.intervalSec(ctx)}s threshold=${AutoSwitchPrefs.thresholdMs(ctx)}ms cooldown=${AutoSwitchPrefs.cooldownSec(ctx)}s", ConsoleLine.Kind.Sys),
                ConsoleLine("best=${AutoSwitchEngine.lastBestName} ${AutoSwitchEngine.lastBestPing}ms", ConsoleLine.Kind.Sys),
                ConsoleLine("switches=${AutoSwitchPrefs.switchCount(ctx)} reason=${AutoSwitchEngine.lastReason}", ConsoleLine.Kind.Sys)
            )
            "scan" -> {
                val r = AutoSwitchEngine.scanNow(vm.servers) { id -> vm.configJsonFor(id) }
                r.take(20).map {
                    ConsoleLine("${it.id.take(6)} ${if (it.ok) it.latencyMs else "fail"}", if (it.ok) ConsoleLine.Kind.Ok else ConsoleLine.Kind.Err)
                }
            }
            "interval" -> {
                val v = args.getOrNull(1)?.toIntOrNull()
                if (v == null) listOf(ConsoleLine("Usage: .autoswitch interval [SECONDS]", ConsoleLine.Kind.Warn))
                else {
                    AutoSwitchPrefs.setIntervalSec(ctx, v)
                    listOf(ConsoleLine("interval=${AutoSwitchPrefs.intervalSec(ctx)}s", ConsoleLine.Kind.Ok))
                }
            }
            "threshold" -> {
                val v = args.getOrNull(1)?.toIntOrNull()
                if (v == null) listOf(ConsoleLine("Usage: .autoswitch threshold [MS]", ConsoleLine.Kind.Warn))
                else {
                    AutoSwitchPrefs.setThresholdMs(ctx, v)
                    listOf(ConsoleLine("threshold=${AutoSwitchPrefs.thresholdMs(ctx)}ms", ConsoleLine.Kind.Ok))
                }
            }
            "cooldown" -> {
                val v = args.getOrNull(1)?.toIntOrNull()
                if (v == null) listOf(ConsoleLine("Usage: .autoswitch cooldown [SECONDS]", ConsoleLine.Kind.Warn))
                else {
                    AutoSwitchPrefs.setCooldownSec(ctx, v)
                    listOf(ConsoleLine("cooldown=${AutoSwitchPrefs.cooldownSec(ctx)}s", ConsoleLine.Kind.Ok))
                }
            }
            "history" -> AutoSwitchPrefs.history(ctx).map { ConsoleLine(it, ConsoleLine.Kind.Sys) }
                .ifEmpty { listOf(ConsoleLine("empty", ConsoleLine.Kind.Warn)) }
            else -> listOf(ConsoleLine("Usage: .autoswitch on|off|status|scan|interval|threshold|cooldown|history", ConsoleLine.Kind.Warn))
        }
    }

    private fun subscription(args: List<String>, vm: MainViewModel): List<ConsoleLine> {
        val a = args.firstOrNull()?.lowercase() ?: "list"
        return when (a) {
            "list" -> vm.subscriptions.map {
                ConsoleLine("${it.id.take(6)} ${it.name} servers=${it.serversCount}", ConsoleLine.Kind.Normal)
            }.ifEmpty { listOf(ConsoleLine("no subscriptions", ConsoleLine.Kind.Warn)) }
            "current", "subscription" -> {
                val sid = vm.selectedServer?.subscriptionId
                val sub = vm.subscriptions.find { it.id == sid }
                listOf(ConsoleLine(sub?.name ?: "—", ConsoleLine.Kind.Sys))
            }
            "update" -> {
                vm.consoleVpnAction = if (args.getOrNull(1) == "all") "sub_update_all" else "sub_update"
                listOf(ConsoleLine("subscription update requested", ConsoleLine.Kind.Ok))
            }
            "servers" -> {
                val sid = vm.selectedServer?.subscriptionId
                vm.servers.filter { it.subscriptionId == sid }.take(20).map {
                    ConsoleLine("${it.flag} ${it.name} ${it.latencyMs ?: "—"}ms", ConsoleLine.Kind.Normal)
                }
            }
            "status" -> listOf(ConsoleLine("subs=${vm.subscriptions.size} servers=${vm.servers.size}", ConsoleLine.Kind.Sys))
            else -> listOf(ConsoleLine("Usage: .subscription list|current|update [all]|servers|status", ConsoleLine.Kind.Warn))
        }
    }

    private fun system(args: List<String>, ctx: Context): List<ConsoleLine> {
        val a = args.firstOrNull()?.lowercase() ?: "all"
        val lines = mutableListOf<ConsoleLine>()
        fun mem() {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            lines += ConsoleLine("RAM free=${mi.availMem/1024/1024}MB total≈${mi.totalMem/1024/1024}MB low=${mi.lowMemory}", ConsoleLine.Kind.Sys)
        }
        fun battery() {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val lvl = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            lines += ConsoleLine("Battery $lvl%", ConsoleLine.Kind.Sys)
        }
        fun storage() {
            val free = Environment.getDataDirectory().usableSpace / 1024 / 1024
            lines += ConsoleLine("Storage free≈${free}MB", ConsoleLine.Kind.Sys)
        }
        when (a) {
            "cpu" -> lines += ConsoleLine("CPU load: N/A (not exposed)", ConsoleLine.Kind.Warn)
            "memory" -> mem()
            "battery" -> battery()
            "storage" -> storage()
            "temperature" -> lines += ConsoleLine("Temperature: N/A", ConsoleLine.Kind.Warn)
            "network" -> lines += ConsoleLine("VPN tunnel=${VpEgsVpnService.isConnected}", ConsoleLine.Kind.Sys)
            "android" -> lines += ConsoleLine("Android ${Build.VERSION.RELEASE} / ${Build.MODEL}", ConsoleLine.Kind.Sys)
            else -> { mem(); battery(); storage(); lines += ConsoleLine("Android ${Build.VERSION.RELEASE} ${Build.SUPPORTED_ABIS.firstOrNull()}", ConsoleLine.Kind.Sys) }
        }
        return lines
    }

    private fun stats(args: List<String>, vm: MainViewModel): List<ConsoleLine> {
        val st = vm.stats
        return when (args.firstOrNull()?.lowercase()) {
            "speed" -> listOf(ConsoleLine("↑${st.speedUp} ↓${st.speedDown}", ConsoleLine.Kind.Ok))
            "traffic" -> listOf(ConsoleLine("↑${vm.fmtBytes(st.uploadBytes)} ↓${vm.fmtBytes(st.downloadBytes)}", ConsoleLine.Kind.Ok))
            "session" -> listOf(ConsoleLine(vm.fmtDuration(vm.sessionDurationSec()), ConsoleLine.Kind.Ok))
            else -> listOf(
                ConsoleLine("↑${vm.fmtBytes(st.uploadBytes)} ↓${vm.fmtBytes(st.downloadBytes)}", ConsoleLine.Kind.Normal),
                ConsoleLine("speed ↑${st.speedUp} ↓${st.speedDown}", ConsoleLine.Kind.Normal),
                ConsoleLine("session ${vm.fmtDuration(vm.sessionDurationSec())}", ConsoleLine.Kind.Normal)
            )
        }
    }

    private suspend fun diagnostic(args: List<String>, vm: MainViewModel, ctx: Context): List<ConsoleLine> {
        val r = AdvancedNetworkDiagnostics.run(ctx)
        return listOf(
            ConsoleLine(r.summary, ConsoleLine.Kind.Sys),
            ConsoleLine("TUN=${r.tunActive} SOCKS=${r.socksLocal} REMOTE=${r.remoteTcp} DNS=${r.dnsOk} NET=${r.internetViaVpn}", ConsoleLine.Kind.Normal)
        )
    }

    private fun logs(args: List<String>): List<ConsoleLine> {
        val all = try { DebugLog.tail(40) } catch (_: Exception) { emptyList() }
        val filter = args.firstOrNull()?.lowercase()
        val filtered = when (filter) {
            "errors" -> all.filter { it.contains("e:", true) || it.contains("error", true) }
            "warnings" -> all.filter { it.contains("w:", true) || it.contains("warn", true) }
            "vpn" -> all.filter { it.contains("vpn", true) || it.contains("connect", true) }
            else -> all
        }
        return filtered.map { ConsoleLine(it, ConsoleLine.Kind.Normal) }
            .ifEmpty { listOf(ConsoleLine("no logs", ConsoleLine.Kind.Warn)) }
    }

    private fun battery(args: List<String>, ctx: Context): List<ConsoleLine> {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val lvl = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return when (args.firstOrNull()?.lowercase()) {
            "guide" -> listOf(
                ConsoleLine("Disable battery optimization for VpEgs in Android settings for stable VPN.", ConsoleLine.Kind.Warn),
                ConsoleLine("Settings → Apps → VpEgs → Battery → Unrestricted", ConsoleLine.Kind.Sys)
            )
            else -> listOf(ConsoleLine("Battery $lvl%", ConsoleLine.Kind.Sys))
        }
    }
}

// fix Socket import used in vpn test
private typealias Socket = java.net.Socket
private typealias InetSocketAddress = java.net.InetSocketAddress
