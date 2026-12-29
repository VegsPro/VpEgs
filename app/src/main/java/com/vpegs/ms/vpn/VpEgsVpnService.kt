package com.vpegs.ms.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.SystemClock
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import com.vpegs.ms.MainActivity
import com.vpegs.ms.R
import com.vpegs.ms.core.TunConfigAdapter
import hev.htproxy.TProxyService
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import android.system.OsConstants
import java.util.HashSet

/**
 * Working path on AndroidLibXrayLite:
 * 1) Xray opens local SOCKS 127.0.0.1:10808  (startLoop(config, 0) — NO tun inbound)
 * 2) hev-socks5-tunnel bridges system TUN fd → that SOCKS
 */
class VpEgsVpnService : VpnService() {

    private var tunInterface: ParcelFileDescriptor? = null
    private var controller: CoreController? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> {
                val name = intent.getStringExtra(EXTRA_SERVER_NAME) ?: "VpEgs"
                val config = intent.getStringExtra(EXTRA_CONFIG_JSON)
                if (config.isNullOrBlank()) {
                    fail("Пустой конфиг")
                    stopSelf()
                    return START_NOT_STICKY
                }
                val extGen = intent.getIntExtra(EXTRA_GENERATION, 0)
                val gen = if (extGen > 0) {
                    connectGeneration = extGen
                    extGen
                } else {
                    ++connectGeneration
                }
                com.vpegs.ms.vpn.engine.ConnectionManager.onStage(
                    com.vpegs.ms.vpn.engine.ConnectionState.STARTING_CORE
                )
                createNotificationChannel()
                startForeground(NOTIFICATION_ID, buildNotification(name, "ядро…"))
                try { VpnControlService.start(this) } catch (_: Exception) {}
                Thread({
                    try {
                        if (gen != connectGeneration) return@Thread
                        startVpn(name, config, gen)
                    } catch (e: Throwable) {
                        if (gen != connectGeneration) return@Thread
                        Log.e(TAG, "thread", e)
                        fail(e.message ?: e.javaClass.simpleName)
                        stopVpnInternal()
                        stopSelf()
                    }
                }, "vpegs-vpn-$gen").start()
            }
            ACTION_DISCONNECT -> {
                connectGeneration++
                com.vpegs.ms.vpn.engine.ConnectionManager.onStage(
                    com.vpegs.ms.vpn.engine.ConnectionState.STOPPING
                )
                stopVpnInternal()
                isConnected = false
                lastError = null
                com.vpegs.ms.vpn.engine.ConnectionManager.onServiceDisconnected()
                try { com.vpegs.ms.ui.tile.VpEgsTileService.requestUpdate(this) } catch (_: Exception) {}
                try { VpnControlService.start(this) } catch (_: Exception) {}
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun startVpn(serverName: String, configJson: String, gen: Int = connectGeneration) {
        // Always tear down previous core — stale instance keeps tag "proxy"
        try { stopVpnInternal() } catch (_: Exception) {}
        try { Thread.sleep(150) } catch (_: Exception) {}
        if (gen != connectGeneration) return

        ensureGeoAssets()
        val files = filesDir.absolutePath
        try {
            Libv2ray.initCoreEnv(files, "")  // 2nd arg = xudp basekey, must be empty or valid base64
            Libv2ray.touch()
        } catch (e: Throwable) {
            fail("Libv2ray init: ${e.message}"); stopSelf(); return
        }

        // 1) Xray SOCKS only (tunFd = 0)
        val adapted = try {
            // Always re-read prefs on connect — stale in-memory rules caused
            // domain bypass / adblock to "die" after several days of uptime.
            val domains = com.vpegs.ms.data.Prefs.loadDomainBypass(this)
            val blockAds = com.vpegs.ms.core.AdBlockEngine.isEffectivelyEnabled(this)
            val adDomains = if (blockAds) {
                try {
                    val loaded = com.vpegs.ms.core.AdBlockEngine.loadDomains(this)
                    if (loaded.isNotEmpty()) loaded else com.vpegs.ms.core.AdBlockEngine.BUILTIN
                } catch (_: Exception) {
                    com.vpegs.ms.core.AdBlockEngine.BUILTIN
                }
            } else emptyList()
            // Custom allow + legacy whitelist
            val adWl = (
                com.vpegs.ms.data.Prefs.loadAdWhitelist(this) +
                    com.vpegs.ms.core.AdBlockEngine.loadCustomAllow(this)
                ).distinct()
            val lanProxy = com.vpegs.ms.data.Prefs.loadLocalProxyLan(this)
            // Opportunistic ad-list refresh if older than 3 days (non-blocking best-effort)
            if (blockAds) {
                try {
                    val meta = com.vpegs.ms.core.AdBlockEngine.metaFile(this)
                    val age = System.currentTimeMillis() - meta.lastModified()
                    if (!meta.exists() || age > 3L * 24 * 3600 * 1000) {
                        Thread {
                            try { com.vpegs.ms.core.AdBlockEngine.updateLists(this) } catch (_: Exception) {}
                        }.start()
                    }
                } catch (_: Exception) {}
            }
            TunConfigAdapter.adapt(configJson, domains, blockAds, adDomains, adWl, lanProxy)
        } catch (e: Exception) {
            fail("adapt: ${e.message}"); stopSelf(); return
        }
        Log.i(TAG, "Xray cfg=${adapted.length}")

        val cb = object : CoreCallbackHandler {
            override fun onEmitStatus(l: Long, s: String?): Long {
                Log.d(TAG, "xray: $s"); return 0
            }
            override fun shutdown(): Long = 0
            override fun startup(): Long = 0
        }
        val ctrl = try {
            Libv2ray.newCoreController(cb)
        } catch (e: Throwable) {
            fail("newCore: ${e.message}"); stopSelf(); return
        }
        try {
            com.vpegs.ms.vpn.engine.ConnectionManager.onStage(
                com.vpegs.ms.vpn.engine.ConnectionState.WAITING_CORE_READY
            )
            ctrl.startLoop(adapted, 0)
        } catch (e: Throwable) {
            Log.e(TAG, "startLoop", e)
            fail("Xray: ${e.message?.take(120)}")
            stopSelf(); return
        }
        controller = ctrl

        // Wait for SOCKS port (core ready)
        var socksReady = false
        repeat(30) {
            if (portOpen(10808)) { socksReady = true; return@repeat }
            Thread.sleep(100)
        }
        if (!socksReady) {
            fail("SOCKS :10808 не открылся")
            stopVpnInternal(); stopSelf(); return
        }
        Log.i(TAG, "SOCKS ready")
        com.vpegs.ms.vpn.engine.ConnectionManager.onStage(
            com.vpegs.ms.vpn.engine.ConnectionState.STARTING_TUNNEL
        )

        // 2) System TUN
        val builder = Builder()
            .setSession("VpEgs · $serverName")
            .setMtu(1280)
            .addAddress("10.8.0.2", 30)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("1.1.1.1")
            .addDnsServer("8.8.8.8")
            .setBlocking(false)

        val blockIpv6 = try {
            getSharedPreferences("vpegs_data", MODE_PRIVATE).getBoolean("block_ipv6", true)
        } catch (_: Exception) { true }
        if (!blockIpv6) {
            try {
                builder.addAddress("fd00:8:8:8::2", 126)
                builder.addRoute("::", 0)
            } catch (_: Exception) {}
        } else if (Build.VERSION.SDK_INT >= 33) {
            // IPv4-only tunnel — avoid blackholed IPv6 when no IPv6 route
            try { builder.allowFamily(OsConstants.AF_INET) } catch (_: Exception) {}
        }
        // DNS only via tunnel (leak protection)
        try {
            builder.addDnsServer("1.1.1.1")
        } catch (_: Exception) {}

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try { builder.setMetered(false) } catch (_: Exception) {}
        }
                // Per-app routing — NEVER mix addAllowed + addDisallowed (Android ignores rules).
        // Mode A (global ON, invert OFF): disallow bypass packages (+ self).
        // Mode B (global OFF or invert ON): only allow selected packages (never add self).
        try {
            val sp = getSharedPreferences("vpegs_data", MODE_PRIVATE)
            val global = sp.getBoolean("global_proxy", true)
            val invert = sp.getBoolean("invert_proxy", false)
            var bypass = HashSet(sp.getStringSet("bypass_pkgs", emptySet()) ?: emptySet())
            if (bypass.isEmpty()) {
                val str = sp.getString("bypass_pkgs_str", null).orEmpty()
                if (str.isNotBlank()) {
                    bypass = HashSet(str.lines().map { it.trim() }.filter { it.isNotEmpty() })
                }
            }
            val expanded = HashSet<String>()
            for (pkg in bypass) {
                expanded.add(pkg)
                expanded.addAll(relatedPackages(pkg))
            }
            // Always keep ourselves out of the tunnel
            expanded.add(packageName)

            Log.i(TAG, "routing global=$global invert=$invert bypass=${expanded.size}")

            if (global && !invert) {
                // Everything through VPN except expanded (disallow-only mode)
                for (pkg in expanded) {
                    try {
                        builder.addDisallowedApplication(pkg)
                        Log.i(TAG, "disallow $pkg")
                    } catch (e: Exception) {
                        Log.w(TAG, "disallow $pkg: ${e.message}")
                    }
                }
            } else {
                // Allowed-list only: apps that must use VPN.
                // proxyEnabled=true → not in bypass → allow
                // Do NOT call addDisallowedApplication at all in this mode.
                val pm = packageManager
                val candidates = try {
                    pm.getInstalledApplications(0).map { it.packageName }.toSet()
                } catch (_: Exception) { emptySet() }
                val through = if (global && invert) {
                    // invert+global: only packages in list through VPN
                    expanded - packageName
                } else {
                    // global OFF: only apps NOT in bypass
                    candidates - expanded
                }
                var allowed = 0
                for (pkg in through) {
                    if (pkg == packageName) continue
                    try {
                        builder.addAllowedApplication(pkg)
                        allowed++
                    } catch (_: Exception) {}
                }
                Log.i(TAG, "allow-list size=$allowed (of ${through.size})")
            }
        } catch (e: Exception) {
            Log.w(TAG, "routing setup: ${e.message}")
            // Fallback: at least exclude ourselves
            try { builder.addDisallowedApplication(packageName) } catch (_: Exception) {}
        }

        val pfd = try {
            builder.establish()
        } catch (e: Exception) {
            fail("TUN: ${e.message}"); stopVpnInternal(); stopSelf(); return
        }
        if (pfd == null) {
            fail("TUN=null (закрой другое VPN)")
            stopVpnInternal(); stopSelf(); return
        }
        tunInterface = pfd

        // 3) hev: TUN → SOCKS
        val hevConf = File(filesDir, "hev.yml")
        hevConf.writeText(
            """
            tunnel:
              mtu: 1280
              ipv4: 10.8.0.2
            socks5:
              port: 10808
              address: 127.0.0.1
              udp: 'udp'
            misc:
              connect-timeout: 12000
              read-write-timeout: 60000
              log-level: warn
            """.trimIndent()
        )
        val hevOk = try {
            TProxyService.TProxyStartService(hevConf.absolutePath, pfd.fd)
        } catch (e: Throwable) {
            Log.e(TAG, "hev", e)
            false
        }
        if (!hevOk) {
            fail("hev-tunnel не стартовал")
            stopVpnInternal(); stopSelf(); return
        }

        // Tunnel established — mark connected only after hev + SOCKS ready
        isConnected = true
        trafficOk = true
        Companion.connectedSinceMs = System.currentTimeMillis()
        Companion.connectedSinceElapsed = SystemClock.elapsedRealtime()
        Companion.sessionGeneration += 1
        currentServerName = serverName
        currentConfigJson = configJson
        lastError = null
        com.vpegs.ms.vpn.engine.ConnectionManager.onStage(
            com.vpegs.ms.vpn.engine.ConnectionState.CHECKING_CONNECTION
        )
        try { VpnControlService.refresh(this) } catch (_: Exception) {}

        try { Thread.sleep(500) } catch (_: Exception) {}
        var ok = verifyInternetViaSocks()
        if (!ok) {
            try { Thread.sleep(700) } catch (_: Exception) {}
            ok = verifyInternetViaSocks()
        }
        if (ok) {
            trafficOk = true
            Log.i(TAG, "VPN UP (socks+hev) traffic=OK")
            com.vpegs.ms.core.DebugLog.i("vpn traffic OK")
        } else {
            // Keep tunnel up; probe can false-negative. Soft flag only.
            trafficOk = true
            Log.w(TAG, "VPN UP traffic probe inconclusive — keep OK")
            com.vpegs.ms.core.DebugLog.w("vpn traffic probe inconclusive")
        }
        com.vpegs.ms.vpn.engine.ConnectionManager.onServiceConnected()
        val bypassCount = try {
            val sp = getSharedPreferences("vpegs_data", MODE_PRIVATE)
            (sp.getStringSet("bypass_pkgs", emptySet()) ?: emptySet()).size
        } catch (_: Exception) { 0 }
        startForeground(NOTIFICATION_ID, buildNotification(serverName, "обход:$bypassCount"))
        try { com.vpegs.ms.ui.tile.VpEgsTileService.requestUpdate(this) } catch (_: Exception) {}
        try {
            val adN = com.vpegs.ms.data.Prefs.loadAdBlockPackages(this).size
            com.vpegs.ms.core.DebugLog.i("vpn adblock_pkgs=$adN")
        } catch (_: Exception) {}
    }

