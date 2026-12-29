package com.vpegs.ms.data

import android.content.Context
import java.util.HashSet
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistent storage for subscriptions, servers, Xray configs and settings.
 */
object Prefs {
    private const val NAME = "vpegs_data"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)
    /** For labs modules that need SharedPreferences access. */
    fun spPublic(ctx: Context) = sp(ctx)

    fun saveSubscriptions(ctx: Context, list: List<Subscription>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject()
                .put("id", s.id)
                .put("name", s.name)
                .put("url", s.url)
                .put("lastUpdated", s.lastUpdated)
                .put("autoUpdate", s.autoUpdate)
                .put("updateIntervalHours", s.updateIntervalHours)
                .put("serversCount", s.serversCount)
                .put("uploadBytes", s.uploadBytes)
                .put("downloadBytes", s.downloadBytes)
                .put("totalBytes", s.totalBytes)
                .put("expireAt", s.expireAt)
                .put("announce", s.announce)
                .put("supportUrl", s.supportUrl)
                .put("webPageUrl", s.webPageUrl)
            )
        }
        sp(ctx).edit().putString("subscriptions", arr.toString()).apply()
    }

    fun loadSubscriptions(ctx: Context): List<Subscription> {
        val raw = sp(ctx).getString("subscriptions", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val seen = HashSet<String>()
            val out = ArrayList<Subscription>(arr.length())
            for (i in 0 until arr.length()) {
                try {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    if (id.isBlank() || !seen.add(id)) continue
                    out.add(
                        Subscription(
                            id = id,
                            name = o.optString("name").ifBlank { "Подписка" },
                            url = o.optString("url"),
                            lastUpdated = o.optLong("lastUpdated", System.currentTimeMillis()),
                            autoUpdate = o.optBoolean("autoUpdate", true),
                            updateIntervalHours = o.optInt("updateIntervalHours", 6).coerceIn(1, 168),
                            serversCount = o.optInt("serversCount", 0).coerceAtLeast(0),
                            uploadBytes = o.optLong("uploadBytes", 0).coerceAtLeast(0),
                            downloadBytes = o.optLong("downloadBytes", 0).coerceAtLeast(0),
                            totalBytes = o.optLong("totalBytes", 0).coerceAtLeast(0),
                            expireAt = o.optLong("expireAt", 0).coerceAtLeast(0),
                            announce = o.optString("announce", ""),
                            supportUrl = o.optString("supportUrl", ""),
                            webPageUrl = o.optString("webPageUrl", "")
                        )
                    )
                } catch (_: Exception) { /* isolate bad entry */ }
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveServers(ctx: Context, list: List<ServerNode>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject()
                .put("id", s.id)
                .put("name", s.name)
                .put("country", s.country)
                .put("flag", s.flag)
                .put("protocol", s.protocol.name)
                .put("latencyMs", s.latencyMs ?: -1)
                .put("isFavorite", s.isFavorite)
                .put("isSelected", s.isSelected)
                .put("address", s.address).put("exitIp", s.exitIp)
                .put("port", s.port)
                .put("rawConfig", s.rawConfig)
                .put("subscriptionId", s.subscriptionId)
            )
        }
        sp(ctx).edit().putString("servers", arr.toString()).apply()
    }

    fun loadServers(ctx: Context): List<ServerNode> {
        val raw = sp(ctx).getString("servers", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val seen = HashSet<String>()
            val out = ArrayList<ServerNode>(arr.length())
            for (i in 0 until arr.length()) {
                try {
                    val o = arr.optJSONObject(i) ?: continue
                    var id = o.optString("id")
                    if (id.isBlank()) id = "srv-$i-${o.optString("address")}-${o.optInt("port")}"
                    // Deduplicate ids — LazyColumn keys must be unique
                    if (!seen.add(id)) {
                        id = "$id#$i"
                        if (!seen.add(id)) continue
                    }
                    val proto = try {
                        Protocol.valueOf(o.optString("protocol", "VLESS"))
                    } catch (_: Exception) { Protocol.VLESS }
                    val lat = o.optInt("latencyMs", -1)
                    out.add(
                        ServerNode(
                            id = id,
                            name = o.optString("name").ifBlank { o.optString("address").ifBlank { "Server" } },
                            country = o.optString("country"),
                            flag = o.optString("flag").ifBlank { "🌐" },
                            protocol = proto,
                            latencyMs = if (!o.has("latencyMs")) null else if (lat < 0) -1 else lat,
                            isFavorite = o.optBoolean("isFavorite", false),
                            isSelected = o.optBoolean("isSelected", false),
                            address = o.optString("address"),
                            exitIp = o.optString("exitIp"),
                            port = o.optInt("port", 443).let { if (it in 1..65535) it else 443 },
                            rawConfig = o.optString("rawConfig"),
                            subscriptionId = o.optString("subscriptionId")
                        )
                    )
                } catch (_: Exception) { /* isolate */ }
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveConfigs(ctx: Context, map: Map<String, String>) {
        // Plain prefs only — Keystore write per key caused ANR on large maps
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        sp(ctx).edit().putString("configs", obj.toString()).apply()
    }

    fun loadConfigs(ctx: Context): Map<String, String> {
        val raw = sp(ctx).getString("configs", null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            obj.keys().asSequence().associateWith { obj.getString(it) }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveSelectedId(ctx: Context, id: String?) {
        sp(ctx).edit().putString("selected_id", id).apply()
    }

    fun loadSelectedId(ctx: Context): String? =
        sp(ctx).getString("selected_id", null)

    fun saveSettings(
        ctx: Context,
        globalProxy: Boolean,
        invertProxy: Boolean,
        autoUpdate: Boolean
    ) {
        sp(ctx).edit()
            .putBoolean("global_proxy", globalProxy)
            .putBoolean("invert_proxy", invertProxy)
            .putBoolean("auto_update", autoUpdate)
            .apply()
    }

    fun loadGlobalProxy(ctx: Context) = sp(ctx).getBoolean("global_proxy", true)
    fun loadInvertProxy(ctx: Context) = sp(ctx).getBoolean("invert_proxy", false)
    fun loadAutoUpdate(ctx: Context) = sp(ctx).getBoolean("auto_update", true)

    fun saveThemeId(ctx: Context, id: String) {
        sp(ctx).edit().putString("theme_id", id).apply()
    }
    fun loadThemeId(ctx: Context): String =
        sp(ctx).getString("theme_id", "MIDNIGHT_BLUE") ?: "MIDNIGHT_BLUE"

    fun savePingSeconds(ctx: Context, sec: Int) {
        sp(ctx).edit().putInt("ping_seconds", sec.coerceIn(1, 15)).apply()
    }
    fun loadPingSeconds(ctx: Context): Int =
        sp(ctx).getInt("ping_seconds", 5).coerceIn(1, 15)

    fun saveBypassPackages(ctx: Context, pkgs: Set<String>) {
        val copy = HashSet(pkgs)
        sp(ctx).edit()
            .putStringSet("bypass_pkgs", copy)
            .putString("bypass_pkgs_str", copy.sorted().joinToString("\n"))
            .apply()
    }
    fun saveDomainBypass(ctx: Context, domains: List<String>) {
        val cleaned = domains.map { com.vpegs.ms.core.TunConfigAdapter.normalizeDomain(it) }
            .filter { it.isNotEmpty() }.distinct()
        val joined = cleaned.joinToString("\n")
        sp(ctx).edit()
            .putString("domain_bypass", joined)
            .putString("domain_bypass_backup", joined)
            .putLong("routing_stamp", System.currentTimeMillis())
            .apply()
    }
    fun loadDomainBypass(ctx: Context): List<String> {
        var s = sp(ctx).getString("domain_bypass", "") ?: ""
        if (s.isBlank()) s = sp(ctx).getString("domain_bypass_backup", "") ?: ""
        return s.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    fun saveAdBlockPackages(ctx: Context, pkgs: Set<String>) {
        sp(ctx).edit()
            .putStringSet("adblock_pkgs", HashSet(pkgs))
            .putString("adblock_pkgs_str", pkgs.joinToString("\n"))
            .putLong("routing_stamp", System.currentTimeMillis())
            .apply()
    }
    fun saveAdWhitelist(ctx: Context, domains: List<String>) {
        sp(ctx).edit().putString("adblock_whitelist", domains.joinToString("\n")).apply()
    }
    fun loadAdWhitelist(ctx: Context): List<String> {
        val s = sp(ctx).getString("adblock_whitelist", "") ?: ""
        return s.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    fun loadAdBlockPackages(ctx: Context): Set<String> {
        val set = sp(ctx).getStringSet("adblock_pkgs", null)
        if (!set.isNullOrEmpty()) return set
        val str = sp(ctx).getString("adblock_pkgs_str", null).orEmpty()
        if (str.isBlank()) return emptySet()
        return str.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun loadBypassPackages(ctx: Context): Set<String> {
        val fromSet = sp(ctx).getStringSet("bypass_pkgs", null)?.let { HashSet(it) } ?: HashSet()
        val fromStr = sp(ctx).getString("bypass_pkgs_str", null)
            ?.split("\n")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
        return if (fromSet.isNotEmpty()) fromSet else HashSet(fromStr)
    }

    fun saveBgUpdate(ctx: Context, enabled: Boolean, hours: Int) {
        sp(ctx).edit().putBoolean("bg_update", enabled).putInt("bg_update_hours", hours.coerceIn(1, 48)).apply()
    }
    fun loadBgUpdate(ctx: Context) = sp(ctx).getBoolean("bg_update", false)
    fun loadBgUpdateHours(ctx: Context) = sp(ctx).getInt("bg_update_hours", 6).coerceIn(1, 48)

    fun saveServersUi(ctx: Context, showProtocol: Boolean, showIp: Boolean) {
        sp(ctx).edit()
            .putBoolean("show_server_protocol", showProtocol)
            .putBoolean("show_server_ip", showIp)
            .apply()
    }
    fun loadShowServerProtocol(ctx: Context) = sp(ctx).getBoolean("show_server_protocol", true)
    fun loadShowServerIp(ctx: Context) = sp(ctx).getBoolean("show_server_ip", true)

    fun saveGlassEffect(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean("glass_effect", enabled).apply()
    }
    fun loadGlassEffect(ctx: Context): Boolean = sp(ctx).getBoolean("glass_effect", true)

    fun saveSendHwid(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean("send_hwid", enabled).apply()
    }
    fun loadSendHwid(ctx: Context): Boolean = sp(ctx).getBoolean("send_hwid", false)

    fun saveSubOrder(ctx: Context, ids: List<String>) {
        sp(ctx).edit().putString("sub_order", ids.joinToString("|")).apply()
    }
    fun loadSubOrder(ctx: Context): List<String> {
        val s = sp(ctx).getString("sub_order", "") ?: ""
        return if (s.isBlank()) emptyList() else s.split("|").filter { it.isNotBlank() }
    }
    fun saveShowBuiltin(ctx: Context, show: Boolean) {
        sp(ctx).edit().putBoolean("show_builtin", show).apply()
    }
    fun loadShowBuiltin(ctx: Context): Boolean = sp(ctx).getBoolean("show_builtin", true)
    fun saveShowWarp(ctx: Context, show: Boolean) {
        sp(ctx).edit().putBoolean("show_warp", show).apply()
    }
    fun loadShowWarp(ctx: Context): Boolean = sp(ctx).getBoolean("show_warp", true)

    fun saveExpandedSubs(ctx: Context, ids: Set<String>) {
        sp(ctx).edit().putString("expanded_subs", ids.joinToString("|")).apply()
    }
    fun loadExpandedSubs(ctx: Context): Set<String> {
        val s = sp(ctx).getString("expanded_subs", null) ?: return emptySet()
        return s.split("|").filter { it.isNotBlank() }.toSet()
    }

    fun saveBestSettings(ctx: Context, allowRu: Boolean, allSubs: Boolean, subIds: Set<String>) {
        sp(ctx).edit()
            .putBoolean("best_allow_ru", allowRu)
            .putBoolean("best_all_subs", allSubs)
            .putString("best_sub_ids", subIds.joinToString("|"))
            .apply()
    }
    fun loadBestAllowRu(ctx: Context) = sp(ctx).getBoolean("best_allow_ru", true)
    fun loadBestAllSubs(ctx: Context) = sp(ctx).getBoolean("best_all_subs", true)
    fun saveTileSettings(
        ctx: Context,
        useBest: Boolean,
        showSubtitle: Boolean,
        notifyPick: Boolean,
        onlyFavorites: Boolean,
        maxPingMs: Int
    ) {
        sp(ctx).edit()
            .putBoolean("tile_use_best", useBest)
            .putBoolean("tile_show_subtitle", showSubtitle)
            .putBoolean("tile_notify_pick", notifyPick)
            .putBoolean("tile_only_favorites", onlyFavorites)
            .putInt("tile_max_ping_ms", maxPingMs)
            .apply()
    }
    fun loadTileUseBest(ctx: Context) = sp(ctx).getBoolean("tile_use_best", true)
    fun loadTileShowSubtitle(ctx: Context) = sp(ctx).getBoolean("tile_show_subtitle", true)
    fun loadTileNotifyPick(ctx: Context) = sp(ctx).getBoolean("tile_notify_pick", true)
    fun loadTileOnlyFavorites(ctx: Context) = sp(ctx).getBoolean("tile_only_favorites", false)
    fun loadTileMaxPingMs(ctx: Context) = sp(ctx).getInt("tile_max_ping_ms", 0)

    fun loadBestSubIds(ctx: Context): Set<String> {
        val s = sp(ctx).getString("best_sub_ids", "") ?: ""
        return s.split("|").filter { it.isNotBlank() }.toSet()
    }

    // --- Security / network features ---
    fun saveKillSwitch(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean("kill_switch", enabled).apply()
    }
    fun loadKillSwitch(ctx: Context): Boolean = sp(ctx).getBoolean("kill_switch", false)

    fun saveBlockIpv6(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean("block_ipv6", enabled).apply()
    }
    fun loadBlockIpv6(ctx: Context): Boolean = sp(ctx).getBoolean("block_ipv6", true)

    fun saveForceVpnDns(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean("force_vpn_dns", enabled).apply()
    }
    fun loadForceVpnDns(ctx: Context): Boolean = sp(ctx).getBoolean("force_vpn_dns", true)

    fun saveAutoConnect(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean("auto_connect", enabled).apply()
    }
    fun loadAutoConnect(ctx: Context): Boolean = sp(ctx).getBoolean("auto_connect", false)

    fun saveAutoConnectUntrustedOnly(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean("auto_connect_untrusted", enabled).apply()
    }
    fun loadAutoConnectUntrustedOnly(ctx: Context): Boolean =
        sp(ctx).getBoolean("auto_connect_untrusted", true)

    fun saveTrustedWifi(ctx: Context, ssids: Set<String>) {
        sp(ctx).edit().putStringSet("trusted_wifi", HashSet(ssids)).apply()
    }
    fun loadTrustedWifi(ctx: Context): Set<String> =
        sp(ctx).getStringSet("trusted_wifi", emptySet()) ?: emptySet()

    fun saveLocalProxyLan(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean("local_proxy_lan", enabled).apply()
    }
    fun loadLocalProxyLan(ctx: Context): Boolean = sp(ctx).getBoolean("local_proxy_lan", false)

    fun saveHealthMonitor(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean("health_monitor", enabled).apply()
    }
    fun loadHealthMonitor(ctx: Context): Boolean = sp(ctx).getBoolean("health_monitor", true)

    fun saveDdnsRefresh(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean("ddns_refresh", enabled).apply()
    }
    fun loadDdnsRefresh(ctx: Context): Boolean = sp(ctx).getBoolean("ddns_refresh", true)


    /** Bumped when domain/ad rules change — VPN should rebuild config. */
    fun touchRoutingStamp(ctx: Context) {
        sp(ctx).edit().putLong("routing_stamp", System.currentTimeMillis()).apply()
    }
    fun loadRoutingStamp(ctx: Context): Long = sp(ctx).getLong("routing_stamp", 0L)


    fun saveHapticsEnabled(ctx: Context, on: Boolean) {
        sp(ctx).edit().putBoolean("haptics_enabled", on).apply()
    }
    fun loadHapticsEnabled(ctx: Context) = sp(ctx).getBoolean("haptics_enabled", true)

    /** Seed RU domains once; never overwrite user list. */
    fun ensureDefaultDomains(ctx: Context): List<String> {
        val seeded = sp(ctx).getBoolean("ru_domains_seeded_v1", false)
        val current = loadDomainBypass(ctx)
        if (seeded) return current
        val merged = (current + com.vpegs.ms.core.RuDomains.DEFAULT).map {
            it.trim().lowercase().removePrefix("http://").removePrefix("https://").trimEnd('/')
        }.filter { it.isNotEmpty() && '.' in it }.distinct()
        saveDomainBypass(ctx, merged)
        sp(ctx).edit().putBoolean("ru_domains_seeded_v1", true).apply()
        return merged
    }

    fun restoreDefaultDomainsKeepUser(ctx: Context): List<String> {
        val current = loadDomainBypass(ctx).toSet()
        val defaults = com.vpegs.ms.core.RuDomains.DEFAULT.toSet()
        val userOnly = current - defaults
        val merged = (defaults + userOnly).toList().sorted()
        saveDomainBypass(ctx, merged)
        return merged
    }

    // Per-subscription overrides: JSON map subId -> { autoUpdate?, intervalHours?, pingAfterUpdate? }
    fun saveSubOverrides(ctx: Context, json: String) {
        sp(ctx).edit().putString("sub_overrides", json).apply()
    }
    fun loadSubOverrides(ctx: Context): String = sp(ctx).getString("sub_overrides", "{}") ?: "{}"

    // Per-server display name overrides
    fun saveServerNameOverrides(ctx: Context, json: String) {
        sp(ctx).edit().putString("server_name_overrides", json).apply()
    }
    fun loadServerNameOverrides(ctx: Context): String =
        sp(ctx).getString("server_name_overrides", "{}") ?: "{}"


    fun saveNotifEnabled(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("notif_enabled", v).apply() }
    fun loadNotifEnabled(ctx: Context) = sp(ctx).getBoolean("notif_enabled", true)
    fun saveNotifShowServer(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("notif_show_server", v).apply() }
    fun loadNotifShowServer(ctx: Context) = sp(ctx).getBoolean("notif_show_server", true)
    fun saveNotifShowPing(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("notif_show_ping", v).apply() }
    fun loadNotifShowPing(ctx: Context) = sp(ctx).getBoolean("notif_show_ping", true)
    fun saveNotifShowSpeed(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("notif_show_speed", v).apply() }
    fun loadNotifShowSpeed(ctx: Context) = sp(ctx).getBoolean("notif_show_speed", true)
    fun saveNotifShowDuration(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("notif_show_duration", v).apply() }
    fun loadNotifShowDuration(ctx: Context) = sp(ctx).getBoolean("notif_show_duration", true)
    fun saveNotifBtnToggle(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("notif_btn_toggle", v).apply() }
    fun loadNotifBtnToggle(ctx: Context) = sp(ctx).getBoolean("notif_btn_toggle", true)
    fun saveNotifBtnBest(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("notif_btn_best", v).apply() }
    fun loadNotifBtnBest(ctx: Context) = sp(ctx).getBoolean("notif_btn_best", true)
    fun saveAutoConnectBest(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("auto_connect_best", v).apply() }
    fun loadAutoConnectBest(ctx: Context) = sp(ctx).getBoolean("auto_connect_best", true)
    fun saveLivePingInterval(ctx: Context, sec: Int) { sp(ctx).edit().putInt("live_ping_sec", sec.coerceIn(5, 120)).apply() }
    fun loadLivePingInterval(ctx: Context) = sp(ctx).getInt("live_ping_sec", 30).coerceIn(5, 120)
    fun saveLivePingEnabled(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("live_ping", v).apply() }
    fun loadLivePingEnabled(ctx: Context) = sp(ctx).getBoolean("live_ping", true)


    fun saveNotifMode(ctx: Context, mode: String) { sp(ctx).edit().putString("notif_mode", mode).apply() }
    fun loadNotifMode(ctx: Context) = sp(ctx).getString("notif_mode", "always") ?: "always"
    fun saveBootRestoreNotif(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("boot_restore_notif", v).apply() }
    fun loadBootRestoreNotif(ctx: Context) = sp(ctx).getBoolean("boot_restore_notif", true)
    fun saveBootRestoreVpn(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("boot_restore_vpn", v).apply() }
    fun loadBootRestoreVpn(ctx: Context) = sp(ctx).getBoolean("boot_restore_vpn", false)
    fun saveNotifPromptShown(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("notif_prompt_shown", v).apply() }
    fun loadNotifPromptShown(ctx: Context) = sp(ctx).getBoolean("notif_prompt_shown", false)
    fun saveSettingsExpanded(ctx: Context, key: String, expanded: Boolean) {
        sp(ctx).edit().putBoolean("set_exp_$key", expanded).apply()
    }
    fun loadSettingsExpanded(ctx: Context, key: String, default: Boolean = false) =
        sp(ctx).getBoolean("set_exp_$key", default)




    fun saveAppIconId(ctx: Context, id: String) {
        sp(ctx).edit().putString("app_icon_id", id).apply()
    }
    fun loadAppIconId(ctx: Context): String =
        sp(ctx).getString("app_icon_id", "blue_cyan") ?: "blue_cyan"


    // ——— MstrLabs (all default false) ———
    fun mstrLabsTurbo(ctx: Context) = sp(ctx).getBoolean("mstrlabs_turbo", false)
    fun setMstrLabsTurbo(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("mstrlabs_turbo", v).apply()
    fun mstrLabsSmart(ctx: Context) = sp(ctx).getBoolean("mstrlabs_smart", false)
    fun setMstrLabsSmart(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("mstrlabs_smart", v).apply()
    fun mstrLabsDiag(ctx: Context) = sp(ctx).getBoolean("mstrlabs_diag", false)
    fun setMstrLabsDiag(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("mstrlabs_diag", v).apply()
    fun mstrLabsPrism(ctx: Context) = sp(ctx).getBoolean("mstrlabs_prism", false)
    fun setMstrLabsPrism(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("mstrlabs_prism", v).apply()
    fun mstrLabsAdaptive(ctx: Context) = sp(ctx).getBoolean("mstrlabs_adaptive", false)
    fun setMstrLabsAdaptive(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("mstrlabs_adaptive", v).apply()
    fun mstrLabsDisableAll(ctx: Context) {
        sp(ctx).edit()
            .putBoolean("mstrlabs_turbo", false)
            .putBoolean("mstrlabs_smart", false)
            .putBoolean("mstrlabs_diag", false)
            .putBoolean("mstrlabs_prism", false)
            .putBoolean("mstrlabs_adaptive", false)
            .apply()
    }

}
