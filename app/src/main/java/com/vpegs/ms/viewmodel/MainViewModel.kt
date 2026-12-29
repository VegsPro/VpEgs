package com.vpegs.ms.viewmodel

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.TrafficStats
import android.os.SystemClock
import android.net.VpnService
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vpegs.ms.BuildConfig
import com.vpegs.ms.core.AppUpdater
import com.vpegs.ms.core.BuiltInConfigSources
import com.vpegs.ms.data.*
import com.vpegs.ms.vpn.VpEgsVpnService
import com.vpegs.ms.ui.tile.VpEgsTileService
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID

enum class ServerSort(val title: String) {
    AS_IN_SUB("Как в подписке"),
    WORKING_FIRST("Сначала рабочие"),
    NAME_AZ("От А до Я"),
    NAME_ZA("От Я до А"),
    PING_ASC("От быстрых"),
    PING_DESC("От медленных");
}

class MainViewModel : ViewModel() {

    var connState by mutableStateOf(ConnState.DISCONNECTED)
        private set
    var lastError by mutableStateOf<String?>(null)
        private set
    var themeId by mutableStateOf(com.vpegs.ms.ui.theme.AppThemeId.MIDNIGHT_BLUE)
        private set
    var pingSeconds by mutableStateOf(5)
        private set
    /** true if system VPN is up and it is our service */
    var systemVpnActive by mutableStateOf(false)
        private set
    var otherVpnActive by mutableStateOf(false)
        private set
    var publicIp by mutableStateOf<String?>(null)
    var publicIpCountry by mutableStateOf<String?>(null)
    var publicIpFlag by mutableStateOf("")
        private set
    var ipLoading by mutableStateOf(false)
        private set
    var bgUpdateEnabled by mutableStateOf(false)
        private set
    var bgUpdateHours by mutableStateOf(6)
        private set
    var selectedServer by mutableStateOf<ServerNode?>(null)
        private set
    var stats by mutableStateOf(ConnectionStats())
    private var statsJob: Job? = null
    private var statsSessionGen: Int = -1
    var isScanningBest by mutableStateOf(false)
        private set
    var bestScanStatus by mutableStateOf("")
        private set
    var bestScanProgress by mutableStateOf(0f)
        private set
    var workProgress by mutableStateOf(0f)
        private set
    var workStatus by mutableStateOf("")
    var refreshingSubIds by mutableStateOf<Set<String>>(emptySet())
    var autoConnectBest by mutableStateOf(true)
    var openAppIconPicker by mutableStateOf(false)
    var labsTurbo by mutableStateOf(false)
    var labsSmart by mutableStateOf(false)
    var labsDiag by mutableStateOf(false)
    var labsPrism by mutableStateOf(false)
    var labsAdaptive by mutableStateOf(false)
    var labsAutoSwitch by mutableStateOf(false)
    var asIntervalSec by mutableStateOf(60)
    var asThresholdMs by mutableStateOf(25)
    var asScope by mutableStateOf("all")

    var labsServerMod by mutableStateOf(false)
    var openServerMod by mutableStateOf(false)
    var openAutoSwitchSettings by mutableStateOf(false)
    var labsUltraPack by mutableStateOf(false)
    var ultraPackBusy by mutableStateOf(false)
    var ultraPackStatus by mutableStateOf("—")
    var ultraPackDetail by mutableStateOf("")

    var consoleVpnAction by mutableStateOf<String?>(null)

    var labsDiagRunning by mutableStateOf(false)
    var labsDiagStatus by mutableStateOf("")
    var labsDiagDetail by mutableStateOf("")

    var appIconId by mutableStateOf("blue_cyan")
    var notifEnabled by mutableStateOf(true)
    var notifShowServer by mutableStateOf(true)
    var notifShowPing by mutableStateOf(true)
    var notifShowSpeed by mutableStateOf(true)
    var notifShowDuration by mutableStateOf(true)
    var notifBtnToggle by mutableStateOf(true)
    var notifBtnBest by mutableStateOf(true)
    var livePingEnabled by mutableStateOf(true)
    var livePingIntervalSec by mutableStateOf(30)
    var showNotifPrompt by mutableStateOf(false)
    var pendingNotifServiceStart by mutableStateOf(false)
    var notifMode by mutableStateOf("always")
    var bootRestoreNotif by mutableStateOf(true)
    var bootRestoreVpn by mutableStateOf(false)

    // In-app update (GitHub Releases)
    var updateAvailable by mutableStateOf(false)
        private set
    var updateDownloaded by mutableStateOf(false)
        private set
    var updateDownloading by mutableStateOf(false)
    var updateChecking by mutableStateOf(false)
        private set
    var updateProgress by mutableStateOf(0f)
        private set
    var updateVersionName by mutableStateOf("")
        private set
    var updateVersionCode by mutableStateOf(0)
        private set
    var showUpdateBanner by mutableStateOf(false)
        private set
    var updateApkPath by mutableStateOf<String?>(null)
        private set
    var isPinging by mutableStateOf(false)
        private set
    var lastPingMs by mutableStateOf<Int?>(null)
        private set

    var subscriptions by mutableStateOf<List<Subscription>>(emptyList())
        private set

    var servers by mutableStateOf<List<ServerNode>>(emptyList())
        private set

    /** serverId -> full Xray config JSON */
    private val configByServerId = mutableMapOf<String, String>()


    var appProxyList by mutableStateOf<List<AppProxyItem>>(emptyList())
    var domainBypassList by mutableStateOf<List<String>>(emptyList())
    /** UI status for domain-bypass apply (idle / applying / applied N / error) */
    var domainApplyStatus by mutableStateOf("")
    private var domainReconnectJob: kotlinx.coroutines.Job? = null
    var hapticsEnabled by mutableStateOf(true)
    var serverDetailTarget by mutableStateOf<com.vpegs.ms.data.ServerNode?>(null)
    var subSettingsTarget by mutableStateOf<com.vpegs.ms.data.Subscription?>(null)
    var adWhitelist by mutableStateOf<List<String>>(emptyList())
    var adBlockMaster by mutableStateOf(false)
    var adBlockProfile by mutableStateOf("comfort")
    var adListInfo by mutableStateOf("список: встроенный")
    var adListUpdating by mutableStateOf(false)

        private set
    var appsLoading by mutableStateOf(false)
        private set
    var appSearch by mutableStateOf("")
        private set