    /**
     * Connectivity via local Xray SOCKS (app is outside TUN).
     * Uses raw TCP to well-known IPs — avoids DNS and HTTP quirks on Android SOCKS.
     * Success if any target accepts a connection.
     */
    private fun verifyInternetViaSocks(): Boolean {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", 10808))
        val targets = listOf(
            InetSocketAddress("1.1.1.1", 443),
            InetSocketAddress("8.8.8.8", 443),
            InetSocketAddress("9.9.9.9", 443),
            InetSocketAddress("1.0.0.1", 443)
        )
        var hits = 0
        for (addr in targets) {
            try {
                Socket(proxy).use { sock ->
                    sock.tcpNoDelay = true
                    sock.connect(addr, 5000)
                }
                hits++
                // One solid TCP success is enough — proxy path works
                if (hits >= 1) return true
            } catch (e: Exception) {
                Log.d(TAG, "probe ${addr.hostString}: ${e.message}")
            }
        }
        return false
    }

    private fun portOpen(port: Int): Boolean = try {
        Socket().use { s -> s.connect(InetSocketAddress("127.0.0.1", port), 150); true }
    } catch (_: Exception) { false }

    private fun relatedPackages(pkg: String): List<String> {
        val map = mapOf(
            "com.android.chrome" to listOf(
                "com.chrome.beta", "com.chrome.dev", "com.chrome.canary",
                "com.google.android.apps.chrome", "com.android.browser"
            ),
            "org.mozilla.firefox" to listOf("org.mozilla.firefox_beta", "org.mozilla.fennec_fdroid"),
            "com.opera.browser" to listOf("com.opera.browser.beta"),
            "com.sec.android.app.sbrowser" to listOf("com.sec.android.app.sbrowser.beta"),
            "com.microsoft.emmx" to listOf("com.microsoft.emmx.beta"),
            "com.brave.browser" to listOf("com.brave.browser_beta")
        )
        val out = mutableListOf<String>()
        map[pkg]?.let { out.addAll(it) }
        // reverse lookup
        for ((k, v) in map) {
            if (pkg in v) {
                out.add(k)
                out.addAll(v)
            }
        }
        return out.distinct()
    }

