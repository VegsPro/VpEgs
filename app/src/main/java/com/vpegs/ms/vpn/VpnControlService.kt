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
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Independent control service: owns the **management** notification (NOTIF_ID).
 * VPN tunnel uses a separate notification id in [VpEgsVpnService].
 */
class VpnControlService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val nm by lazy { getSystemService(NotificationManager::class.java) }
    private var livePingJob: Job? = null
    private var bestJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        isRunning = true
        // Purge legacy duplicate notification slots from older app versions
        try {
            nm?.cancel(42)
            nm?.cancel(4202)
            nm?.cancel(7102)
        } catch (_: Exception) {}
        // Recover from stuck Best after process kept AtomicBoolean across service death
        if (bestRunning.get() && bestJob?.isActive != true) {
            DebugLog.w("control onCreate: reset stale bestRunning")
            bestRunning.set(false)
            bestCancel.set(false)
        }
        DebugLog.i("control onCreate")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Prefs.loadNotifEnabled(this)) {
            DebugLog.i("control onStartCommand: notif disabled → stop")
            stopSelf()
            return START_NOT_STICKY
        }
        val action = intent?.action
        DebugLog.i("control onStartCommand action=$action")
        when (action) {
            ACTION_REFRESH, "REFRESH_ICON", null -> postStatus()
            ACTION_STOP -> handleStop()
            ACTION_START -> handleStart()
            ACTION_BEST -> handleBest()
            ACTION_CANCEL_BEST -> {
                val gen = bestGeneration.get()
                bestCancel.set(true)
                DebugLog.i("control cancel best gen=$gen")
                postStatus("Отмена…")
            }
        }
        val mode = Prefs.loadNotifMode(this)
        return if (mode == MODE_ALWAYS) START_STICKY else START_NOT_STICKY
    }

    private fun handleStop() {
        val gen = bestGeneration.get()
        bestCancel.set(true)
        DebugLog.i("control STOP gen=$gen connected=${VpEgsVpnService.isConnected}")
        try {
            startService(Intent(this, VpEgsVpnService::class.java).apply {
                action = VpEgsVpnService.ACTION_DISCONNECT
            })
        } catch (e: Exception) {
            DebugLog.e("control stop send", e)
        }
        scope.launch {
            waitVpnState(connected = false, timeoutMs = 8_000)
            VpEgsVpnService.isConnected = false
            postStatus()
            startLivePingIfNeeded()
        }
    }

    private fun handleStart() {
        if (bestRunning.get()) {
            postStatus("Идёт подбор…")
            return
        }
        val prepare = VpnService.prepare(this)
        if (prepare != null) {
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
        DebugLog.i("control START server=${s.name} id=${s.id.take(8)}")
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
            val ok = waitVpnState(connected = true, timeoutMs = 15_000)
            if (ok) {
                DebugLog.i("control START connected ok")
                postStatus(server = serverLabel(s))
            } else {
                val err = VpEgsVpnService.lastError ?: "таймаут подключения"
                DebugLog.w("control START fail: $err")
                postStatus("Ошибка: ${err.take(40)}")
            }
            startLivePingIfNeeded()
        }
    }

    private fun handleBest() {
        // Allow new Best only if previous finished; if stuck > 3 min, force reset
        val stuckMs = System.currentTimeMillis() - bestStartedAt.get()
        if (bestRunning.get()) {
            if (stuckMs > 180_000L || bestJob?.isActive != true) {
                DebugLog.w("control Best force-reset stuck=${stuckMs}ms jobActive=${bestJob?.isActive}")
                bestRunning.set(false)
                bestCancel.set(false)
                bestJob?.cancel()
            } else {
                postProgress("Уже выполняется…", 0, 0)
                return
            }
        }
        if (!bestRunning.compareAndSet(false, true)) {
            postProgress("Уже выполняется…", 0, 0)
            return
        }
        val gen = bestGeneration.incrementAndGet()
        bestCancel.set(false)
        bestStartedAt.set(System.currentTimeMillis())
        DebugLog.i("control Best START gen=$gen")

        bestJob = scope.launch {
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
                if (VpEgsVpnService.isConnected) {
                    if (!isActiveGen(gen)) return@launch
                    postProgress("Отключение для замера…", 0, 1)
                    try {
                        startService(Intent(this@VpnControlService, VpEgsVpnService::class.java).apply {
                            action = VpEgsVpnService.ACTION_DISCONNECT
                        })
                    } catch (e: Exception) {
                        DebugLog.e("control Best disconnect", e)
                    }
                    waitVpnState(connected = false, timeoutMs = 10_000)
                }
                if (!isActiveGen(gen) || bestCancel.get()) {
                    postStatus("Отменено")
                    return@launch
                }
                val ranked = withContext(Dispatchers.IO) { pickBestRanked(gen) }
                if (!isActiveGen(gen) || bestCancel.get()) {
                    postStatus("Отменено")
                    return@launch
                }
                if (ranked.isEmpty()) {
                    postStatus("Нет доступных серверов с конфигом")
                    delay(2000)
                    postStatus()
                    return@launch
                }
                var chosen: ServerNode? = null
                var conf: String? = null
                val configs = Prefs.loadConfigs(this@VpnControlService)
                for (cand in ranked) {
                    if (!isActiveGen(gen) || bestCancel.get()) break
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
                DebugLog.i("control Best pick gen=$gen name=${chosen.name} ping=${chosen.latencyMs}")
                Prefs.saveSelectedId(this@VpnControlService, chosen.id)
                Prefs.saveServers(
                    this@VpnControlService,
                    Prefs.loadServers(this@VpnControlService).map {
                        it.copy(
                            isSelected = it.id == chosen.id,
                            latencyMs = if (it.id == chosen.id) chosen.latencyMs else it.latencyMs
                        )
                    }
                )
                if (!isActiveGen(gen) || bestCancel.get()) {
                    postStatus("Отменено")
                    return@launch
                }
                postProgress("Подключение к ${chosen.name}…", 1, 1, serverLabel(chosen), chosen.latencyMs)
                try {
                    startForegroundService(Intent(this@VpnControlService, VpEgsVpnService::class.java).apply {
                        action = VpEgsVpnService.ACTION_CONNECT
                        putExtra(VpEgsVpnService.EXTRA_SERVER_NAME, serverLabel(chosen))
                        putExtra(VpEgsVpnService.EXTRA_CONFIG_JSON, conf)
                    })
                } catch (e: Exception) {
                    DebugLog.e("control Best connect", e)
                    postStatus("Ошибка запуска VPN")
                    return@launch
                }
                val ok = waitVpnState(connected = true, timeoutMs = 18_000)
                if (!isActiveGen(gen)) return@launch
                if (ok) {
                    VpEgsVpnService.lastLivePingMs = chosen.latencyMs
                    DebugLog.i("control Best CONNECTED gen=$gen")
                    postStatus(server = serverLabel(chosen), ping = chosen.latencyMs)
                } else {
                    val err = VpEgsVpnService.lastError ?: "таймаут подключения"
                    DebugLog.w("control Best connect fail gen=$gen: $err")
                    postStatus("Ошибка: ${err.take(48)}")
                    delay(2200)
                    postStatus()
                }
                startLivePingIfNeeded()
            } catch (e: CancellationException) {
                DebugLog.w("control Best cancelled gen=$gen")
                postStatus("Отменено")
            } catch (e: Exception) {
                DebugLog.e("control Best gen=$gen", e)
                postStatus("Ошибка: ${e.message?.take(40)}")
            } finally {
                if (bestGeneration.get() == gen) {
                    bestRunning.set(false)
                    bestCancel.set(false)
                    DebugLog.i("control Best END gen=$gen")
                }
            }
        }
    }

    private fun isActiveGen(gen: Long) = bestGeneration.get() == gen && !bestCancel.get()

    private suspend fun waitVpnState(connected: Boolean, timeoutMs: Long): Boolean {
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < timeoutMs) {
            if (VpEgsVpnService.isConnected == connected) {
                // small settle
                delay(200)
                if (VpEgsVpnService.isConnected == connected) return true
            }
            delay(150)
        }
        return VpEgsVpnService.isConnected == connected
    }

    private fun resolveConfig(id: String, configs: Map<String, String>): String? {
        val fromPrefs = configs[id]
        if (!fromPrefs.isNullOrBlank()) return fromPrefs
        return try {
            com.vpegs.ms.data.SecureStore.getConfig(this, id)?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun pickBestRanked(gen: Long): List<ServerNode> {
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
        DebugLog.i("control Best scan gen=$gen candidates=$total")
        val done = AtomicInteger(0)
        val sem = Semaphore(8)
        val results = mutableListOf<ServerNode>()
        coroutineScope {
            list.map { s ->
                async(Dispatchers.IO) {
                    if (!isActiveGen(gen)) return@async
                    sem.withPermit {
                        if (!isActiveGen(gen)) return@withPermit
                        val ms = tcpPing(s.address, s.port)
                        val n = done.incrementAndGet()
                        if (n % 3 == 0 || n == total) {
                            withContext(Dispatchers.Main) {
                                if (isActiveGen(gen)) postProgress("Проверка серверов…", n, total)
                            }
                        }
                        if (ms != null && ms >= 0) {
                            synchronized(results) { results += s.copy(latencyMs = ms) }
                        }
                    }
                }
            }.awaitAll()
        }
        DebugLog.i("control Best scan gen=$gen reachable=${results.size}/$total")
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
                    VpEgsVpnService.connectedSinceElapsed > 0L ->
                        ((android.os.SystemClock.elapsedRealtime() - VpEgsVpnService.connectedSinceElapsed) / 1000L).coerceAtLeast(0L)
                    VpEgsVpnService.sessionDurationSec > 0 -> VpEgsVpnService.sessionDurationSec
                    else -> 0L
                }
                if (sec > 0) {
                    if (isNotEmpty()) append("\n")
                    append("Время: ${fmtDuration(sec)}")
                }
            }
            if (statusExtra != null && !connected) {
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
            this, 10,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Unique request codes so PendingIntents are not merged incorrectly
        val stopPi = PendingIntent.getService(
            this, 11,
            Intent(this, VpnControlService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val startPi = PendingIntent.getService(
            this, 12,
            Intent(this, VpnControlService::class.java).setAction(ACTION_START),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val bestPi = PendingIntent.getService(
            this, 13,
            Intent(this, VpnControlService::class.java).setAction(ACTION_BEST),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setSmallIcon(com.vpegs.ms.core.AppIconManager.notificationIconRes(this))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setShowWhen(false)
            .setGroup(GROUP_KEY)
            .setGroupSummary(false)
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
                        postStatus()
                    }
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
        DebugLog.i("control onDestroy bestRunning=${bestRunning.get()}")
        isRunning = false
        livePingJob?.cancel()
        // Do NOT cancel bestJob / scope permanently via process death path —
        // if system kills service mid-Best, reset lock so next start works
        if (bestRunning.get()) {
            bestCancel.set(true)
            bestJob?.cancel()
            bestRunning.set(false)
            DebugLog.w("control onDestroy: released bestRunning")
        }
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
        /** Rebuild ongoing control notification with current app icon. */
        fun refreshNotificationIcon(ctx: Context) {
            try {
                val i = Intent(ctx, VpnControlService::class.java).apply {
                    action = ACTION_REFRESH
                }
                ctx.startService(i)
            } catch (_: Exception) {}
        }

        const val CHANNEL = "vpegs_control"
        const val GROUP_KEY = "vpegs_vpn_group"
        /** Management notification — must differ from VPN tunnel notification. */
        const val NOTIF_ID = 4201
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
        private val bestGeneration = AtomicLong(0)
        private val bestStartedAt = AtomicLong(0)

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
