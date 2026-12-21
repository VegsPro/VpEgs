package com.vpegs.ms.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.vpegs.ms.MainActivity
import com.vpegs.ms.R
import com.vpegs.ms.core.DebugLog
import com.vpegs.ms.data.Prefs
import com.vpegs.ms.data.ServerNode
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Independent control service: owns the ongoing VPN management notification.
 * Survives VPN disconnect so user can Start / Best without opening the app.
 */
class VpnControlService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val nm by lazy { getSystemService(NotificationManager::class.java) }
    private var livePingJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Prefs.loadNotifEnabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val action = intent?.action
        when (action) {
            ACTION_REFRESH, null -> postStatus()
            ACTION_STOP -> handleStop()
            ACTION_START -> handleStart()
            ACTION_BEST -> handleBest()
            ACTION_CANCEL_BEST -> {
                bestCancel.set(true)
                postStatus("Отмена…")
            }
        }
        // Keep sticky when mode is always
        val mode = Prefs.loadNotifMode(this)
        return if (mode == MODE_ALWAYS) START_STICKY else START_NOT_STICKY
    }

    private fun handleStop() {
        bestCancel.set(true)
        try {
            startService(Intent(this, VpEgsVpnService::class.java).apply {
                action = VpEgsVpnService.ACTION_DISCONNECT
            })
        } catch (e: Exception) {
            DebugLog.e("control stop", e)
        }
        VpEgsVpnService.isConnected = false
        scope.launch {
            delay(400)
            postStatus()
            startLivePingIfNeeded()
        }
    }

    private fun handleStart() {
        if (bestRunning.get()) return
        val prepare = VpnService.prepare(this)
        if (prepare != null) {
            // Cannot grant VPN from background — open app once
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("auto_connect", true)
            )
            postStatus("Нужно разрешение VPN")
            return
        }
        val sel = Prefs.loadSelectedId(this)
        val servers = Prefs.loadServers(this)
        val s = servers.find { it.id == sel } ?: servers.firstOrNull { it.isSelected } ?: servers.firstOrNull()
        val configs = Prefs.loadConfigs(this)
        val conf = s?.let { resolveConfig(it.id, configs) }
        if (s == null || conf.isNullOrBlank()) {
            postStatus("Нет выбранного сервера или конфига")
            return
        }
        postStatus("Подключение…", serverLabel(s))
        try {
            startForegroundService(Intent(this, VpEgsVpnService::class.java).apply {
                action = VpEgsVpnService.ACTION_CONNECT
                putExtra(VpEgsVpnService.EXTRA_SERVER_NAME, serverLabel(s))
                putExtra(VpEgsVpnService.EXTRA_CONFIG_JSON, conf)
            })
        } catch (e: Exception) {
            DebugLog.e("control start", e)
            postStatus("Ошибка запуска: ${e.message?.take(40)}")
            return
        }
        scope.launch {
            delay(1500)
            postStatus()
            startLivePingIfNeeded()
        }
    }

    private fun handleBest() {
        if (!bestRunning.compareAndSet(false, true)) {
            postProgress("Уже выполняется…", 0, 0)
            return
        }
        bestCancel.set(false)
        scope.launch {
            try {
                val prepare = VpnService.prepare(this@VpnControlService)
                if (prepare != null) {
                    startActivity(
                        Intent(this@VpnControlService, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra("run_best", true)
                    )
                    postStatus("Нужно разрешение VPN")
                    return@launch
                }
                // Disconnect first for direct ping if connected
                if (VpEgsVpnService.isConnected) {
                    postProgress("Отключение для замера…", 0, 1)
                    startService(Intent(this@VpnControlService, VpEgsVpnService::class.java).apply {
                        action = VpEgsVpnService.ACTION_DISCONNECT
                    })
                    delay(700)
                }
                val ranked = withContext(Dispatchers.IO) { pickBestRanked() }
                if (bestCancel.get()) {
                    postStatus("Отменено")
                    return@launch
                }
                if (ranked.isEmpty()) {
                    postStatus("Нет доступных серверов с конфигом")
                    delay(2000)
                    postStatus()
                    return@launch
                }
                // Pick first candidate that still has a real config blob
                var chosen: com.vpegs.ms.data.ServerNode? = null
                var conf: String? = null
                val configs = Prefs.loadConfigs(this@VpnControlService)
                for (cand in ranked) {
                    if (bestCancel.get()) break
                    val c = resolveConfig(cand.id, configs)
                    if (!c.isNullOrBlank()) {
                        chosen = cand
                        conf = c
                        break
                    }
                }
                if (chosen == null || conf.isNullOrBlank()) {
                    postStatus("Нет серверов с рабочим конфигом")
                    delay(2000)
                    postStatus()
                    return@launch
                }
                // Persist selection only after config is verified
                Prefs.saveSelectedId(this@VpnControlService, chosen.id)
                Prefs.saveServers(
                    this@VpnControlService,
                    Prefs.loadServers(this@VpnControlService).map {
                        it.copy(isSelected = it.id == chosen.id, latencyMs = if (it.id == chosen.id) chosen.latencyMs else it.latencyMs)
                    }
                )
                postProgress("Подключение к ${chosen.name}…", 1, 1, serverLabel(chosen), chosen.latencyMs)
                startForegroundService(Intent(this@VpnControlService, VpEgsVpnService::class.java).apply {
                    action = VpEgsVpnService.ACTION_CONNECT
                    putExtra(VpEgsVpnService.EXTRA_SERVER_NAME, serverLabel(chosen))
                    putExtra(VpEgsVpnService.EXTRA_CONFIG_JSON, conf)
                })
                delay(1800)
                VpEgsVpnService.lastLivePingMs = chosen.latencyMs
                postStatus(server = serverLabel(chosen), ping = chosen.latencyMs)
                startLivePingIfNeeded()
            } catch (e: Exception) {
                DebugLog.e("control best", e)
                postStatus("Ошибка: ${e.message?.take(40)}")
            } finally {
                bestRunning.set(false)
            }
        }
    }

    /** Resolve config from prefs map or SecureStore fallback. */
    private fun resolveConfig(id: String, configs: Map<String, String>): String? {
        val fromPrefs = configs[id]
        if (!fromPrefs.isNullOrBlank()) return fromPrefs
        return try {
            com.vpegs.ms.data.SecureStore.getConfig(this, id)?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Rank reachable servers that already have a stored config.
     * Same filters as MainViewModel.selectBestServer (subs / RU).
     */
    private suspend fun pickBestRanked(): List<ServerNode> {
        val configs = Prefs.loadConfigs(this)
        var list = Prefs.loadServers(this).filter { s ->
            !resolveConfig(s.id, configs).isNullOrBlank()
        }
        if (!Prefs.loadBestAllSubs(this)) {
            val ids = Prefs.loadBestSubIds(this)
            if (ids.isNotEmpty()) list = list.filter { it.subscriptionId in ids }
        }
        if (!Prefs.loadBestAllowRu(this)) {
            list = list.filter {
                val n = it.name.lowercase()
                !n.contains("russia") && !n.contains("москв") && !it.flag.contains("🇷🇺")
            }
        }
        if (list.isEmpty()) return emptyList()
        val total = list.size
        val done = AtomicInteger(0)
        val sem = Semaphore(8)
        val results = mutableListOf<ServerNode>()
        coroutineScope {
            list.map { s ->
                async(Dispatchers.IO) {
                    if (bestCancel.get()) return@async
                    sem.withPermit {
                        val ms = tcpPing(s.address, s.port)
                        val n = done.incrementAndGet()
                        if (n % 3 == 0 || n == total) {
                            withContext(Dispatchers.Main) {
                                postProgress("Проверка серверов…", n, total)
                            }
                        }
                        if (ms != null && ms >= 0) {
                            synchronized(results) { results += s.copy(latencyMs = ms) }
                        }
                    }
                }
            }.awaitAll()
        }
        return results.sortedBy { it.latencyMs ?: Int.MAX_VALUE }
    }

    private fun tcpPing(host: String, port: Int, timeoutMs: Int = 2500): Int? {
        if (host.isBlank() || port <= 0) return null
        val t0 = System.nanoTime()
        return try {
            Socket().use { sock ->
                sock.connect(InetSocketAddress(host, port), timeoutMs)
            }
            ((System.nanoTime() - t0) / 1_000_000L).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            null
        }
    }

    private fun serverLabel(s: ServerNode) = "${s.flag} ${s.name}".trim()

    private fun postProgress(text: String, done: Int, total: Int, server: String? = null, ping: Int? = null) {
        val pct = if (total > 0) (done * 100 / total) else 0
        val body = buildString {
            append(text)
            if (total > 0) append("\nПроверено: $done / $total · $pct%")
            if (server != null) append("\n$server")
            if (ping != null) append("\nПинг: $ping ms")
        }
        val n = buildNotification(
            title = "VpEgs — Подбор лучшего сервера",
            body = body,
            connected = false,
            progress = if (total > 0) pct else -1,
            max = 100
        )
        startAsForeground(n)
        nm?.notify(NOTIF_ID, n)
    }

    private fun postStatus(statusExtra: String? = null, server: String? = null, ping: Int? = null) {
        val connected = VpEgsVpnService.isConnected
        val mode = Prefs.loadNotifMode(this)
        if (mode == MODE_CONNECTED_ONLY && !connected && statusExtra == null) {
            // Hide when only-connected mode and offline
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val sel = Prefs.loadSelectedId(this)
        val servers = Prefs.loadServers(this)
        val s = servers.find { it.id == sel } ?: servers.firstOrNull { it.isSelected }
        val label = server
            ?: VpEgsVpnService.currentServerName
            ?: s?.let { serverLabel(it) }
            ?: "Сервер не выбран"
        val pingVal = ping ?: VpEgsVpnService.lastLivePingMs ?: s?.latencyMs
        val title = when {
            statusExtra != null && !connected -> "VpEgs — $statusExtra"
            connected -> "VpEgs — VPN подключён"
            else -> "VpEgs — VPN отключён"
        }
        val body = buildString {
            if (Prefs.loadNotifShowServer(this@VpnControlService)) append(label)
            if (Prefs.loadNotifShowPing(this@VpnControlService)) {
                if (isNotEmpty()) append("\n")
                append(
                    when {
                        pingVal == null || pingVal < 0 -> "Пинг: —"
                        else -> "Пинг: $pingVal ms"
                    }
                )
            }
            if (connected && Prefs.loadNotifShowSpeed(this@VpnControlService)) {
                if (isNotEmpty()) append("\n")
                append("↓ ${VpEgsVpnService.lastSpeedDown}  ↑ ${VpEgsVpnService.lastSpeedUp}")
            }
            if (connected && Prefs.loadNotifShowDuration(this@VpnControlService)) {
                val sec = when {
                    VpEgsVpnService.sessionDurationSec > 0 -> VpEgsVpnService.sessionDurationSec
                    VpEgsVpnService.connectedSinceMs > 0 ->
                        ((System.currentTimeMillis() - VpEgsVpnService.connectedSinceMs) / 1000L).coerceAtLeast(0)
                    else -> 0L
                }
                if (sec > 0) {
                    if (isNotEmpty()) append("\n")
                    append("Время: ${fmtDuration(sec)}")
                }
            }
            if (statusExtra != null && connected.not()) {
                if (isNotEmpty()) append("\n")
                append(statusExtra)
            }
        }.ifBlank { label }
        val n = buildNotification(title, body, connected)
        startAsForeground(n)
        nm?.notify(NOTIF_ID, n)
    }

    private fun buildNotification(
        title: String,
        body: String,
        connected: Boolean,
        progress: Int = -1,
        max: Int = 100
    ): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this, 1,
            Intent(this, VpnControlService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val startPi = PendingIntent.getService(
            this, 2,
            Intent(this, VpnControlService::class.java).setAction(ACTION_START),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val bestPi = PendingIntent.getService(
            this, 3,
            Intent(this, VpnControlService::class.java).setAction(ACTION_BEST),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setSmallIcon(R.drawable.ic_tile_v)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setShowWhen(false)
        if (progress >= 0) {
            b.setProgress(max, progress.coerceIn(0, max), false)
        }
        if (Prefs.loadNotifBtnToggle(this)) {
            if (connected || bestRunning.get()) b.addAction(0, "Стоп", stopPi)
            else b.addAction(0, "Старт", startPi)
        }
        if (Prefs.loadNotifBtnBest(this) && !bestRunning.get()) {
            b.addAction(0, "Лучший", bestPi)
        }
        return b.build()
    }

    private fun startAsForeground(n: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, n)
            }
        } catch (e: Exception) {
            try { startForeground(NOTIF_ID, n) } catch (_: Exception) {}
        }
    }

    private fun startLivePingIfNeeded() {
        livePingJob?.cancel()
        if (!Prefs.loadLivePingEnabled(this)) return
        livePingJob = scope.launch {
            while (isActive) {
                val interval = Prefs.loadLivePingInterval(this@VpnControlService) * 1000L
                if (VpEgsVpnService.isConnected) {
                    val sel = Prefs.loadSelectedId(this@VpnControlService)
                    val s = Prefs.loadServers(this@VpnControlService).find { it.id == sel }
                    if (s != null && Prefs.loadLivePingEnabled(this@VpnControlService)) {
                        val ms = withContext(Dispatchers.IO) { tcpPing(s.address, s.port) }
                        VpEgsVpnService.lastLivePingMs = ms
                        postStatus(ping = ms)
                    } else {
                        // refresh duration/speed without ping
                        postStatus()
                    }
                    // refresh notification often enough for duration clock
                    delay(minOf(interval, 5_000L))
                } else {
                    delay(interval)
                }
            }
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL, "VpEgs управление", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Постоянное управление VPN"
                setShowBadge(false)
            }
            nm?.createNotificationChannel(ch)
        }
    }

    override fun onDestroy() {
        isRunning = false
        livePingJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun fmtDuration(sec: Long): String {
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    companion object {
        const val CHANNEL = "vpegs_control"
        const val NOTIF_ID = 42
        const val ACTION_REFRESH = "com.vpegs.ms.CONTROL_REFRESH"
        const val ACTION_STOP = "com.vpegs.ms.CONTROL_STOP"
        const val ACTION_START = "com.vpegs.ms.CONTROL_START"
        const val ACTION_BEST = "com.vpegs.ms.CONTROL_BEST"
        const val ACTION_CANCEL_BEST = "com.vpegs.ms.CONTROL_CANCEL_BEST"
        const val MODE_ALWAYS = "always"
        const val MODE_CONNECTED_ONLY = "connected"
        const val MODE_OFF = "off"

        @Volatile var isRunning: Boolean = false
        private val bestRunning = AtomicBoolean(false)
        private val bestCancel = AtomicBoolean(false)

        fun start(ctx: Context) {
            if (!Prefs.loadNotifEnabled(ctx)) return
            if (Prefs.loadNotifMode(ctx) == MODE_OFF) return
            try {
                ctx.startForegroundService(Intent(ctx, VpnControlService::class.java).apply {
                    action = ACTION_REFRESH
                })
            } catch (e: Exception) {
                DebugLog.e("control start", e)
            }
        }

        fun refresh(ctx: Context) {
            if (!isRunning) {
                start(ctx)
                return
            }
            try {
                ctx.startService(Intent(ctx, VpnControlService::class.java).apply {
                    action = ACTION_REFRESH
                })
            } catch (_: Exception) {
                start(ctx)
            }
        }
    }
}