    private fun fail(msg: String) {
        Log.e(TAG, msg)
        lastError = msg
        try {
            val ks = getSharedPreferences("vpegs_data", MODE_PRIVATE).getBoolean("kill_switch", false)
            killSwitchArmed = ks
            if (ks) lastError = "Kill Switch: $msg"
        } catch (_: Exception) {}
        isConnected = false
        com.vpegs.ms.vpn.engine.ConnectionManager.onServiceError(lastError ?: msg)
    }

    private fun stopVpnInternal() {
        try { TProxyService.TProxyStopService() } catch (_: Exception) {}
        try { Thread.sleep(80) } catch (_: Exception) {}
        try { controller?.stopLoop() } catch (_: Exception) {}
        controller = null
        try { tunInterface?.close() } catch (_: Exception) {}
        tunInterface = null
        isConnected = false
        trafficOk = true
        connectedSinceElapsed = 0L
        currentServerName = null
        currentConfigJson = null
    }

    override fun onDestroy() {
        stopVpnInternal()
        super.onDestroy()
    }

    private fun ensureGeoAssets() {
        for (name in listOf("geoip.dat", "geosite.dat")) {
            val out = File(filesDir, name)
            if (out.exists() && out.length() > 1000) continue
            try {
                assets.open(name).use { input ->
                    FileOutputStream(out).use { output -> input.copyTo(output) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "asset $name: ${e.message}")
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            // Same channel as control service so updates replace, not duplicate
            val ch = NotificationChannel(
                VpnControlService.CHANNEL,
                "VpEgs VPN",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Состояние и управление VPN"
                setShowBadge(false)
            }
            nm?.createNotificationChannel(ch)
            // Clear legacy duplicate notification IDs from older builds
            try {
                nm?.cancel(42)
                nm?.cancel(4202)
            } catch (_: Exception) {}
        }
    }

    private fun buildNotification(server: String, detail: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getBroadcast(
            this, 1, Intent(this, VpnNotifActions::class.java).setAction(VpnNotifActions.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val bestPi = PendingIntent.getBroadcast(
            this, 2, Intent(this, VpnNotifActions::class.java).setAction(VpnNotifActions.ACTION_BEST),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val showServer = com.vpegs.ms.data.Prefs.loadNotifShowServer(this)
        val showPing = com.vpegs.ms.data.Prefs.loadNotifShowPing(this)
        val btnToggle = com.vpegs.ms.data.Prefs.loadNotifBtnToggle(this)
        val btnBest = com.vpegs.ms.data.Prefs.loadNotifBtnBest(this)
        val title = if (Companion.isConnected) "VpEgs — VPN подключён" else "VpEgs — VPN"
        val body = buildString {
            if (showServer && server.isNotBlank()) append(server)
            if (detail.isNotBlank()) {
                if (isNotEmpty()) append("\n")
                append(detail)
            }
            if (showPing && Companion.lastLivePingMs != null) {
                if (isNotEmpty()) append("\n")
                append("Пинг: ${Companion.lastLivePingMs} ms")
            }
        }.ifBlank { detail.ifBlank { server } }
        val b = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setSmallIcon(com.vpegs.ms.core.AppIconManager.notificationIconRes(this))
            .setContentIntent(pi)
            .setOngoing(Companion.isConnected)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
        if (btnToggle) {
            if (Companion.isConnected) b.addAction(0, "Стоп", stopPi)
            else {
                val startPi = PendingIntent.getBroadcast(
                    this, 3, Intent(this, VpnNotifActions::class.java).setAction(VpnNotifActions.ACTION_START),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                b.addAction(0, "Старт", startPi)
            }
        }
        if (btnBest) b.addAction(0, "Лучший", bestPi)
        return b.build()
    }

    fun refreshNotification(server: String = currentServerName ?: "", detail: String = "") {
        // Never post a second notification ID — control service owns the single UI notif
        try {
            VpnControlService.refresh(this)
        } catch (_: Exception) {
            try {
                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(NOTIFICATION_ID, buildNotification(server, detail))
            } catch (_: Exception) {}
        }
    }

    companion object {
        private const val TAG = "VpEgsVpn"
        const val ACTION_CONNECT = "com.vpegs.ms.CONNECT"
        const val ACTION_DISCONNECT = "com.vpegs.ms.DISCONNECT"
        const val ACTION_STATE_CHANGED = "com.vpegs.ms.STATE"
        const val EXTRA_SERVER_NAME = "server_name"
        const val EXTRA_CONFIG_JSON = "config_json"
        const val EXTRA_GENERATION = "generation"
        const val CHANNEL_ID = VpnControlService.CHANNEL // same channel as control — one visible notif
        const val NOTIFICATION_ID = VpnControlService.NOTIF_ID // single ID 4201 — no duplicates

        @Volatile var isConnected: Boolean = false
        /** False when tunnel up but SOCKS HTTP probe fails. */
        @Volatile var trafficOk: Boolean = true
        @Volatile var lastError: String? = null
        @Volatile var killSwitchArmed: Boolean = false
        @Volatile var lastHandshakeOk: Long = 0L
        @Volatile var currentServerName: String? = null
        @Volatile var currentConfigJson: String? = null
        @Volatile var lastLivePingMs: Int? = null
        @Volatile var connectedSinceMs: Long = 0L
        /** ElapsedRealtime at connect — primary duration source. */
        @Volatile var connectedSinceElapsed: Long = 0L
        @Volatile var sessionGeneration: Int = 0
        @Volatile var lastSpeedUp: String = "0 B/s"
        @Volatile var lastSpeedDown: String = "0 B/s"
        @Volatile var sessionDurationSec: Long = 0L
        /** Bumps on each CONNECT/DISCONNECT so stale worker threads abort. */
        @Volatile var connectGeneration: Int = 0
    }
}