    val filteredApps: List<AppProxyItem>
        get() {
            if (appSearch.isBlank()) return appProxyList
            val q = appSearch.lowercase()
            return appProxyList.filter {
                it.appName.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }

    var searchQuery by mutableStateOf("")
        private set
    var showOnlyFavorites by mutableStateOf(false)
    var serverSort by mutableStateOf(ServerSort.AS_IN_SUB)
    var showBuiltinServers by mutableStateOf(true)
    var showWarpServers by mutableStateOf(true)
    /** Server ids currently being pinged (UI spinner). */
    var pingingIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var reorderSubsMode by mutableStateOf(false)
    var expandedSubIds by mutableStateOf<Set<String>>(emptySet())
    var bestAllowRu by mutableStateOf(true)
    var bestAllSubs by mutableStateOf(true)
    var bestSubIds by mutableStateOf<Set<String>>(emptySet())
    var showBestSettings by mutableStateOf(false)
    var tileUseBest by mutableStateOf(true)
    var tileShowSubtitle by mutableStateOf(true)
    var tileNotifyPick by mutableStateOf(true)
    var tileOnlyFavorites by mutableStateOf(false)
    var tileMaxPingMs by mutableStateOf(0)

    /** Cached grouping for Servers tab — invalidated on data change */
    private var groupsCacheKey: String = ""
    private var groupsCache: List<Pair<Subscription, List<ServerNode>>> = emptyList()
    var autoUpdateOnLaunch by mutableStateOf(true)
    @Volatile private var lastForegroundRefresh = 0L
    @Volatile private var refreshRunning = false
        private set
    var globalProxyMode by mutableStateOf(true)
        private set
    var invertAppProxy by mutableStateOf(false)
        private set
    var showServerProtocol by mutableStateOf(true)
        private set
    var showServerIp by mutableStateOf(true)
        private set
    var glassEffect by mutableStateOf(true)
    var sendHwid by mutableStateOf(false)
    var killSwitch by mutableStateOf(false)
    var blockIpv6 by mutableStateOf(true)
    var forceVpnDns by mutableStateOf(true)
    var autoConnect by mutableStateOf(false)
    var autoConnectUntrustedOnly by mutableStateOf(true)
    var localProxyLan by mutableStateOf(false)
    var healthMonitorOn by mutableStateOf(true)
    var ddnsRefresh by mutableStateOf(true)
    var tunnelHealthText by mutableStateOf("—")
    var trustedWifiSsids by mutableStateOf("")

    var showHwidPrompt by mutableStateOf(false)
    /** Sub id to refresh after user enables HWID from prompt */
    var pendingHwidRefreshSubId by mutableStateOf<String?>(null)
    var whitelistChecking by mutableStateOf(false)
    /** null=idle, "active"|"inactive"|"no_network"|"error" */
    var whitelistStatus by mutableStateOf<String?>(null)
    var whitelistDetail by mutableStateOf("")
        private set

    val filteredServers: List<ServerNode>
        get() {
            var list = servers
            if (showOnlyFavorites) list = list.filter { it.isFavorite }
            if (searchQuery.isNotBlank()) {
                val q = searchQuery.lowercase()
                list = list.filter {
                    it.name.lowercase().contains(q) ||
                    it.country.lowercase().contains(q) ||
                    it.protocol.display.lowercase().contains(q)
                }
            }
            return list.sortedBy { it.latencyMs ?: 9999 }
        }

    var appContext: Context? = null
        private set
    private var loaded = false

    /** Call once from UI with applicationContext */
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        appContext = ctx.applicationContext
        try {
            com.vpegs.ms.core.DebugLog.init(ctx)
            com.vpegs.ms.core.DebugLog.i("load() start")
            subscriptions = Prefs.loadSubscriptions(ctx)
            servers = injectWarpServer(Prefs.loadServers(ctx))
            // Persist deduped/sanitized list so next launch is clean
            try { Prefs.saveServers(ctx, servers) } catch (_: Exception) {}
            configByServerId.clear()
            configByServerId.putAll(Prefs.loadConfigs(ctx))
            globalProxyMode = Prefs.loadGlobalProxy(ctx)
            invertAppProxy = Prefs.loadInvertProxy(ctx)
            autoUpdateOnLaunch = Prefs.loadAutoUpdate(ctx)
            pingSeconds = Prefs.loadPingSeconds(ctx)
            bgUpdateEnabled = Prefs.loadBgUpdate(ctx)
            bgUpdateHours = Prefs.loadBgUpdateHours(ctx)
            showServerProtocol = Prefs.loadShowServerProtocol(ctx)
            showServerIp = Prefs.loadShowServerIp(ctx)
            glassEffect = Prefs.loadGlassEffect(ctx)
            sendHwid = Prefs.loadSendHwid(ctx)
            killSwitch = Prefs.loadKillSwitch(ctx)
            blockIpv6 = Prefs.loadBlockIpv6(ctx)
            forceVpnDns = Prefs.loadForceVpnDns(ctx)
            autoConnect = Prefs.loadAutoConnect(ctx)
            autoConnectUntrustedOnly = Prefs.loadAutoConnectUntrustedOnly(ctx)
            localProxyLan = Prefs.loadLocalProxyLan(ctx)
            healthMonitorOn = Prefs.loadHealthMonitor(ctx)
            ddnsRefresh = Prefs.loadDdnsRefresh(ctx)
            trustedWifiSsids = Prefs.loadTrustedWifi(ctx).joinToString(", ")
            if (autoConnect) {
                try { com.vpegs.ms.core.NetworkAutoConnect.start(ctx) } catch (_: Exception) {}
            }
            if (healthMonitorOn) {
                com.vpegs.ms.core.HealthMonitor.start {
                    // auto reconnect on dead tunnel
                    if (connState == ConnState.CONNECTED) {
                        lastError = "Туннель потерян · переподключение…"
                        // soft: user can toggle; full auto-reconnect hooks selected config
                    }
                }
            }

            domainBypassList = Prefs.ensureDefaultDomains(ctx)
            appIconId = Prefs.loadAppIconId(ctx)
            labsTurbo = Prefs.mstrLabsTurbo(ctx)
            labsSmart = Prefs.mstrLabsSmart(ctx)
            labsDiag = Prefs.mstrLabsDiag(ctx)
            labsPrism = Prefs.mstrLabsPrism(ctx)
            labsAdaptive = Prefs.mstrLabsAdaptive(ctx)
            if (labsAdaptive) com.vpegs.ms.labs.AdaptiveOptimizer.start()
            labsAutoSwitch = com.vpegs.ms.labs.AutoSwitchPrefs.enabled(ctx)
            asIntervalSec = com.vpegs.ms.labs.AutoSwitchPrefs.intervalSec(ctx)
            asThresholdMs = com.vpegs.ms.labs.AutoSwitchPrefs.thresholdMs(ctx)
            asScope = com.vpegs.ms.labs.AutoSwitchPrefs.scope(ctx)
            if (labsAutoSwitch) startAutoSwitchEngine()
            labsUltraPack = com.vpegs.ms.labs.UltraPackManager.enabled(ctx)
            if (labsUltraPack) {
                val st = com.vpegs.ms.labs.UltraPackManager.status(ctx)
                ultraPackStatus = st.message
                ultraPackDetail = "set=${st.resourceSetId} files=${st.fileCount}"
            }



            try { com.vpegs.ms.core.AppIconManager.syncOnLaunch(ctx) } catch (_: Exception) {}
            hapticsEnabled = Prefs.loadHapticsEnabled(ctx)
            autoConnectBest = Prefs.loadAutoConnectBest(ctx)
            notifEnabled = Prefs.loadNotifEnabled(ctx)
            notifShowServer = Prefs.loadNotifShowServer(ctx)
            notifShowPing = Prefs.loadNotifShowPing(ctx)
            notifShowSpeed = Prefs.loadNotifShowSpeed(ctx)
            notifShowDuration = Prefs.loadNotifShowDuration(ctx)
            notifBtnToggle = Prefs.loadNotifBtnToggle(ctx)
            notifBtnBest = Prefs.loadNotifBtnBest(ctx)
            livePingEnabled = Prefs.loadLivePingEnabled(ctx)
            livePingIntervalSec = Prefs.loadLivePingInterval(ctx)
            notifMode = Prefs.loadNotifMode(ctx)
            bootRestoreNotif = Prefs.loadBootRestoreNotif(ctx)
            bootRestoreVpn = Prefs.loadBootRestoreVpn(ctx)
            if (!Prefs.loadNotifPromptShown(ctx) && Prefs.loadNotifEnabled(ctx)) {
                // prompt on first VPN connect instead
            }
            adWhitelist = Prefs.loadAdWhitelist(ctx)
            adListInfo = com.vpegs.ms.core.AdBlockEngine.lastUpdateInfo(ctx)
            adBlockMaster = com.vpegs.ms.core.AdBlockEngine.masterEnabled(ctx)
            adBlockProfile = if (com.vpegs.ms.core.AdBlockEngine.profile(ctx) == com.vpegs.ms.core.AdBlockEngine.Profile.STRICT) "strict" else "comfort"
            showBuiltinServers = Prefs.loadShowBuiltin(ctx)
            showWarpServers = Prefs.loadShowWarp(ctx)
            expandedSubIds = Prefs.loadExpandedSubs(ctx)
            bestAllowRu = Prefs.loadBestAllowRu(ctx)
            bestAllSubs = Prefs.loadBestAllSubs(ctx)
            bestSubIds = Prefs.loadBestSubIds(ctx)
            tileUseBest = Prefs.loadTileUseBest(ctx)
            tileShowSubtitle = Prefs.loadTileShowSubtitle(ctx)
            tileNotifyPick = Prefs.loadTileNotifyPick(ctx)
            tileOnlyFavorites = Prefs.loadTileOnlyFavorites(ctx)
            tileMaxPingMs = Prefs.loadTileMaxPingMs(ctx)
            val order = Prefs.loadSubOrder(ctx)
            if (order.isNotEmpty()) {
                val map = subscriptions.associateBy { it.id }
                val ordered = order.mapNotNull { map[it] } + subscriptions.filter { it.id !in order.toSet() }
                subscriptions = ordered
            }
            com.vpegs.ms.worker.SubUpdateWorker.schedule(ctx, bgUpdateHours, bgUpdateEnabled)
            // Always refresh subscriptions (servers + limits) when app opens
            lastForegroundRefresh = System.currentTimeMillis()
            refreshAllSubscriptionsFromNetwork(silent = true)
            ensureLivePingLoop()
            themeId = com.vpegs.ms.ui.theme.migrateThemeId(Prefs.loadThemeId(ctx))
            val selId = Prefs.loadSelectedId(ctx)
            selectedServer = servers.find { it.id == selId } ?: servers.firstOrNull { it.isSelected }
            if (selectedServer != null) {
                servers = servers.map { it.copy(isSelected = it.id == selectedServer!!.id) }
            }
            if (VpEgsVpnService.isConnected) {
                connState = ConnState.CONNECTED
                startStats()
            }
            // Built-in free GitHub configs (once)
            ensureBuiltInSubscription(fetch = subscriptions.none { it.id == BuiltInConfigSources.SUB_ID })
            // Background: GitHub update check + download
            checkForAppUpdate(ctx.applicationContext)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun persist() {
        val ctx = appContext ?: return
        // Snapshot on caller thread, write on IO — avoid ANR
        val subs = subscriptions.filter { it.id != com.vpegs.ms.vpn.warp.WarpCore.SUB_ID }
        val srvs = servers // WARP node may be included; reinjected on load
        val cfgs = configByServerId.toMap()
        val sel = selectedServer?.id
        val g = globalProxyMode
        val inv = invertAppProxy
        val auto = autoUpdateOnLaunch
        viewModelScope.launch(Dispatchers.IO) {
            try {
                Prefs.saveSubscriptions(ctx, subs)
                Prefs.saveServers(ctx, srvs)
                Prefs.saveConfigs(ctx, cfgs)
                Prefs.saveSelectedId(ctx, sel)
                Prefs.saveSettings(ctx, g, inv, auto)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }


    // ——— VPN control ———
    fun prepareAndToggle(activity: Activity) {
        if (connState == ConnState.CONNECTED || connState == ConnState.CONNECTING) {
            disconnect(activity)
            return
        }
        val intent = VpnService.prepare(activity)
        if (intent != null) {
            activity.startActivityForResult(intent, REQ_VPN)
        } else {
            connect(activity)
        }
    }

    fun onVpnPermissionResult(activity: Activity, resultCode: Int) {
        if (resultCode == Activity.RESULT_OK) connect(activity)
    }

    private fun mapServiceConnState(): ConnState {
        return when {
            !VpEgsVpnService.isConnected -> ConnState.DISCONNECTED
            !VpEgsVpnService.trafficOk -> ConnState.NO_INTERNET
            else -> ConnState.CONNECTED
        }
    }

    private fun softReconnectVpn(reason: String) {
        if (connState != ConnState.CONNECTED && connState != ConnState.NO_INTERNET) return
        val ctx = appContext ?: return
        val server = selectedServer ?: return
        val cfg = configByServerId[server.id] ?: return
        // Debounce rapid domain edits into one reconnect
        domainReconnectJob?.cancel()
        domainReconnectJob = viewModelScope.launch {
            if (reason.startsWith("domain")) {
                domainApplyStatus = "Применение обхода…"
                kotlinx.coroutines.delay(450) // coalesce bursts
            }
            com.vpegs.ms.core.DebugLog.i("softReconnect: $reason")
            try {
                ctx.startService(Intent(ctx, VpEgsVpnService::class.java).apply {
                    action = VpEgsVpnService.ACTION_DISCONNECT
                })
            } catch (_: Exception) {}
            var w = 0
            while (VpEgsVpnService.isConnected && w < 25) {
                kotlinx.coroutines.delay(200); w++
            }
            kotlinx.coroutines.delay(300)
            try {
                ctx.startForegroundService(Intent(ctx, VpEgsVpnService::class.java).apply {
                    action = VpEgsVpnService.ACTION_CONNECT
                    putExtra(VpEgsVpnService.EXTRA_SERVER_NAME, "${server.flag} ${server.name}")
                    putExtra(VpEgsVpnService.EXTRA_CONFIG_JSON, cfg)
                })
                connState = ConnState.CONNECTING
                if (reason.startsWith("domain")) {
                    domainApplyStatus = "Обход применён · ${domainBypassList.size}"
                    kotlinx.coroutines.delay(2000)
                    domainApplyStatus = ""
                }
            } catch (e: Exception) {
                com.vpegs.ms.core.DebugLog.e("softReconnect", e)
                if (reason.startsWith("domain")) {
                    domainApplyStatus = "Ошибка применения"
                    kotlinx.coroutines.delay(2500)
                    domainApplyStatus = ""
                }
            }
        }
    }

    private fun connect(ctx: Context) {
        var server = selectedServer ?: return
        // WARP: registration is network-bound — always prepare on IO
        if (server.id == com.vpegs.ms.vpn.warp.WarpCore.SERVER_ID) {
            connState = ConnState.CONNECTING
            lastError = "WARP: подготовка…"
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val cfg = com.vpegs.ms.vpn.warp.WarpCore.ensureConfig(ctx)
                    configByServerId[server.id] = cfg
                    try { Prefs.saveConfigs(ctx, configByServerId) } catch (_: Exception) {}
                    withContext(Dispatchers.Main) {
                        lastError = null
                        connectWithConfig(ctx, server, cfg)
                    }
                } catch (e: Exception) {
                    com.vpegs.ms.core.DebugLog.e("warp connect", e)
                    withContext(Dispatchers.Main) {
                        lastError = "WARP: ${e.message}"
                        connState = ConnState.DISCONNECTED
                    }
                }
            }
            return
        }

        var cfg = configByServerId[server.id]
        // Recover after background refresh: reload maps / match by address
        if (cfg.isNullOrBlank()) {
            try {
                configByServerId.putAll(Prefs.loadConfigs(ctx))
                cfg = configByServerId[server.id]
                if (cfg.isNullOrBlank()) {
                    cfg = com.vpegs.ms.data.SecureStore.getConfig(ctx, server.id)
                    if (!cfg.isNullOrBlank()) configByServerId[server.id] = cfg
                }
            } catch (_: Exception) {}
        }
        if (cfg.isNullOrBlank()) {
            val match = servers.firstOrNull {
                it.address == server.address && it.port == server.port &&
                    it.protocol == server.protocol && configByServerId[it.id] != null
            }
            if (match != null) {
                server = match
                selectedServer = match
                cfg = configByServerId[match.id]
                Prefs.saveSelectedId(ctx, match.id)
                com.vpegs.ms.core.DebugLog.i("connect: remapped selection → ${match.name}")
            }
        }
        if (cfg.isNullOrBlank()) {
            lastError = "Нет конфига — обнови подписку"
            com.vpegs.ms.core.DebugLog.e("connect: no config for ${server.name} id=${server.id.take(8)} maps=${configByServerId.size}")
            connState = ConnState.DISCONNECTED
            return
        }
        connectWithConfig(ctx, server, cfg)
    }

    private fun connectWithConfig(ctx: Context, server: ServerNode, cfg: String) {
        com.vpegs.ms.core.DebugLog.i("connect: ${server.name} cfg=${cfg.length}")
        lastError = null
        VpEgsVpnService.lastError = null
        VpEgsVpnService.isConnected = false
        connState = ConnState.CONNECTING
        val app = ctx.applicationContext
        val i = Intent(app, VpEgsVpnService::class.java).apply {
            action = VpEgsVpnService.ACTION_CONNECT
            putExtra(VpEgsVpnService.EXTRA_SERVER_NAME, "${server.flag} ${server.name}")
            putExtra(VpEgsVpnService.EXTRA_CONFIG_JSON, cfg)
        }
        try {
            app.startForegroundService(i)
        } catch (e: Exception) {
            lastError = "startService: ${e.message}"
            connState = ConnState.DISCONNECTED
            return
        }
        try {
            app.getSharedPreferences("vpegs_widget", Context.MODE_PRIVATE).edit()
                .putString("server_name", "${server.flag} ${server.name}")
                .putString("config_json", cfg)
                .apply()
        } catch (_: Exception) {}

        viewModelScope.launch {
            // Poll service state up to 20s
            repeat(40) {
                delay(500)
                if (VpEgsVpnService.isConnected) {
                    // Never promote soft traffic-probe failure into red lastError
                    if (VpEgsVpnService.trafficOk) {
                        if (lastError?.contains("интернет", ignoreCase = true) == true ||
                            lastError?.contains("туннель", ignoreCase = true) == true
                        ) lastError = null
                    }
                    connState = mapServiceConnState()
                    startStats()
                    refreshPublicIp()
                    appContext?.let { VpEgsTileService.requestUpdate(it) }
                    return@launch
                }
                val err = VpEgsVpnService.lastError
                if (!err.isNullOrBlank()) {
                    lastError = err
                    connState = ConnState.DISCONNECTED
                    return@launch
                }
            }
            lastError = VpEgsVpnService.lastError ?: "Таймаут (сервис молчит)"
            connState = ConnState.DISCONNECTED
        }
    }

    private fun disconnect(ctx: Context) {
        connState = ConnState.DISCONNECTING
        lastError = null
        viewModelScope.launch {
            ctx.startService(Intent(ctx, VpEgsVpnService::class.java).apply {
                action = VpEgsVpnService.ACTION_DISCONNECT
            })
            delay(500)
            connState = ConnState.DISCONNECTED
            stopStats()
            stats = ConnectionStats()
            VpEgsVpnService.lastSpeedUp = "0 B/s"
            VpEgsVpnService.lastSpeedDown = "0 B/s"
            VpEgsVpnService.sessionDurationSec = 0L
            VpEgsVpnService.connectedSinceMs = 0L
            VpEgsVpnService.connectedSinceElapsed = 0L
            refreshPublicIp()
            appContext?.let { VpEgsTileService.requestUpdate(it) }
        }
    }

    /**
     * Single stats collector per VPN session.
     * Duration from [VpEgsVpnService.connectedSinceElapsed] (elapsedRealtime).
     * Traffic from device totals delta since session start (best-effort; includes non-VPN).
     */
    private fun startStats() {
        val gen = VpEgsVpnService.sessionGeneration
        if (statsJob?.isActive == true && statsSessionGen == gen) return
        statsJob?.cancel()
        statsSessionGen = gen
        statsJob = viewModelScope.launch {
            val baseRx0 = TrafficStats.getTotalRxBytes()
            val baseTx0 = TrafficStats.getTotalTxBytes()
            var baseRx = if (baseRx0 < 0L) 0L else baseRx0
            var baseTx = if (baseTx0 < 0L) 0L else baseTx0
            var prevRx = baseRx
            var prevTx = baseTx
            var totalUp = 0L
            var totalDown = 0L
            try {
                while (isActive) {
                    val connected = VpEgsVpnService.isConnected
                    if (!connected || VpEgsVpnService.sessionGeneration != gen) break
                    delay(1000)
                    if (VpEgsVpnService.sessionGeneration != gen) break
                    val elapsed0 = VpEgsVpnService.connectedSinceElapsed
                    val sec = if (elapsed0 > 0L) {
                        ((SystemClock.elapsedRealtime() - elapsed0) / 1000L).coerceAtLeast(0L)
                    } else 0L
                    val rx0 = TrafficStats.getTotalRxBytes()
                    val tx0 = TrafficStats.getTotalTxBytes()
                    val rx = if (rx0 < 0L) prevRx else rx0
                    val tx = if (tx0 < 0L) prevTx else tx0
                    // Protect against counter reset
                    val dRx = if (rx >= prevRx) (rx - prevRx) else 0L
                    val dTx = if (tx >= prevTx) (tx - prevTx) else 0L
                    if (rx >= prevRx) prevRx = rx else { baseRx = rx; prevRx = rx }
                    if (tx >= prevTx) prevTx = tx else { baseTx = tx; prevTx = tx }
                    totalDown = (totalDown + dRx).coerceAtLeast(0L)
                    totalUp = (totalUp + dTx).coerceAtLeast(0L)
                    val su = fmtSpeed(dTx)
                    val sd = fmtSpeed(dRx)
                    stats = ConnectionStats(totalUp, totalDown, sec, su, sd)
                    VpEgsVpnService.lastSpeedUp = su
                    VpEgsVpnService.lastSpeedDown = sd
                    VpEgsVpnService.sessionDurationSec = sec
                    if (labsTurbo) {
                        com.vpegs.ms.labs.TurboEngine.onSample(lastPingMs ?: -1, su, sd)
                    }
                    if (labsAdaptive) {
                        com.vpegs.ms.labs.AdaptiveOptimizer.onLatency(lastPingMs ?: -1)
                    }
                }
            } finally {
                if (statsSessionGen == gen) {
                    VpEgsVpnService.lastSpeedUp = "0 B/s"
                    VpEgsVpnService.lastSpeedDown = "0 B/s"
                    // keep last duration until next connect clears
                }
            }
        }
    }

    private fun stopStats() {
        statsJob?.cancel()
        statsJob = null
        statsSessionGen = -1
    }


    fun sessionDurationSec(): Long {
        val e = VpEgsVpnService.connectedSinceElapsed
        if (e <= 0L || !VpEgsVpnService.isConnected) return stats.durationSec
        return ((SystemClock.elapsedRealtime() - e) / 1000L).coerceAtLeast(0L)
    }


    fun updateLabsTurbo(v: Boolean) {
        labsTurbo = v
        appContext?.let { com.vpegs.ms.labs.MstrLabsPrefs.setTurbo(it, v) }
        if (!v) com.vpegs.ms.labs.TurboEngine.lastNote = "Выкл"
    }
    fun updateLabsSmart(v: Boolean) {
        labsSmart = v
        appContext?.let { com.vpegs.ms.labs.MstrLabsPrefs.setSmartSelect(it, v) }
    }
    fun updateLabsDiag(v: Boolean) {
        labsDiag = v
        appContext?.let { com.vpegs.ms.labs.MstrLabsPrefs.setDiagnostics(it, v) }
        if (!v) { labsDiagStatus = ""; labsDiagDetail = "" }
    }
    fun updateLabsPrism(v: Boolean) {
        labsPrism = v
        appContext?.let { com.vpegs.ms.labs.MstrLabsPrefs.setPrism(it, v) }
        if (!v) com.vpegs.ms.labs.PrismDownloadEngine.cancel()
    }
    fun updateLabsAdaptive(v: Boolean) {
        labsAdaptive = v
        appContext?.let { com.vpegs.ms.labs.MstrLabsPrefs.setAdaptive(it, v) }
    }
    
    fun updateLabsUltraPack(v: Boolean) {
        labsUltraPack = v
        appContext?.let { com.vpegs.ms.labs.UltraPackManager.setEnabled(it, v) }
        if (v) {
            val ctx = appContext ?: return
            val st = com.vpegs.ms.labs.UltraPackManager.status(ctx)
            ultraPackStatus = st.message
            ultraPackDetail = "set=${st.resourceSetId} files=${st.fileCount}"
        } else {
            ultraPackStatus = "Выкл"
            ultraPackDetail = ""
        }
    }
    fun runUltraPackVerify() {
        if (ultraPackBusy) return
        val ctx = appContext ?: return
        ultraPackBusy = true
        viewModelScope.launch {
            try {
                ultraPackStatus = com.vpegs.ms.labs.UltraPackManager.verify(ctx)
                val st = com.vpegs.ms.labs.UltraPackManager.status(ctx)
                ultraPackDetail = "set=${st.resourceSetId} files=${st.fileCount}"
            } catch (e: Exception) {
                ultraPackStatus = "Ошибка: ${e.message}"
            } finally {
                ultraPackBusy = false
            }
        }
    }
    fun updateAsIntervalSec(v: Int) {
        asIntervalSec = v
        appContext?.let { com.vpegs.ms.labs.AutoSwitchPrefs.setIntervalSec(it, v) }
    }
    fun updateAsThresholdMs(v: Int) {
        asThresholdMs = v
        appContext?.let { com.vpegs.ms.labs.AutoSwitchPrefs.setThresholdMs(it, v) }
    }
    fun updateAsScope(v: String) {
        asScope = v
        appContext?.let { com.vpegs.ms.labs.AutoSwitchPrefs.setScope(it, v) }
    }
    fun updateLabsAutoSwitch(v: Boolean) {
        labsAutoSwitch = v
        val ctx = appContext ?: return
        com.vpegs.ms.labs.AutoSwitchPrefs.setEnabled(ctx, v)
        if (v) startAutoSwitchEngine() else com.vpegs.ms.labs.AutoSwitchEngine.stop()
    }

    
    /** Always keep ⚙️ WARP 1.1.1.1 first; independent of subscriptions. */
    private fun injectWarpServer(list: List<com.vpegs.ms.data.ServerNode>): List<com.vpegs.ms.data.ServerNode> {
        groupsCacheKey = ""
        groupsCache = emptyList()
        val rest = list.filter { it.id != com.vpegs.ms.vpn.warp.WarpCore.SERVER_ID }
        if (!showWarpServers) {
            // drop virtual sub when hidden
            subscriptions = subscriptions.filter { it.id != com.vpegs.ms.vpn.warp.WarpCore.SUB_ID }
            return rest
        }
        ensureWarpSubscription()
        val warp = com.vpegs.ms.vpn.warp.WarpCore.serverNode(selectedServer?.id)
        return listOf(warp) + rest
    }

    /** Virtual subscription so Servers screen groups WARP (not dropped as orphan). */
    private fun ensureWarpSubscription() {
        if (subscriptions.any { it.id == com.vpegs.ms.vpn.warp.WarpCore.SUB_ID }) return
        subscriptions = listOf(
            com.vpegs.ms.data.Subscription(
                id = com.vpegs.ms.vpn.warp.WarpCore.SUB_ID,
                name = "⚙️ WARP",
                url = "builtin://warp",
                autoUpdate = false,
                serversCount = 1,
                announce = "Cloudflare WARP · WireGuard"
            )
        ) + subscriptions.filter { it.id != com.vpegs.ms.vpn.warp.WarpCore.SUB_ID }
        // Expand WARP group by default
        if (com.vpegs.ms.vpn.warp.WarpCore.SUB_ID !in expandedSubIds) {
            expandedSubIds = expandedSubIds + com.vpegs.ms.vpn.warp.WarpCore.SUB_ID
        }
    }

    fun configJsonFor(id: String): String? = configByServerId[id]

    fun startAutoSwitchEngine() {
        val ctx = appContext ?: return
        if (!com.vpegs.ms.labs.AutoSwitchPrefs.enabled(ctx)) return
        com.vpegs.ms.labs.AutoSwitchEngine.start(
            ctx = ctx,
            listProviders = { servers },
            currentId = { selectedServer?.id },
            configs = { id -> configByServerId[id] },
            onSwitch = { node, reason ->
                withContext(Dispatchers.Main) {
                    selectServer(node)
                    com.vpegs.ms.core.DebugLog.i("autoswitch → ${node.name}: $reason")
                    // Reconnect if VPN was up
                    if (connState == ConnState.CONNECTED || com.vpegs.ms.vpn.VpEgsVpnService.isConnected) {
                        softReconnectVpn("autoswitch")
                    }
                    true
                }
            }
        )
    }

    fun consumeConsoleVpnAction(activity: android.app.Activity?) {
        val a = consoleVpnAction ?: return
        consoleVpnAction = null
        when (a) {
            "start" -> activity?.let { if (connState != ConnState.CONNECTED) prepareAndToggle(it) }
            "stop" -> activity?.let { if (connState == ConnState.CONNECTED || connState == ConnState.NO_INTERNET) prepareAndToggle(it) }
            "restart" -> activity?.let {
                viewModelScope.launch {
                    if (connState == ConnState.CONNECTED) {
                        softReconnectVpn("console")
                    } else prepareAndToggle(it)
                }
            }
            "sub_update" -> refreshAll(false)
            "sub_update_all" -> refreshAll(false)
        }
    }

    fun disableAllLabs() {
        appContext?.let {
            com.vpegs.ms.labs.MstrLabsPrefs.disableAll(it)
            com.vpegs.ms.labs.AutoSwitchPrefs.setEnabled(it, false)
        }
        com.vpegs.ms.labs.AutoSwitchEngine.stop()
        labsTurbo = false; labsSmart = false; labsDiag = false; labsPrism = false; labsAdaptive = false
        labsAutoSwitch = false
        labsUltraPack = false
        ultraPackStatus = "Выкл"; ultraPackDetail = ""
        labsDiagStatus = ""; labsDiagDetail = ""
    }
    fun runLabsDiagnostics() {
        if (labsDiagRunning) return
        labsDiagRunning = true
        labsDiagStatus = "Проверка…"
        viewModelScope.launch {
            try {
                val r = com.vpegs.ms.labs.AdvancedNetworkDiagnostics.run(appContext ?: return@launch)
                labsDiagStatus = if (r.internetViaVpn) "Интернет через VPN OK" else "Проблемы с цепочкой"
                labsDiagDetail = buildString {
                    appendLine("TUN: ${if (r.tunActive) "да" else "нет"}")
                    appendLine("SOCKS 10808: ${if (r.socksLocal) "OK ${r.socksMs}ms" else "нет"}")
                    appendLine("Удалённый TCP: ${if (r.remoteTcp) "OK ${r.remoteMs}ms" else "нет"}")
                    appendLine("DNS: ${if (r.dnsOk) "OK ${r.dnsMs}ms" else "нет"}")
                    append("Интернет via VPN: ${if (r.internetViaVpn) "OK ${r.internetMs}ms" else "нет"}")
                }
            } catch (e: Exception) {
                labsDiagStatus = "Ошибка"
                labsDiagDetail = e.message ?: ""
            } finally {
                labsDiagRunning = false
            }
        }
    }

    /** TCP connect latency; null = unreachable */
    private suspend fun tcpPing(host: String, port: Int, timeoutMs: Int = 3000): Int? =
        withContext(Dispatchers.IO) {
            if (host.isBlank() || port <= 0) return@withContext null
            try {
                val t0 = System.nanoTime()
                Socket().use { s ->
                    s.tcpNoDelay = true
                    s.connect(InetSocketAddress(host, port), timeoutMs)
                }
                ((System.nanoTime() - t0) / 1_000_000L).toInt().coerceAtLeast(1)
            } catch (_: Exception) {
                null
            }
        }


    // ——— Server actions ———
    fun selectServer(s: ServerNode) {
        if (s.id == com.vpegs.ms.vpn.warp.WarpCore.SERVER_ID) {
            // Network registration must not run on main thread
            viewModelScope.launch(Dispatchers.IO) {
                val c = appContext ?: return@launch
                try {
                    lastError = "WARP: регистрация…"
                    val cfg = com.vpegs.ms.vpn.warp.WarpCore.ensureConfig(c)
                    configByServerId[s.id] = cfg
                    com.vpegs.ms.data.Prefs.saveConfigs(c, configByServerId)
                    withContext(Dispatchers.Main) {
                        if (lastError?.startsWith("WARP") == true) lastError = null
                    }
                    com.vpegs.ms.core.DebugLog.i("warp: ready cfg=${cfg.length}")
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        lastError = "WARP: ${e.message}"
                    }
                    com.vpegs.ms.core.DebugLog.e("warp select", e)
                }
            }
        }

        val id = s.id
        // Single selection only — clear every other flag
        servers = servers.map { it.copy(isSelected = it.id == id) }
        selectedServer = servers.find { it.id == id }?.copy(isSelected = true)
            ?: s.copy(isSelected = true)
        val ctx = appContext
        val snap = servers
        // Lightweight persist: selection + server flags only (not all Xray configs)
        if (ctx != null) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    Prefs.saveSelectedId(ctx, id)
                    Prefs.saveServers(ctx, snap)
                } catch (_: Exception) {}
            }
        }
    }

    fun toggleFavorite(id: String) {
        servers = servers.map { if (it.id == id) it.copy(isFavorite = !it.isFavorite) else it }
        if (selectedServer?.id == id) selectedServer = selectedServer?.copy(isFavorite = !selectedServer!!.isFavorite)
        persist()
    }

    fun refreshPublicIp() {
        if (ipLoading) return
        ipLoading = true
        viewModelScope.launch {
            val viaVpn = VpEgsVpnService.isConnected
            publicIp = withContext(Dispatchers.IO) {
                try {
                    val clientBuilder = okhttp3.OkHttpClient.Builder()
                        .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                        .readTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                    // App is excluded from VPN — when connected, force traffic via local SOCKS
                    if (viaVpn) {
                        clientBuilder.proxy(
                            java.net.Proxy(
                                java.net.Proxy.Type.SOCKS,
                                java.net.InetSocketAddress("127.0.0.1", 10808)
                            )
                        )
                    }
                    val client = clientBuilder.build()
                    val urls = listOf(
                        "https://api.ipify.org",
                        "https://ifconfig.me/ip",
                        "https://icanhazip.com"
                    )
                    for (u in urls) {
                        try {
                            val req = okhttp3.Request.Builder().url(u)
                                .header("User-Agent", "curl/8.0").build()
                            client.newCall(req).execute().use { r ->
                                if (r.isSuccessful) {
                                    val body = r.body?.string()?.trim()
                                    if (!body.isNullOrBlank() && body.length < 64) return@withContext body
                                }
                            }
                        } catch (_: Exception) {}
                    }
                    null
                } catch (_: Exception) { null }
            }
            ipLoading = false
            // Cache measured exit IP on the active server
            val ip = publicIp
            publicIpCountry = null
            publicIpFlag = ""
            if (!ip.isNullOrBlank()) {
                val geo = withContext(Dispatchers.IO) { lookupIpCountry(ip) }
                publicIpCountry = geo?.first
                publicIpFlag = geo?.second ?: ""
            }
            val sid = selectedServer?.id
            if (!ip.isNullOrBlank() && sid != null && viaVpn) {
                servers = servers.map {
                    if (it.id == sid) it.copy(exitIp = ip) else it
                }
                selectedServer = selectedServer?.copy(exitIp = ip)
                persist()
            }
            appContext?.getSharedPreferences("vpegs_widget", android.content.Context.MODE_PRIVATE)
                ?.edit()
                ?.putString("last_ip", publicIp ?: "—")
                ?.putString("last_country", publicIpCountry ?: "")
                ?.apply()
            try { com.vpegs.ms.ui.widget.VpEgsWidgetReceiver.updateAll(appContext!!) } catch (_: Exception) {}
        }
    }

    /** @return Pair(countryName, flagEmoji) */
    private fun lookupIpCountry(ip: String): Pair<String, String>? {
        val urls = listOf(
            "http://ip-api.com/json/$ip?fields=status,country,countryCode",
            "https://ipwho.is/$ip"
        )
        val client = okhttp3.OkHttpClient.Builder()
            .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        for (u in urls) {
            try {
                val req = okhttp3.Request.Builder().url(u).header("User-Agent", "VpEgs/1.0").build()
                client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) return@use
                    val body = r.body?.string() ?: return@use
                    val o = org.json.JSONObject(body)
                    if (u.contains("ip-api")) {
                        if (o.optString("status") != "success") return@use
                        val country = o.optString("country").ifBlank { return@use }
                        val cc = o.optString("countryCode")
                        return country to countryFlag(cc)
                    } else {
                        if (!o.optBoolean("success", true)) return@use
                        val country = o.optString("country").ifBlank { return@use }
                        val cc = o.optString("country_code")
                        return country to countryFlag(cc)
                    }
                }
            } catch (_: Exception) {}
        }
        return null
    }

    private fun countryFlag(cc: String): String {
        val c = cc.trim().uppercase()
        if (c.length != 2 || !c.all { it in 'A'..'Z' }) return "🌐"
        val a = 0x1F1E6 + (c[0].code - 'A'.code)
        val b = 0x1F1E6 + (c[1].code - 'A'.code)
        return String(Character.toChars(a)) + String(Character.toChars(b))
    }

    fun pingCurrent() {
        if (isPinging) return
        val s = selectedServer ?: return
        isPinging = true
        workStatus = "Пинг ${s.name}…"
        workProgress = 0.15f
        viewModelScope.launch {
            val samples = mutableListOf<Int>()
            val rounds = pingSeconds.coerceIn(1, 8)
            for (i in 1..rounds) {
                workStatus = "Пинг ${s.name} · замер $i/$rounds"
                workProgress = i.toFloat() / rounds
                val ms = tcpPing(s.address, s.port)
                if (ms != null) samples.add(ms)
                delay(80)
            }
            val avg = if (samples.isNotEmpty()) samples.average().toInt() else null
            lastPingMs = avg
            if (avg != null) {
                servers = servers.map { if (it.id == s.id) it.copy(latencyMs = avg) else it }
                selectedServer = selectedServer?.copy(latencyMs = avg)
            }
            workStatus = if (avg != null) "Пинг: $avg ms" else "Сервер недоступен"
            workProgress = if (avg != null) 1f else 0f
            isPinging = false
            delay(1200)
            if (!isScanningBest) { workStatus = ""; workProgress = 0f }
        }
    }

    fun refreshCurrentServer() {
        pingCurrent()
    }

    /**
     * Parallel TCP probe of all servers.
     * Stages shown in [bestScanStatus]. Only reachable servers compete;
     * winner = lowest RTT. Parallelism limited to 8 to avoid lag.
     */
    private fun looksRussian(s: ServerNode): Boolean {
        val n = (s.name + " " + s.country + " " + s.flag).lowercase()
        if ("🇷🇺" in s.flag || "🇷🇺" in s.name) return true
        if (n.contains("russia") || n.contains("россия") || n.contains("moscow") || n.contains("москва")) return true
        if (Regex("""\bRU[-_\s]""", RegexOption.IGNORE_CASE).containsMatchIn(n)) return true
        // Common RU IP prefixes (rough)
        val ip = s.address
        if (ip.startsWith("5.") || ip.startsWith("31.") || ip.startsWith("37.") ||
            ip.startsWith("46.") || ip.startsWith("77.") || ip.startsWith("78.") ||
            ip.startsWith("79.") || ip.startsWith("85.") || ip.startsWith("89.") ||
            ip.startsWith("90.") || ip.startsWith("91.") || ip.startsWith("92.") ||
            ip.startsWith("93.") || ip.startsWith("94.") || ip.startsWith("95.") ||
            ip.startsWith("176.") || ip.startsWith("178.") || ip.startsWith("185.") ||
            ip.startsWith("188.") || ip.startsWith("193.") || ip.startsWith("194.") ||
            ip.startsWith("195.") || ip.startsWith("212.") || ip.startsWith("213.")
        ) {
            // only if also name hints RU or flag empty
            if ("ru" in n || s.flag.isBlank()) return true
        }
        return false
    }

    fun selectBestServer(activity: android.app.Activity? = null) {
        if (isScanningBest) return
        if (servers.isEmpty()) {
            lastError = "Нет серверов"
            return
        }
        isScanningBest = true
        bestScanProgress = 0f
        bestScanStatus = "1/4 Подготовка списка…"
        workStatus = bestScanStatus
        workProgress = 0f
        viewModelScope.launch {
            try {
                // Measure from device IP, not through current VPN hop
                val act = activity
                if (act != null && (connState == ConnState.CONNECTED || VpEgsVpnService.isConnected)) {
                    bestScanStatus = "1/4 Отключение VPN для прямого замера…"
                    workStatus = bestScanStatus
                    disconnect(act)
                    var waits = 0
                    while ((VpEgsVpnService.isConnected ||
                            connState == ConnState.DISCONNECTING ||
                            connState == ConnState.CONNECTED) && waits < 25
                    ) {
                        delay(200)
                        waits++
                    }
                    delay(400)
                }
                bestScanStatus = "1/4 Подготовка списка…"
                workStatus = bestScanStatus

                var list = servers.toList()
                if (!bestAllSubs && bestSubIds.isNotEmpty()) {
                    list = list.filter { it.subscriptionId in bestSubIds }
                }
                if (!bestAllowRu) {
                    list = list.filter { !looksRussian(it) }
                }
                // Only candidates with a real config blob
                list = list.filter { s ->
                    val c = configByServerId[s.id]
                    !c.isNullOrBlank()
                }

                if (list.isEmpty()) {
                    bestScanStatus = "Нет серверов по фильтрам «Лучший»"
                    workStatus = bestScanStatus
                    return@launch
                }
                val total = list.size.coerceAtLeast(1)
                pingingIds = list.map { it.id }.toSet()
                bestScanStatus = "2/4 Проверка доступности ($total шт.)…"
                workStatus = bestScanStatus
                bestScanProgress = 0.1f
                workProgress = 0.1f

                val sem = Semaphore(8)
                val done = java.util.concurrent.atomic.AtomicInteger(0)
                val results = coroutineScope {
                    list.map { s ->
                        async(Dispatchers.IO) {
                            sem.withPermit {
                                val ms = tcpPing(s.address, s.port, 3500)
                                val n = done.incrementAndGet()
                                withContext(Dispatchers.Main) {
                                    bestScanProgress = 0.1f + 0.7f * (n.toFloat() / total)
                                    workProgress = bestScanProgress
                                    pingingIds = pingingIds - s.id
                                    bestScanStatus = "2/4 Проверка $n/$total · ${s.name.take(28)}"
                                    workStatus = bestScanStatus
                                }
                                s.id to ms
                            }
                        }
                    }.awaitAll()
                }

                pingingIds = emptySet()
                bestScanStatus = "3/4 Отбор доступных…"
                workStatus = bestScanStatus
                val reachable = results.mapNotNull { (id, ms) ->
                    if (ms != null) id to ms else null
                }.toMap()
                servers = servers.map { s ->
                    s.copy(latencyMs = reachable[s.id] ?: s.latencyMs)
                }
                val candidates = servers.filter { it.latencyMs != null && it.latencyMs!! >= 0 }
                val best = if (labsSmart && candidates.isNotEmpty()) {
                    // Multi-metric: lower score wins (latency + soft jitter placeholder from single sample)
                    candidates.minByOrNull { s ->
                        com.vpegs.ms.labs.SmartServerSelector.score(
                            listOf(s.latencyMs ?: -1, s.latencyMs ?: -1)
                        ).score
                    }
                } else {
                    candidates.minByOrNull { it.latencyMs!! }
                }

                bestScanStatus = "4/4 Применение…"
                workStatus = bestScanStatus
                if (best == null) {
                    bestScanStatus = "Ни один сервер не ответил"
                    workStatus = bestScanStatus
                    lastError = bestScanStatus
                } else {
                    selectServer(best)
                    lastPingMs = best.latencyMs
                    bestScanStatus = "Лучший: ${best.name} · ${best.latencyMs} ms"
                    workStatus = bestScanStatus
                    if (autoConnectBest) {
                        bestScanStatus = "Подключение к ${best.name}…"
                        workStatus = bestScanStatus
                        val act = activity
                        if (act != null) {
                            if (connState == ConnState.CONNECTED) {
                                disconnect(act)
                                delay(600)
                                prepareAndToggle(act)
                            } else {
                                prepareAndToggle(act)
                            }
                            delay(1200)
                            refreshPublicIp()
                        } else {
                            // No activity (notification) — connect via service if permission already granted
                            appContext?.let { ctx ->
                                val cfg = configByServerId[best.id]
                                if (!cfg.isNullOrBlank()) {
                                    try {
                                        ctx.startForegroundService(Intent(ctx, VpEgsVpnService::class.java).apply {
                                            action = VpEgsVpnService.ACTION_CONNECT
                                            putExtra(VpEgsVpnService.EXTRA_SERVER_NAME, "${best.flag} ${best.name}")
                                            putExtra(VpEgsVpnService.EXTRA_CONFIG_JSON, cfg)
                                        })
                                    } catch (e: Exception) {
                                        lastError = "Нужно открыть приложение для разрешения VPN"
                                    }
                                }
                            }
                        }
                    }
                }
                bestScanProgress = 1f
                workProgress = 1f
            } finally {
                isScanningBest = false
                pingingIds = emptySet()
                delay(1800)
                bestScanStatus = ""
                bestScanProgress = 0f
                if (!isPinging) {
                    workStatus = ""
                    workProgress = 0f
                }
            }
        }
    }

    fun refreshAll(silent: Boolean = false) {
        viewModelScope.launch {
            val list = servers.toList()
            if (list.isEmpty()) return@launch
            if (!silent) {
                workStatus = "Проверка серверов…"
                workProgress = 0.05f
            }
            pingingIds = list.map { it.id }.toSet()
            val sem = Semaphore(8)
            val done = java.util.concurrent.atomic.AtomicInteger(0)
            val total = list.size
            val avgs = coroutineScope {
                list.map { s ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            val ms = tcpPing(s.address, s.port, 3500)
                            val n = done.incrementAndGet()
                            kotlinx.coroutines.withContext(Dispatchers.Main) {
                                pingingIds = pingingIds - s.id
                                if (!silent) {
                                    workProgress = n.toFloat() / total
                                    workStatus = "Пинг $n/$total · ${s.name.take(24)}"
                                }
                            }
                            s.id to ms
                        }
                    }
                }.awaitAll().toMap()
            }
            servers = servers.map { s ->
                val v = avgs[s.id]
                when {
                    v == null -> s // keep previous latency during partial scans
                    v < 0 -> s.copy(latencyMs = -1)
                    else -> s.copy(latencyMs = v)
                }
            }
            pingingIds = emptySet()
            selectedServer = servers.find { it.id == selectedServer?.id }
            lastPingMs = selectedServer?.latencyMs
            subscriptions = subscriptions.map {
                it.copy(
                    lastUpdated = System.currentTimeMillis(),
                    serversCount = servers.count { s -> s.subscriptionId == it.id }
                )
            }
            if (!silent) {
                workStatus = "Готово"
                workProgress = 1f
                delay(800)
                workStatus = ""
                workProgress = 0f
            }
        }
    }

    fun updateSearch(q: String) { searchQuery = q }
    fun toggleFavoritesFilter() { showOnlyFavorites = !showOnlyFavorites }
    
    /** Ping all servers of one subscription (or all if subId blank). */
    fun pingSubscriptionServers(subId: String = "") {
        viewModelScope.launch {
            val list = if (subId.isBlank()) servers.toList()
            else servers.filter { it.subscriptionId == subId }
            if (list.isEmpty()) return@launch
            workStatus = "Пинг серверов…"
            workProgress = 0.05f
            pingingIds = list.map { it.id }.toSet()
            val sem = Semaphore(8)
            val done = java.util.concurrent.atomic.AtomicInteger(0)
            val total = list.size
            val avgs = coroutineScope {
                list.map { s ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            val ms = tcpPing(s.address, s.port, 3500)
                            val n = done.incrementAndGet()
                            withContext(Dispatchers.Main) {
                                pingingIds = pingingIds - s.id
                                workProgress = n.toFloat() / total
                                workStatus = "Пинг $n/$total · ${s.name.take(24)}"
                            }
                            s.id to ms
                        }
                    }
                }.awaitAll().toMap()
            }
            servers = servers.map { s ->
                if (s.id in avgs) s.copy(latencyMs = avgs[s.id] ?: -1) else s
            }
            selectedServer = servers.find { it.id == selectedServer?.id }
            lastPingMs = selectedServer?.latencyMs
            pingingIds = emptySet()
            workStatus = "Пинг готов"
            workProgress = 1f
            kotlinx.coroutines.delay(900)
            workStatus = ""
            workProgress = 0f
            persist()
        }
    }

fun updateServerSort(s: ServerSort) { serverSort = s }

    fun toggleSubExpanded(id: String) {
        expandedSubIds = if (id in expandedSubIds) expandedSubIds - id else expandedSubIds + id
        appContext?.let { Prefs.saveExpandedSubs(it, expandedSubIds) }
    }

    fun saveTileSettings(
        useBest: Boolean = tileUseBest,
        showSubtitle: Boolean = tileShowSubtitle,
        notifyPick: Boolean = tileNotifyPick,
        onlyFavorites: Boolean = tileOnlyFavorites,
        maxPingMs: Int = tileMaxPingMs
    ) {
        tileUseBest = useBest
        tileShowSubtitle = showSubtitle
        tileNotifyPick = notifyPick
        tileOnlyFavorites = onlyFavorites
        tileMaxPingMs = maxPingMs
        appContext?.let {
            Prefs.saveTileSettings(it, useBest, showSubtitle, notifyPick, onlyFavorites, maxPingMs)
        }
    }

    fun saveBestSettings(allowRu: Boolean, allSubs: Boolean, ids: Set<String>) {
        bestAllowRu = allowRu
        bestAllSubs = allSubs
        bestSubIds = ids
        appContext?.let { Prefs.saveBestSettings(it, allowRu, allSubs, ids) }
        showBestSettings = false
    }

    fun updateShowBuiltin(show: Boolean) {
        showBuiltinServers = show
        groupsCacheKey = ""
        groupsCache = emptyList()
        appContext?.let { Prefs.saveShowBuiltin(it, show) }
    }

    fun updateShowWarp(show: Boolean) {
        showWarpServers = show
        groupsCacheKey = ""
        groupsCache = emptyList()
        appContext?.let { Prefs.saveShowWarp(it, show) }
        if (show) {
            servers = injectWarpServer(servers)
            if (com.vpegs.ms.vpn.warp.WarpCore.SUB_ID !in expandedSubIds) {
                expandedSubIds = expandedSubIds + com.vpegs.ms.vpn.warp.WarpCore.SUB_ID
            }
        } else {
            servers = servers.filter { it.id != com.vpegs.ms.vpn.warp.WarpCore.SERVER_ID }
            if (selectedServer?.id == com.vpegs.ms.vpn.warp.WarpCore.SERVER_ID) {
                selectedServer = servers.firstOrNull()
            }
        }
    }

    fun moveSubscription(from: Int, to: Int) {
        if (from == to) return
        val list = subscriptions.toMutableList()
        if (from !in list.indices || to !in list.indices) return
        val item = list.removeAt(from)
        list.add(to, item)
        subscriptions = list
        appContext?.let { Prefs.saveSubOrder(it, list.map { s -> s.id }) }
        persist()
    }

    fun reorderSubscription(id: String, direction: Int) {
        val idx = subscriptions.indexOfFirst { it.id == id }
        if (idx < 0) return
        moveSubscription(idx, (idx + direction).coerceIn(0, subscriptions.lastIndex))
    }
    fun updateAutoUpdateOnLaunch(v: Boolean) { autoUpdateOnLaunch = v; persist() }
    fun updateGlobalProxyMode(v: Boolean) { globalProxyMode = v; persist() }
    fun updateInvertAppProxy(v: Boolean) {
        if (v == invertAppProxy) return
        invertAppProxy = v
        // Flip toggles visually: was VPN → Напрямую and vice versa
        appProxyList = appProxyList.map { it.copy(proxyEnabled = !it.proxyEnabled) }
        val bypass = appProxyList.filter { !it.proxyEnabled }.map { it.packageName }.toSet()
        appContext?.let {
            Prefs.saveBypassPackages(it, bypass)
            Prefs.saveSettings(it, globalProxyMode, invertAppProxy, autoUpdateOnLaunch)
        }
        persist()
    }
    fun updateShowServerProtocol(v: Boolean) {
        showServerProtocol = v
        appContext?.let { Prefs.saveServersUi(it, showServerProtocol, showServerIp) }
    }
    fun updateShowServerIp(v: Boolean) {
        showServerIp = v
        appContext?.let { Prefs.saveServersUi(it, showServerProtocol, showServerIp) }
    }
    fun updateGlassEffect(v: Boolean) {
        glassEffect = v
        appContext?.let { Prefs.saveGlassEffect(it, v) }
    }
    fun updateKillSwitch(v: Boolean) {
        killSwitch = v
        appContext?.let { Prefs.saveKillSwitch(it, v) }
    }
    fun updateBlockIpv6(v: Boolean) {
        blockIpv6 = v
        appContext?.let { Prefs.saveBlockIpv6(it, v) }
        if (connState == ConnState.CONNECTED) lastError = "IPv6 · реконнект VPN"
    }
    fun updateForceVpnDns(v: Boolean) {
        forceVpnDns = v
        appContext?.let { Prefs.saveForceVpnDns(it, v) }
    }
    fun updateAutoConnect(v: Boolean) {
        autoConnect = v
        appContext?.let {
            Prefs.saveAutoConnect(it, v)
            if (v) com.vpegs.ms.core.NetworkAutoConnect.start(it)
            else com.vpegs.ms.core.NetworkAutoConnect.stop(it)
        }
    }
    fun updateAutoConnectUntrustedOnly(v: Boolean) {
        autoConnectUntrustedOnly = v
        appContext?.let { Prefs.saveAutoConnectUntrustedOnly(it, v) }
    }
    fun updateLocalProxyLan(v: Boolean) {
        localProxyLan = v
        appContext?.let { Prefs.saveLocalProxyLan(it, v) }
        if (connState == ConnState.CONNECTED) lastError = "Локальный прокси · реконнект VPN"
    }
    fun updateHealthMonitor(v: Boolean) {
        healthMonitorOn = v
        appContext?.let { Prefs.saveHealthMonitor(it, v) }
        if (v) com.vpegs.ms.core.HealthMonitor.start {}
        else com.vpegs.ms.core.HealthMonitor.stop()
    }
    fun updateDdnsRefresh(v: Boolean) {
        ddnsRefresh = v
        appContext?.let { Prefs.saveDdnsRefresh(it, v) }
    }
    fun updateTrustedWifiText(text: String) {
        trustedWifiSsids = text
        val set = text.split(',').map { it.trim().trim('"') }.filter { it.isNotEmpty() }.toSet()
        appContext?.let { Prefs.saveTrustedWifi(it, set) }
    }

    fun importConfigText(raw: String) {
        val ctx = appContext ?: return
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                com.vpegs.ms.core.ConfigImporter.importText(ctx, raw)
            }
            if (res.subscriptionUrl != null) {
                addSubscription("", res.subscriptionUrl!!)
                return@launch
            }
            if (res.servers.isNotEmpty()) {
                val existing = servers.toMutableList()
                val ids = existing.map { it.id }.toSet()
                res.servers.forEach { if (it.id !in ids) existing.add(it) }
                servers = existing
                if (res.configs.isNotEmpty()) {
                    val map = Prefs.loadConfigs(ctx).toMutableMap()
                    map.putAll(res.configs)
                    Prefs.saveConfigs(ctx, map)
                }
                Prefs.saveServers(ctx, servers)
            }
            lastError = res.message
        }
    }

    fun refreshTunnelHealth() {
        tunnelHealthText = com.vpegs.ms.core.HealthMonitor.statusText
    }

    fun updateSendHwid(v: Boolean) {
        sendHwid = v
        appContext?.let { Prefs.saveSendHwid(it, v) }
        if (v) showHwidPrompt = false
    }
    
    private fun maybePromptHwid(subId: String, body: String, nodes: List<com.vpegs.ms.data.ServerNode>): Boolean {
        if (sendHwid) return false
        val onlyLocal = nodes.isNotEmpty() && nodes.all {
            it.address in setOf("127.0.0.1", "0.0.0.0", "—", "", "[::1]")
        }
        val stub = nodes.isEmpty() ||
            onlyLocal ||
            com.vpegs.ms.core.HwidHelper.isStubSubscriptionBody(body)
        if (!stub) return false
        pendingHwidRefreshSubId = subId
        showHwidPrompt = true
        workStatus = "Серверов 0, попробуйте включить HWID"
        return true
    }

    fun dismissHwidPrompt() {
        showHwidPrompt = false
        pendingHwidRefreshSubId = null
    }

    fun enableHwidAndRefresh() {
        sendHwid = true
        appContext?.let { Prefs.saveSendHwid(it, true) }
        showHwidPrompt = false
        val id = pendingHwidRefreshSubId
        pendingHwidRefreshSubId = null
        if (id != null) refreshSubscription(id)
    }

    fun checkRussianWhitelist() {
        if (whitelistChecking) return
        whitelistChecking = true
        whitelistStatus = null
        whitelistDetail = "Проверка…"
        viewModelScope.launch {
            try {
                val ctx = appContext
                // Direct path: drop VPN so probes use carrier/Wi‑Fi IP
                val hadVpn = connState == ConnState.CONNECTED || VpEgsVpnService.isConnected
                if (hadVpn && ctx != null) {
                    whitelistDetail = "Отключение VPN…"
                    disconnect(ctx)
                    var w = 0
                    while ((VpEgsVpnService.isConnected || connState == ConnState.DISCONNECTING) && w < 20) {
                        delay(200); w++
                    }
                    delay(300)
                }
                whitelistDetail = "Запросы к сайтам…"
                data class Probe(val name: String, val host: String, val port: Int, val local: Boolean)
                val probes = listOf(
                    Probe("Google", "google.com", 443, false),
                    Probe("YouTube", "www.youtube.com", 443, false),
                    Probe("Yandex", "yandex.ru", 443, true),
                    Probe("VK", "vk.com", 443, true)
                )
                val results = withContext(Dispatchers.IO) {
                    probes.map { p ->
                        val ms = tcpPing(p.host, p.port, 2500)
                        p to ms
                    }
                }
                val foreignOk = results.filter { !it.first.local }.count { it.second != null }
                val localOk = results.filter { it.first.local }.count { it.second != null }
                val detail = results.joinToString(" · ") { (p, ms) ->
                    "${p.name}: ${if (ms != null) "${ms}ms" else "нет"}"
                }
                whitelistDetail = detail
                whitelistStatus = when {
                    localOk == 0 && foreignOk == 0 -> "no_network"
                    localOk > 0 && foreignOk == 0 -> "active"
                    localOk > 0 && foreignOk > 0 -> "inactive"
                    foreignOk > 0 && localOk == 0 -> "inactive"
                    else -> "error"
                }
            } catch (e: Exception) {
                whitelistStatus = "error"
                whitelistDetail = e.message?.take(60) ?: "ошибка"
            } finally {
                whitelistChecking = false
            }
        }
    }

    fun updateThemeId(id: com.vpegs.ms.ui.theme.AppThemeId) {
        themeId = id
        appContext?.let { Prefs.saveThemeId(it, id.name) }
    }
    fun updateBgUpdateEnabled(v: Boolean) {
        bgUpdateEnabled = v
        appContext?.let {
            Prefs.saveBgUpdate(it, bgUpdateEnabled, bgUpdateHours)
            com.vpegs.ms.worker.SubUpdateWorker.schedule(it, bgUpdateHours, bgUpdateEnabled)
        }
    }
    fun updateBgUpdateHours(h: Int) {
        bgUpdateHours = h.coerceIn(1, 48)
        appContext?.let {
            Prefs.saveBgUpdate(it, bgUpdateEnabled, bgUpdateHours)
            com.vpegs.ms.worker.SubUpdateWorker.schedule(it, bgUpdateHours, bgUpdateEnabled)
        }
    }
    fun updatePingSeconds(sec: Int) {
        pingSeconds = sec.coerceIn(1, 15)
        appContext?.let { Prefs.savePingSeconds(it, pingSeconds) }
    }

    fun refreshVpnPresence(ctx: Context) {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        var vpn = false
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            cm.allNetworks.forEach { n ->
                val caps = cm.getNetworkCapabilities(n)
                if (caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true) {
                    vpn = true
                }
            }
        }
        systemVpnActive = vpn && VpEgsVpnService.isConnected
        otherVpnActive = vpn && !VpEgsVpnService.isConnected
        if (VpEgsVpnService.isConnected) {
            val mapped = mapServiceConnState()
            if (connState != mapped) connState = mapped
            // trafficOk=false is reflected only in connState — no lastError spam
            startStats()
        } else if (!VpEgsVpnService.isConnected &&
            (connState == ConnState.CONNECTED || connState == ConnState.NO_INTERNET)
        ) {
            connState = ConnState.DISCONNECTED
        }
    }

    fun addSubscription(name: String, url: String) {
        val subId = UUID.randomUUID().toString()
        val subName = name.ifBlank { "Подписка ${subscriptions.size + 1}" }
        val sub = Subscription(subId, subName, url, serversCount = 0, autoUpdate = true)
        subscriptions = subscriptions + sub
        // Fetch + parse in background
        viewModelScope.launch {
            try {
                workStatus = "Загрузка подписки…"
                workProgress = 0.2f
                val fr = withContext(Dispatchers.IO) { fetchSubscription(url) }
                workStatus = "Разбор серверов…"
                workProgress = 0.55f
                val body = fr.body
                val list = com.vpegs.ms.core.LinkParser.parseSubscriptionBody(body, subId, subName).toMutableList()
                if (list.isEmpty()) {
                    com.vpegs.ms.core.LinkParser.parse(url.trim(), subId)?.let { list.add(it) }
                }
                list.forEach { configByServerId[it.node.id] = it.configJson }
                val nodes = list.map { it.node }
                servers = injectWarpServer(servers.filter { it.id != com.vpegs.ms.vpn.warp.WarpCore.SERVER_ID } + nodes)
                subscriptions = subscriptions.map {
                    if (it.id == subId) it.copy(
                        name = if (fr.title.isNotBlank()) fr.title else it.name,
                        serversCount = nodes.size,
                        lastUpdated = System.currentTimeMillis(),
                        uploadBytes = fr.upload,
                        downloadBytes = fr.download,
                        totalBytes = fr.total,
                        expireAt = fr.expire,
                        announce = fr.announce,
                        webPageUrl = fr.webPage,
                        updateIntervalHours = fr.updateInterval
                    ) else it
                }
                if (selectedServer == null && nodes.isNotEmpty()) {
                    selectServer(nodes.first())
                } else {
                    persist()
                }
                if (!maybePromptHwid(subId, body, nodes)) {
                    workStatus = "Подписка: ${nodes.size} серверов"
                }
                workProgress = 1f
                delay(1600)
                workStatus = ""
                workProgress = 0f
            } catch (e: Exception) {
                e.printStackTrace()
                workStatus = "Ошибка: ${e.message?.take(40)}"
                workProgress = 0f
            }
        }
    }

    data class FetchResult(
        val body: String,
        val upload: Long = 0,
        val download: Long = 0,
        val total: Long = 0,
        val expire: Long = 0,
        val title: String = "",
        val announce: String = "",
        val webPage: String = "",
        val updateInterval: Int = 6
    )

    private fun fetchSubscription(url: String): FetchResult {
        if (url.startsWith("vless://") || url.startsWith("vmess://") ||
            url.startsWith("trojan://") || url.startsWith("ss://")
        ) {
            return FetchResult(body = url)
        }
        val client = okhttp3.OkHttpClient.Builder()
            .connectTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(90, java.util.concurrent.TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
        // Atlanta / Alius panels change body by UA: v2rayNG often gets HWID stub (127.0.0.1),
        // Happ gets full Xray JSON. Prefer Happ-like agents first.
        val ctx = appContext
        val hwidOn = sendHwid && ctx != null
        val hwidHeaders = if (hwidOn) com.vpegs.ms.core.HwidHelper.requestHeaders(ctx!!) else emptyMap()
        val agents = if (hwidOn) {
            listOf("INCY/3.7.0", "Happ/1.0", "Happ/1.0.0", "v2rayNG/1.8.19", "FoXray")
        } else {
            listOf("Happ/1.0", "Happ/1.0.0", "v2rayNG/1.8.19", "clash-meta/1.0", "Mozilla/5.0")
        }
        var best: FetchResult? = null
        var bestScore = -1
        var lastError: Exception? = null
        for (ua in agents) {
            try {
                val rb = okhttp3.Request.Builder()
                    .url(url)
                    .header("User-Agent", ua)
                    .header("Accept", "*/*")
                hwidHeaders.forEach { (k, v) -> rb.header(k, v) }
                val req = rb.get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val body = resp.body?.string() ?: ""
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
                    fun hdr(name: String) = resp.header(name) ?: resp.header(name.lowercase()) ?: ""
                    val title = com.vpegs.ms.core.SubMeta.decodeHeader(hdr("profile-title"))
                    val announce = com.vpegs.ms.core.SubMeta.decodeHeader(hdr("announce"))
                    val interval = hdr("profile-update-interval").toIntOrNull() ?: 6
                    val fr = FetchResult(
                        body = body, upload = up, download = down, total = total, expire = exp,
                        title = title, announce = announce, webPage = hdr("profile-web-page-url"),
                        updateInterval = interval
                    )
                    val score = scoreSubscriptionBody(body)
                    if (score > bestScore) {
                        bestScore = score
                        best = fr
                    }
                    // Good enough (full JSON or many real links) — stop early
                    if (score >= 50) return fr
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        if (best != null && bestScore > 0) return best
        throw lastError ?: IllegalStateException("subscription fetch failed")
    }

    /** Higher = more likely real nodes, not HWID/client stub. */
    private fun scoreSubscriptionBody(body: String): Int {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return 0
        if (com.vpegs.ms.core.HwidHelper.isStubSubscriptionBody(trimmed)) return 1
        // Full Xray JSON array (Alius / Atlanta for Happ UA)
        if (trimmed.startsWith("[")) {
            val n = Regex("\"remarks\"").findAll(trimmed).count()
            return 80 + n.coerceAtMost(40)
        }
        if (trimmed.startsWith("{") && "outbounds" in trimmed) return 60
        var text = trimmed
        // Base64 list of links
        if (!trimmed.contains("://") && trimmed.length > 40) {
            try {
                val decoded = String(
                    android.util.Base64.decode(trimmed, android.util.Base64.DEFAULT)
                )
                text = decoded
            } catch (_: Exception) {
                try {
                    val decoded = String(
                        android.util.Base64.decode(trimmed, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP)
                    )
                    text = decoded
                } catch (_: Exception) {}
            }
        }
        val low = text.lowercase()
        val linkCount = listOf("vless://", "vmess://", "trojan://", "ss://", "hysteria2://")
            .sumOf { p -> Regex(Regex.escape(p)).findAll(low).count() }
        if (linkCount == 0) {
            return if (trimmed.length > 80) 5 else 0
        }
        // Atlanta stub: only 127.0.0.1 / 0.0.0.0 placeholders
        val stubHosts = listOf("127.0.0.1", "0.0.0.0", "[::1]")
        val onlyStub = stubHosts.any { it in text } &&
            !Regex("""@((?!127\.0\.0\.1)(?!0\.0\.0\.0)[a-zA-Z0-9.\-\[\]:]+)""").containsMatchIn(text)
        if (onlyStub || ("не поддерживается" in text.lowercase()) || ("not support" in low)) {
            return 1
        }
        return 20 + linkCount.coerceAtMost(30)
    }

    fun updateSubscription(id: String, name: String, url: String) {
        val old = subscriptions.find { it.id == id } ?: return
        if (id in refreshingSubIds) {
            workStatus = "Уже обновляется…"
            return
        }
        val newUrl = url.ifBlank { old.url }
        val newName = name.ifBlank { old.name }
        if (newUrl.isBlank()) {
            workStatus = "Нет URL подписки"
            lastError = workStatus
            return
        }
        subscriptions = subscriptions.map {
            if (it.id == id) it.copy(name = newName, url = newUrl) else it
        }
        persist()
        viewModelScope.launch {
            refreshingSubIds = refreshingSubIds + id
            workStatus = "Обновление «${old.name.take(24)}»…"
            workProgress = 0.15f
            try {
                val ctx = appContext
                if (ctx == null) {
                    workStatus = "Контекст недоступен"
                    return@launch
                }
                val sub = subscriptions.find { it.id == id } ?: old.copy(name = newName, url = newUrl)
                workProgress = 0.35f
                val result = withContext(Dispatchers.IO) {
                    com.vpegs.ms.core.SubscriptionUpdater.updateOne(ctx, sub, source = "manual")
                }
                workProgress = 0.75f
                // Invalidate server list cache so UI shows new nodes
                groupsCacheKey = ""
                groupsCache = emptyList()
                subscriptions = Prefs.loadSubscriptions(ctx)
                servers = injectWarpServer(Prefs.loadServers(ctx))
                configByServerId.clear()
                configByServerId.putAll(Prefs.loadConfigs(ctx))
                val selId = Prefs.loadSelectedId(ctx)
                selectedServer = servers.find { it.id == selId }
                    ?: servers.firstOrNull { it.isSelected }
                    ?: selectedServer
                if (result.ok) {
                    workStatus = "Обновлено · ${result.serversCount} серверов"
                    if (lastError?.contains("конфига") == true) lastError = null
                } else {
                    val err = result.error?.take(60) ?: "неизвестно"
                    workStatus = "Ошибка: $err"
                    lastError = workStatus
                }
                workProgress = 1f
                delay(2200)
            } catch (e: Exception) {
                com.vpegs.ms.core.DebugLog.e("manual update", e)
                workStatus = "Ошибка: ${e.message?.take(60)}"
                lastError = workStatus
            } finally {
                refreshingSubIds = refreshingSubIds - id
                workProgress = 0f
                delay(400)
                if (refreshingSubIds.isEmpty()) workStatus = ""
            }
        }
    }


    /**
     * Unified refresh entry — same SubscriptionUpdater as manual / worker.
     */
    fun refreshAllSubscriptionsFromNetwork(silent: Boolean = false, onlyAuto: Boolean = false) {
        val ctx = appContext ?: return
        if (refreshRunning) {
            com.vpegs.ms.core.DebugLog.w("refreshAll skipped — already running")
            return
        }
        viewModelScope.launch {
            refreshRunning = true
            if (!silent) {
                workStatus = "Обновление подписок…"
                workProgress = 0.1f
            }
            try {
                val results = withContext(Dispatchers.IO) {
                    com.vpegs.ms.core.SubscriptionUpdater.updateAll(
                        ctx,
                        onlyAutoUpdate = onlyAuto,
                        source = if (onlyAuto) "auto" else "launch"
                    )
                }
                if (results.isEmpty()) {
                    if (!silent) {
                        workStatus = ""
                        workProgress = 0f
                    }
                    return@launch
                }
                subscriptions = Prefs.loadSubscriptions(ctx)
                servers = injectWarpServer(Prefs.loadServers(ctx))
                configByServerId.clear()
                configByServerId.putAll(Prefs.loadConfigs(ctx))
                val selId = Prefs.loadSelectedId(ctx)
                selectedServer = servers.find { it.id == selId }
                    ?: servers.firstOrNull { it.isSelected }
                    ?: servers.firstOrNull {
                        selectedServer != null &&
                            it.address == selectedServer!!.address &&
                            it.port == selectedServer!!.port
                    }
                    ?: selectedServer
                selectedServer?.let { sel ->
                    if (configByServerId[sel.id].isNullOrBlank()) {
                        val alt = servers.firstOrNull {
                            it.address == sel.address && it.port == sel.port &&
                                !configByServerId[it.id].isNullOrBlank()
                        }
                        if (alt != null) selectedServer = alt
                    }
                    selectedServer?.let { Prefs.saveSelectedId(ctx, it.id) }
                }
                if (selectedServer != null && !configByServerId[selectedServer!!.id].isNullOrBlank()) {
                    if (lastError?.contains("конфига") == true) lastError = null
                }
                com.vpegs.ms.core.DebugLog.i(
                    "refresh done: subs=${subscriptions.size} servers=${servers.size} " +
                        "configs=${configByServerId.size} selected=${selectedServer?.name}"
                )
                if (showBuiltinServers) {
                    try { ensureBuiltInSubscription(fetch = false) } catch (_: Exception) {}
                }
                val ok = results.count { it.ok }
                if (!silent) {
                    workStatus = "Подписки: $ok/${results.size}"
                    workProgress = 1f
                    delay(700)
                    workStatus = ""
                    workProgress = 0f
                }
            } catch (e: Exception) {
                com.vpegs.ms.core.DebugLog.e("refreshAll", e)
                if (!silent) {
                    workStatus = "Ошибка обновления: ${e.message?.take(40)}"
                    workProgress = 0f
                }
            } finally {
                refreshRunning = false
            }
        }
    }

    fun onAppForeground() {
        val ctx = appContext ?: return
        com.vpegs.ms.worker.SubUpdateWorker.schedule(ctx, bgUpdateHours, bgUpdateEnabled)
        val now = System.currentTimeMillis()
        if (now - lastForegroundRefresh < 30_000L) {
            com.vpegs.ms.core.DebugLog.i("onAppForeground debounced")
            return
        }
        lastForegroundRefresh = now
        refreshAllSubscriptionsFromNetwork(silent = true, onlyAuto = false)
        // Soft ping of selected server after resume (non-blocking)
        viewModelScope.launch {
            delay(1500)
            val s = selectedServer ?: return@launch
            try {
                val ms = withContext(Dispatchers.IO) { tcpPing(s.address, s.port) }
                if (ms != null) {
                    servers = servers.map { if (it.id == s.id) it.copy(latencyMs = ms) else it }
                    selectedServer = selectedServer?.copy(latencyMs = ms)
                    lastPingMs = ms
                }
            } catch (_: Exception) {}
        }
    }

    
    @Volatile private var livePingStarted = false
    private fun ensureLivePingLoop() {
        if (livePingStarted) return
        livePingStarted = true
        viewModelScope.launch {
            while (true) {
                try {
                    if (livePingEnabled && connState == ConnState.CONNECTED) {
                        val s = selectedServer
                        if (s != null) {
                            val ms = withContext(Dispatchers.IO) { tcpPing(s.address, s.port) }
                            if (ms != null) {
                                lastPingMs = ms
                                VpEgsVpnService.lastLivePingMs = ms
                                servers = servers.map { if (it.id == s.id) it.copy(latencyMs = ms) else it }
                                selectedServer = selectedServer?.copy(latencyMs = ms)
                                // refresh notification text
                                appContext?.let { ctx ->
                                    try {
                                        val intent = Intent(ctx, VpEgsVpnService::class.java)
                                        // service will pick up lastLivePingMs on next notify if we call via static helper
                                    } catch (_: Exception) {}
                                }
                            } else {
                                VpEgsVpnService.lastLivePingMs = null
                            }
                        }
                        delay(livePingIntervalSec * 1000L)
                    } else {
                        delay(3000)
                    }
                } catch (_: Exception) {
                    delay(5000)
                }
            }
        }
    }

    
    fun onVpnConnectedUi() {
        val ctx = appContext ?: return
        if (!Prefs.loadNotifPromptShown(ctx)) {
            showNotifPrompt = true
            return
        }
        if (notifEnabled && Prefs.loadNotifMode(ctx) != "off") {
            try { com.vpegs.ms.vpn.VpnControlService.start(ctx) } catch (_: Exception) {}
        }
    }
    fun acceptNotifPrompt() {
        showNotifPrompt = false
        val ctx = appContext ?: return
        Prefs.saveNotifPromptShown(ctx, true)
        Prefs.saveNotifEnabled(ctx, true)
        notifEnabled = true
        // Service starts only after notification permission is granted (MainActivity)
        pendingNotifServiceStart = true
    }
    fun dismissNotifPrompt() {
        showNotifPrompt = false
        appContext?.let { Prefs.saveNotifPromptShown(it, true) }
    }

    fun invalidateServerGroupsCache() {
        groupsCacheKey = ""
        groupsCache = emptyList()
    }

    fun refreshSubscription(id: String) {
        if (id == BuiltInConfigSources.SUB_ID) {
            refreshBuiltInConfigs()
            return
        }
        val sub = subscriptions.find { it.id == id } ?: return
        updateSubscription(id, sub.name, sub.url)
    }

    fun removeSubscription(id: String) {
        if (id == BuiltInConfigSources.SUB_ID) {
            // Built-in can be cleared of servers but entry stays optional — allow full remove
        }
        val toRemove = servers.filter { it.subscriptionId == id }.map { it.id }
        toRemove.forEach { configByServerId.remove(it) }
        subscriptions = subscriptions.filter { it.id != id }
        servers = injectWarpServer(servers.filter { it.subscriptionId != id && it.id != com.vpegs.ms.vpn.warp.WarpCore.SERVER_ID })
        if (selectedServer?.subscriptionId == id) {
            selectedServer = servers.firstOrNull()
            servers = servers.map { it.copy(isSelected = it.id == selectedServer?.id) }
        }
        persist()
    }

    /** Servers grouped by subscription for HAPP-like UI */
    fun serversBySubscription(): List<Pair<Subscription, List<ServerNode>>> {
        val key = buildString {
            append(servers.size).append('|')
            append(subscriptions.size).append('|')
            append(serverSort.name).append('|')
            append(showOnlyFavorites).append('|')
            append(showBuiltinServers).append('|').append(showWarpServers).append('|')
            append(searchQuery).append('|')
            // Only include latency in cache key when sort depends on ping — avoids full rebuild on every ping tick
            if (serverSort == ServerSort.PING_ASC || serverSort == ServerSort.PING_DESC ||
                serverSort == ServerSort.WORKING_FIRST
            ) {
                append(servers.sumOf { (it.latencyMs ?: 0) })
            }
            append('|').append(servers.count { it.isFavorite })
            append('|').append(subscriptions.joinToString { it.id })
            // Identity of server set (ids) without latency
            append('|').append(servers.sumOf { it.id.hashCode() })
        }
        if (key == groupsCacheKey && groupsCache.isNotEmpty()) return groupsCache

        ensureWarpSubscription()
        // Guarantee WARP node is present even if servers list was wiped
        var list = if (servers.none { it.id == com.vpegs.ms.vpn.warp.WarpCore.SERVER_ID }) {
            injectWarpServer(servers)
        } else servers
        if (!showBuiltinServers) {
            list = list.filter {
                it.subscriptionId != BuiltInConfigSources.SUB_ID ||
                    it.id == com.vpegs.ms.vpn.warp.WarpCore.SERVER_ID
            }
        }
        if (showOnlyFavorites) {
            // WARP always visible unless user searches something else
            list = list.filter {
                it.isFavorite || it.id == com.vpegs.ms.vpn.warp.WarpCore.SERVER_ID
            }
        }
        if (searchQuery.isNotBlank()) {
            val q = searchQuery.lowercase()
            list = list.filter {
                it.name.lowercase().contains(q) ||
                it.country.lowercase().contains(q) ||
                it.protocol.display.lowercase().contains(q) ||
                it.id == com.vpegs.ms.vpn.warp.WarpCore.SERVER_ID && ("warp" in q || "1.1.1.1" in q)
            }
        }
        val warpSub = if (showWarpServers)
            subscriptions.filter { it.id == com.vpegs.ms.vpn.warp.WarpCore.SUB_ID }
        else emptyList()
        val otherSubs = if (showBuiltinServers)
            subscriptions.filter { it.id != com.vpegs.ms.vpn.warp.WarpCore.SUB_ID }
        else subscriptions.filter {
            it.id != BuiltInConfigSources.SUB_ID && it.id != com.vpegs.ms.vpn.warp.WarpCore.SUB_ID
        }
        val subs = warpSub + otherSubs
        val result = subs.mapNotNull { sub ->
            val nodes = list.filter { it.subscriptionId == sub.id }
                .let { nodes ->
                    when (serverSort) {
                        ServerSort.AS_IN_SUB -> nodes
                        ServerSort.WORKING_FIRST -> nodes.sortedBy {
                            when {
                                it.latencyMs == null -> 1
                                it.latencyMs!! < 0 -> 2
                                else -> 0
                            }
                        }
                        ServerSort.NAME_AZ -> nodes.sortedBy { it.name.lowercase() }
                        ServerSort.NAME_ZA -> nodes.sortedByDescending { it.name.lowercase() }
                        ServerSort.PING_ASC -> nodes.sortedBy { lat ->
                            val x = lat.latencyMs
                            when {
                                x == null -> 99998
                                x < 0 -> 99999
                                else -> x
                            }
                        }
                        ServerSort.PING_DESC -> nodes.sortedByDescending { it.latencyMs ?: -1 }
                    }
                }
            if (nodes.isEmpty() && searchQuery.isNotBlank()) null
            else sub to nodes
        }
        groupsCacheKey = key
        groupsCache = result
        return result
    }
    fun toggleSubAutoUpdate(id: String) {
        subscriptions = subscriptions.map { if (it.id == id) it.copy(autoUpdate = !it.autoUpdate) else it }
        persist()
    }
    /** Packages in [directPkgs] → bypass VPN; packages in [scopePkgs] but not direct → through VPN. */
    fun applyDirectAccessPackages(directPkgs: Set<String>, scopePkgs: Set<String>? = null) {
        val scope = scopePkgs ?: directPkgs
        appProxyList = appProxyList.map { app ->
            when {
                app.packageName !in scope -> app
                app.packageName in directPkgs -> app.copy(proxyEnabled = false)
                else -> app.copy(proxyEnabled = true)
            }
        }
        val bypass = appProxyList.filter { !it.proxyEnabled }.map { it.packageName }.toSet()
        appContext?.let { Prefs.saveBypassPackages(it, bypass) }
        workStatus = "Обход обновлён · переподключите VPN"
        viewModelScope.launch {
            kotlinx.coroutines.delay(2200)
            if (workStatus.startsWith("Обход")) workStatus = ""
        }
    }

    fun toggleAppProxy(pkg: String) {
        appProxyList = appProxyList.map { if (it.packageName == pkg) it.copy(proxyEnabled = !it.proxyEnabled) else it }
        // proxyEnabled=false → bypass VPN
        val bypass = appProxyList.filter { !it.proxyEnabled }.map { it.packageName }.toSet()
        val ctx = appContext
        if (ctx != null) {
            Prefs.saveBypassPackages(ctx, bypass)
            Prefs.saveSettings(ctx, globalProxyMode, invertAppProxy, autoUpdateOnLaunch)
        }
        // Auto-reconnect so Builder picks new disallow list
        if (connState == ConnState.CONNECTED || VpEgsVpnService.isConnected) {
            lastError = "Обход: ${bypass.size} прилож. · переподключение…"
            viewModelScope.launch {
                val c = appContext ?: return@launch
                c.startService(Intent(c, VpEgsVpnService::class.java).apply {
                    action = VpEgsVpnService.ACTION_DISCONNECT
                })
                delay(800)
                val server = selectedServer ?: return@launch
                val cfg = configByServerId[server.id] ?: return@launch
                c.startForegroundService(Intent(c, VpEgsVpnService::class.java).apply {
                    action = VpEgsVpnService.ACTION_CONNECT
                    putExtra(VpEgsVpnService.EXTRA_SERVER_NAME, "${server.flag} ${server.name}")
                    putExtra(VpEgsVpnService.EXTRA_CONFIG_JSON, cfg)
                })
                delay(2000)
                lastError = null
                refreshPublicIp()
            }
        }
    }

    fun fmtBytes(b: Long) = when {
        b >= 1_073_741_824 -> "%.2f GB".format(b / 1_073_741_824.0)
        b >= 1_048_576 -> "%.1f MB".format(b / 1_048_576.0)
        b >= 1024 -> "%.0f KB".format(b / 1024.0)
        else -> "$b B"
    }
    fun fmtDuration(sec: Long): String {
        val h = sec / 3600; val m = (sec % 3600) / 60; val s = sec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }
    private fun fmtSpeed(bps: Long) = when {
        bps >= 1_000_000 -> "%.1f MB/s".format(bps / 1_000_000.0)
        bps >= 1_000 -> "%.0f KB/s".format(bps / 1_000.0)
        else -> "$bps B/s"
    }


    fun updateAppSearch(q: String) { appSearch = q }

    fun addAdWhitelist(raw: String): Boolean {
        val d = com.vpegs.ms.core.TunConfigAdapter.normalizeDomain(raw)
        if (d.isBlank()) return false
        if (d in adWhitelist) return true
        adWhitelist = adWhitelist + d
        appContext?.let { Prefs.saveAdWhitelist(it, adWhitelist) }
        if (connState == ConnState.CONNECTED) lastError = "Whitelist · реконнект VPN"
        return true
    }

    fun removeAdWhitelist(domain: String) {
        adWhitelist = adWhitelist.filter { it != domain }
        appContext?.let { Prefs.saveAdWhitelist(it, adWhitelist) }
        if (connState == ConnState.CONNECTED) lastError = "Whitelist · реконнект VPN"
    }

    fun updateAdBlockMaster(v: Boolean) {
        adBlockMaster = v
        appContext?.let { com.vpegs.ms.core.AdBlockEngine.setMasterEnabled(it, v) }
        softReconnectVpn("adblock-master")
    }
    fun updateAdBlockProfile(profile: String) {
        adBlockProfile = profile
        appContext?.let {
            com.vpegs.ms.core.AdBlockEngine.setProfile(
                it,
                if (profile == "strict") com.vpegs.ms.core.AdBlockEngine.Profile.STRICT
                else com.vpegs.ms.core.AdBlockEngine.Profile.COMFORT
            )
        }
        softReconnectVpn("adblock-profile")
    }
    fun updateAdBlockLists() {
        val ctx = appContext ?: return
        if (adListUpdating) return
        adListUpdating = true
        viewModelScope.launch {
            try {
                val n = withContext(Dispatchers.IO) {
                    com.vpegs.ms.core.AdBlockEngine.updateLists(ctx)
                }
                adListInfo = com.vpegs.ms.core.AdBlockEngine.lastUpdateInfo(ctx)
            adBlockMaster = com.vpegs.ms.core.AdBlockEngine.masterEnabled(ctx)
            adBlockProfile = if (com.vpegs.ms.core.AdBlockEngine.profile(ctx) == com.vpegs.ms.core.AdBlockEngine.Profile.STRICT) "strict" else "comfort"
                lastError = if (n < 0) "Не удалось скачать списки"
                else "Скачано $n доменов"
            } catch (e: Exception) {
                lastError = "Списки: ${e.message?.take(80)}"
            } finally {
                adListUpdating = false
            }
        }
    }

    fun addDomainBypass(raw: String): Boolean {
        val d = com.vpegs.ms.core.TunConfigAdapter.normalizeDomain(raw)
        if (d.isBlank()) return false
        if (d in domainBypassList) return true
        if (domainBypassList.size >= com.vpegs.ms.core.TunConfigAdapter.MAX_BYPASS_DOMAINS) {
            lastError = "Лимит ${com.vpegs.ms.core.TunConfigAdapter.MAX_BYPASS_DOMAINS} доменов"
            return false
        }
        domainBypassList = domainBypassList + d
        appContext?.let { Prefs.saveDomainBypass(it, domainBypassList) }
        com.vpegs.ms.core.DebugLog.i("domain + $d total=${domainBypassList.size}")
        if (connState == ConnState.CONNECTED || connState == ConnState.NO_INTERNET) {
            softReconnectVpn("domain-add")
        }
        return true
    }

    fun removeDomainBypass(domain: String) {
        domainBypassList = domainBypassList.filter { it != domain }
        appContext?.let { Prefs.saveDomainBypass(it, domainBypassList) }
        com.vpegs.ms.core.DebugLog.i("domain - $domain total=${domainBypassList.size}")
        if (connState == ConnState.CONNECTED || connState == ConnState.NO_INTERNET) {
            softReconnectVpn("domain-remove")
        }
    }

    fun toggleAppAdBlock(pkg: String) {
        appProxyList = appProxyList.map {
            if (it.packageName == pkg) it.copy(adBlockEnabled = !it.adBlockEnabled) else it
        }
        persistAdBlock()
    }

    fun setAllAdBlock(enabled: Boolean) {
        appProxyList = appProxyList.map { it.copy(adBlockEnabled = enabled) }
        persistAdBlock()
    }

    private fun persistAdBlock() {
        val pkgs = appProxyList.filter { it.adBlockEnabled }.map { it.packageName }.toSet()
        appContext?.let {
            Prefs.saveAdBlockPackages(it, pkgs)
            // dual write already in Prefs — log count for diagnostics
            com.vpegs.ms.core.DebugLog.i("adblock save pkgs=${pkgs.size}")
        }
        if (connState == ConnState.CONNECTED || connState == ConnState.NO_INTERNET) {
            lastError = if (pkgs.isEmpty()) "Реклама: выкл · переподключение…"
            else "Реклама: ${pkgs.size} прилож. · применение…"
            // Auto soft-reconnect so Xray rules reload without manual checkbox dance
            softReconnectVpn("adblock")
        }
    }

    fun loadInstalledApps(context: Context) {
        if (appsLoading) return
        if (appProxyList.isNotEmpty()) return // already loaded — avoid ANR on tab switch
        appsLoading = true
        viewModelScope.launch {
            try {
                val list = withContext(Dispatchers.IO) {
                    val pm = context.packageManager
                    val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                    val bypass = Prefs.loadBypassPackages(context)
                    val adblock = Prefs.loadAdBlockPackages(context)
                    apps
                        .filter { pm.getLaunchIntentForPackage(it.packageName) != null }
                        .map { ai ->
                            val isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                            val name = try { pm.getApplicationLabel(ai).toString() } catch (_: Exception) { ai.packageName }
                            AppProxyItem(
                                packageName = ai.packageName,
                                appName = name,
                                isSystem = isSystem,
                                // false = bypass VPN (direct)
                                proxyEnabled = ai.packageName !in bypass,
                                adBlockEnabled = ai.packageName in adblock,
                                icon = null
                            )
                        }
                        .sortedWith(compareBy({ it.isSystem }, { it.appName.lowercase() }))
                }
                appProxyList = list
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                appsLoading = false
            }
        }
    }

    companion object { const val REQ_VPN = 1001 }


    /** Create / refresh built-in VpEgs Config from public GitHub mirrors. */
    fun ensureBuiltInSubscription(fetch: Boolean = true) {
        if (subscriptions.none { it.id == BuiltInConfigSources.SUB_ID }) {
            val sub = Subscription(
                id = BuiltInConfigSources.SUB_ID,
                name = BuiltInConfigSources.SUB_NAME,
                url = BuiltInConfigSources.SUB_URL,
                autoUpdate = true,
                announce = "VpEgs Config ⭐ · единый список серверов"
            )
            subscriptions = listOf(sub) + subscriptions
            persist()
        } else {
            // Migrate old GitHub multi-source URL → single endpoint
            subscriptions = subscriptions.map {
                if (it.id == BuiltInConfigSources.SUB_ID)
                    it.copy(
                        name = BuiltInConfigSources.SUB_NAME,
                        url = BuiltInConfigSources.SUB_URL,
                        announce = it.announce.ifBlank { "VpEgs Config ⭐ · единый список серверов" }
                    )
                else it
            }
        }
        if (fetch) refreshBuiltInConfigs()
    }

    fun refreshBuiltInConfigs() {
        viewModelScope.launch {
            workStatus = "Загрузка VpEgs Config…"
            workProgress = 0.1f
            try {
                val client = okhttp3.OkHttpClient.Builder()
                    .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
                    .followRedirects(true)
                    .build()
                val body = withContext(Dispatchers.IO) {
                    val url = BuiltInConfigSources.PRIMARY_URL
                    val req = okhttp3.Request.Builder()
                        .url(url)
                        .header("User-Agent", "VpEgs/${BuildConfig.VERSION_NAME}")
                        .header("Accept", "application/json, text/plain, */*")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IllegalStateException("HTTP ${resp.code} @ $url")
                        }
                        resp.body?.string().orEmpty()
                    }
                }
                if (body.isBlank()) throw IllegalStateException("Пустой ответ")

                workStatus = "Разбор серверов…"
                workProgress = 0.55f

                // Prefer JSON { configs: ["vless://…", …] }; fallback to raw subscription body
                val linkText = withContext(Dispatchers.Default) {
                    extractBuiltinLinks(body)
                }
                val parsed = withContext(Dispatchers.Default) {
                    com.vpegs.ms.core.LinkParser.parseSubscriptionBody(
                        linkText,
                        BuiltInConfigSources.SUB_ID,
                        BuiltInConfigSources.SUB_NAME
                    )
                }
                val seen = HashSet<String>()
                val unique = parsed.filter { item ->
                    val key = "${item.node.protocol}|${item.node.address}|${item.node.port}"
                    seen.add(key)
                }.take(BuiltInConfigSources.MAX_SERVERS)

                // CRITICAL: remove stale configs FIRST, then write new ones.
                // Previously we wrote new configs then removed oldIds — stable IDs
                // matched and wiped the configs we just added → servers visible, VPN dead.
                val newIds = unique.map { it.node.id }.toSet()
                val oldIds = servers.filter { it.subscriptionId == BuiltInConfigSources.SUB_ID }.map { it.id }.toSet()
                (oldIds - newIds).forEach { configByServerId.remove(it) }
                unique.forEach { configByServerId[it.node.id] = it.configJson }
                val nodes = unique.map { it.node.copy(subscriptionId = BuiltInConfigSources.SUB_ID) }
                servers = injectWarpServer(servers.filter { it.subscriptionId != BuiltInConfigSources.SUB_ID } + nodes)

                subscriptions = subscriptions.map {
                    if (it.id == BuiltInConfigSources.SUB_ID) it.copy(
                        url = BuiltInConfigSources.SUB_URL,
                        serversCount = nodes.size,
                        lastUpdated = System.currentTimeMillis(),
                        announce = "VpEgs Config ⭐ · ${nodes.size} серверов"
                    ) else it
                }
                if (nodes.isEmpty()) {
                    // Keep previous servers/configs on empty parse
                    workStatus = "VpEgs Config: 0 серверов (список сохранён)"
                    workProgress = 0f
                    delay(1500)
                    workStatus = ""
                    return@launch
                }
                val keep = selectedServer?.id?.let { id -> nodes.find { it.id == id } }
                when {
                    keep != null -> {
                        selectedServer = keep.copy(isSelected = true)
                        servers = servers.map { it.copy(isSelected = it.id == keep.id) }
                        persist()
                    }
                    selectedServer == null -> selectServer(nodes.first())
                    else -> persist()
                }
                com.vpegs.ms.core.DebugLog.i("builtin refresh nodes=${nodes.size} configs=${configByServerId.size}")
                workStatus = "VpEgs Config ⭐: ${nodes.size} серверов"
                workProgress = 1f
                delay(1000)
                workStatus = ""
                workProgress = 0f
            } catch (e: Exception) {
                e.printStackTrace()
                workStatus = "Ошибка VpEgs Config: ${e.message?.take(48)}"
                workProgress = 0f
            }
        }
    }

    /** Normalize remote body to newline-separated share links. */
    private fun extractBuiltinLinks(body: String): String {
        val trimmed = body.trim()
        if (trimmed.startsWith("{")) {
            try {
                val obj = org.json.JSONObject(trimmed)
                val arr = obj.optJSONArray("configs")
                    ?: obj.optJSONArray("servers")
                    ?: obj.optJSONArray("list")
                if (arr != null) {
                    val sb = StringBuilder(arr.length() * 64)
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i).trim()
                        if (s.isNotEmpty()) {
                            if (sb.isNotEmpty()) sb.append('\n')
                            sb.append(s)
                        }
                    }
                    if (sb.isNotEmpty()) return sb.toString()
                }
            } catch (_: Exception) { /* fall through */ }
        }
        if (trimmed.startsWith("[")) {
            try {
                val arr = org.json.JSONArray(trimmed)
                // array of links or objects
                val sb = StringBuilder()
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i).trim()
                    if (s.startsWith("vless://") || s.startsWith("vmess://") ||
                        s.startsWith("trojan://") || s.startsWith("ss://")
                    ) {
                        if (sb.isNotEmpty()) sb.append('\n')
                        sb.append(s)
                    }
                }
                if (sb.isNotEmpty()) return sb.toString()
            } catch (_: Exception) { }
        }
        return trimmed
    }


    fun checkForAppUpdate(ctx: Context) {
        if (updateChecking || updateDownloading) {
            workStatus = if (updateDownloading) "Загрузка обновления…" else "Проверка обновлений…"
            return
        }
        viewModelScope.launch {
            updateChecking = true
            workStatus = "Проверка обновлений…"
            workProgress = 0.08f
            try {
                // Keep valid cache for current/newer codes; only prune older leftovers
                AppUpdater.deleteCached(ctx, BuildConfig.VERSION_CODE)
                val remote = withContext(Dispatchers.IO) {
                    try {
                        AppUpdater.fetchLatest()
                    } catch (e: Exception) {
                        com.vpegs.ms.core.DebugLog.e("fetchLatest", e)
                        null
                    }
                }
                if (remote == null) {
                    workStatus = "Не удалось проверить обновления (сеть/GitHub)"
                    workProgress = 0f
                    kotlinx.coroutines.delay(1800)
                    workStatus = ""
                    return@launch
                }
                if (!AppUpdater.isNewer(remote)) {
                    updateAvailable = false
                    showUpdateBanner = false
                    workStatus = "Установлена актуальная версия (${BuildConfig.VERSION_NAME})"
                    workProgress = 1f
                    kotlinx.coroutines.delay(1600)
                    workStatus = ""
                    workProgress = 0f
                    return@launch
                }
                updateVersionCode = remote.versionCode
                updateVersionName = remote.versionName
                updateAvailable = true
                workStatus = "Найдено обновление: ${remote.versionName}"
                workProgress = 0.35f

                if (AppUpdater.hasCachedApk(ctx, remote.versionCode)) {
                    updateDownloaded = true
                    updateDownloading = false
                    updateProgress = 1f
                    updateApkPath = AppUpdater.apkFile(ctx, remote.versionCode).absolutePath
                    showUpdateBanner = !AppUpdater.isDismissed(ctx, remote.versionCode)
                    workStatus = "Обновление уже загружено"
                    workProgress = 1f
                    kotlinx.coroutines.delay(1400)
                    workStatus = ""
                    workProgress = 0f
                    return@launch
                }

                if (AppUpdater.isDismissed(ctx, remote.versionCode) &&
                    !AppUpdater.canOfferInstall(ctx, remote.versionCode)
                ) {
                    showUpdateBanner = false
                    workStatus = "Обновление ${remote.versionName} доступно (в настройках)"
                    workProgress = 1f
                    kotlinx.coroutines.delay(1600)
                    workStatus = ""
                    workProgress = 0f
                    return@launch
                }

                showUpdateBanner = true
                updateChecking = false
                updateDownloading = true
                updateProgress = 0f
                workStatus = "Загрузка обновления…"
                workProgress = 0.45f
                val file = withContext(Dispatchers.IO) {
                    AppUpdater.download(ctx, remote) { p ->
                        updateProgress = p
                        workProgress = 0.45f + p * 0.5f
                    }
                }
                updateDownloading = false
                if (file != null) {
                    updateDownloaded = true
                    updateApkPath = file.absolutePath
                    updateProgress = 1f
                    workStatus = "Обновление загружено"
                    workProgress = 1f
                } else {
                    workStatus = "Не удалось скачать обновление"
                    workProgress = 0f
                }
                kotlinx.coroutines.delay(1600)
                workStatus = ""
                workProgress = 0f
            } catch (e: Exception) {
                com.vpegs.ms.core.DebugLog.e("checkForAppUpdate", e)
                workStatus = "Ошибка: ${e.message?.take(50) ?: "неизвестно"}"
                workProgress = 0f
                kotlinx.coroutines.delay(1800)
                workStatus = ""
            } finally {
                updateChecking = false
                updateDownloading = false
            }
        }
    }

    fun dismissUpdateBanner(ctx: Context) {
        showUpdateBanner = false
        if (updateVersionCode > 0) AppUpdater.dismiss(ctx, updateVersionCode)
    }

    fun installUpdate(activity: android.app.Activity) {
        val path = updateApkPath ?: return
        val f = java.io.File(path)
        if (!f.exists()) return
        val ok = AppUpdater.install(activity, f)
        if (!ok) {
            lastError = "Не удалось открыть установщик"
        }
    }

    fun declineUpdateInstall(ctx: Context) {
        if (updateVersionCode > 0) AppUpdater.recordDecline(ctx, updateVersionCode)
        if (AppUpdater.isDismissed(ctx, updateVersionCode)) {
            showUpdateBanner = false
            updateAvailable = false
        }
    }

    fun clearUpdateCacheAfterInstall(ctx: Context) {
        AppUpdater.deleteCached(ctx, BuildConfig.VERSION_CODE)
        updateAvailable = false
        updateDownloaded = false
        updateApkPath = null
        showUpdateBanner = false
    }

    fun updateHapticsEnabled(on: Boolean) {
        hapticsEnabled = on
        appContext?.let { Prefs.saveHapticsEnabled(it, on) }
    }

    fun restoreRuDomains() {
        val ctx = appContext ?: return
        domainBypassList = Prefs.restoreDefaultDomainsKeepUser(ctx)
        workStatus = "Базовые RU-домены восстановлены"
    }

    fun openServerDetail(s: com.vpegs.ms.data.ServerNode) {
        serverDetailTarget = s
    }
    fun closeServerDetail() { serverDetailTarget = null }

    fun openSubSettings(sub: com.vpegs.ms.data.Subscription) {
        subSettingsTarget = sub
    }
    fun closeSubSettings() { subSettingsTarget = null }

    fun applySubOverride(subId: String, autoUpdate: Boolean?, intervalHours: Int?, pingAfter: Boolean?) {
        val ctx = appContext ?: return
        try {
            val obj = org.json.JSONObject(Prefs.loadSubOverrides(ctx))
            val entry = obj.optJSONObject(subId) ?: org.json.JSONObject()
            if (autoUpdate != null) entry.put("autoUpdate", autoUpdate)
            if (intervalHours != null) entry.put("intervalHours", intervalHours)
            if (pingAfter != null) entry.put("pingAfter", pingAfter)
            entry.put("custom", true)
            obj.put(subId, entry)
            Prefs.saveSubOverrides(ctx, obj.toString())
            // apply autoUpdate to subscription model
            if (autoUpdate != null) {
                subscriptions = subscriptions.map {
                    if (it.id == subId) it.copy(autoUpdate = autoUpdate) else it
                }
                persist()
            }
        } catch (_: Exception) {}
    }

    fun resetSubOverride(subId: String) {
        val ctx = appContext ?: return
        try {
            val obj = org.json.JSONObject(Prefs.loadSubOverrides(ctx))
            obj.remove(subId)
            Prefs.saveSubOverrides(ctx, obj.toString())
        } catch (_: Exception) {}
    }

    fun renameServer(id: String, newName: String) {
        val name = newName.trim()
        if (name.isEmpty()) return
        servers = servers.map { if (it.id == id) it.copy(name = name) else it }
        if (selectedServer?.id == id) selectedServer = selectedServer?.copy(name = name)
        val ctx = appContext ?: return
        try {
            val obj = org.json.JSONObject(Prefs.loadServerNameOverrides(ctx))
            obj.put(id, name)
            Prefs.saveServerNameOverrides(ctx, obj.toString())
        } catch (_: Exception) {}
        persist()
    }

}
