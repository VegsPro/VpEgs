package com.vpegs.ms.core

import android.content.Context
import com.vpegs.ms.data.Prefs
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * AdBlock Engine 2.0 — DNS/domain filtering for Xray routing + dns.hosts.
 *
 * Architecture (VpnService → TUN → hev → Xray SOCKS):
 * - Blocked domains → outbound "block" (blackhole) + optional dns hosts → 127.0.0.1
 * - No MITM / no TLS inspection
 * - Lists from dns-routing-lists (comfort/strict domains.txt) + builtin fallback
 *
 * Per-app UI: Xray cannot apply domain rules per Android UID on this path.
 * Enabling adblock for any selected app (or master) enables domain blocking for
 * all traffic that goes through the VPN. Documented in UI.
 */
object AdBlockEngine {

    enum class Profile { COMFORT, STRICT }

    private const val LIST_COMFORT = "adblock_comfort.txt"
    private const val LIST_STRICT = "adblock_strict.txt"
    private const val META_FILE = "adblock_meta.json"
    private const val CUSTOM_BLOCK = "adblock_custom_block.txt"
    private const val CUSTOM_ALLOW = "adblock_custom_allow.txt"

    private const val URL_COMFORT =
        "https://raw.githubusercontent.com/vathmiel/dns-routing-lists/dist/comfort/domains.txt"
    private const val URL_STRICT =
        "https://raw.githubusercontent.com/vathmiel/dns-routing-lists/dist/strict/domains.txt"
    private const val URL_FALLBACK =
        "https://adguardteam.github.io/HostlistsRegistry/assets/filter_1.txt"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** Runtime counters (session). */
    val dnsChecked = AtomicLong(0)
    val dnsBlocked = AtomicLong(0)

    @Volatile private var cachedDomains: List<String>? = null
    @Volatile private var cachedProfile: String? = null
    @Volatile private var cachedStamp: Long = 0L

    val BUILTIN = listOf(
        "doubleclick.net", "googleadservices.com", "googlesyndication.com",
        "pagead2.googlesyndication.com", "adservice.google.com", "ads.google.com",
        "google-analytics.com", "googletagmanager.com", "googletagservices.com",
        "ads.facebook.com", "an.facebook.com",
        "ads.twitter.com", "ads-twitter.com", "adnxs.com", "adsrvr.org",
        "adform.net", "criteo.com", "taboola.com", "outbrain.com",
        "applovin.com", "unityads.unity3d.com", "mopub.com", "vungle.com",
        "adcolony.com", "chartboost.com", "adjust.com", "appsflyer.com",
        "moatads.com", "scorecardresearch.com",
        "yandexadexchange.net", "an.yandex.ru", "ads.yandex.ru", "adfox.ru",
        "ads.vk.com", "ad.mail.ru", "reklama.mail.ru", "target.my.com",
        "pubmatic.com", "openx.net", "rubiconproject.com",
        "amazon-adsystem.com", "advertising.com", "adsafeprotected.com",
        "casalemedia.com", "smartadserver.com", "lijit.com"
    )

    fun profile(ctx: Context): Profile {
        val s = Prefs.spPublic(ctx).getString("adblock_profile", "comfort") ?: "comfort"
        return if (s.equals("strict", true)) Profile.STRICT else Profile.COMFORT
    }

    fun setProfile(ctx: Context, p: Profile) {
        Prefs.spPublic(ctx).edit()
            .putString("adblock_profile", if (p == Profile.STRICT) "strict" else "comfort")
            .apply()
    }

    fun masterEnabled(ctx: Context): Boolean =
        Prefs.spPublic(ctx).getBoolean("adblock_master", false)

    fun setMasterEnabled(ctx: Context, v: Boolean) {
        Prefs.spPublic(ctx).edit().putBoolean("adblock_master", v).apply()
    }

    /** Effective: master OR any per-app checkbox (legacy). */
    fun isEffectivelyEnabled(ctx: Context): Boolean {
        if (masterEnabled(ctx)) return true
        return Prefs.loadAdBlockPackages(ctx).isNotEmpty()
    }

    private fun listFile(ctx: Context, p: Profile) =
        File(ctx.filesDir, if (p == Profile.STRICT) LIST_STRICT else LIST_COMFORT)

    fun metaFile(ctx: Context) = File(ctx.filesDir, META_FILE)

    fun lastUpdateInfo(ctx: Context): String {
        val m = metaFile(ctx)
        if (!m.exists()) return "профиль ${profile(ctx).name.lowercase()} · встроенный список"
        return try {
            val j = JSONObject(m.readText())
            val n = j.optInt("count", 0)
            val p = j.optString("profile", "comfort")
            val at = j.optString("updatedAt", "")
            "профиль $p · $n правил · $at"
        } catch (_: Exception) {
            "локальный список"
        }
    }

    fun ruleCount(ctx: Context): Int = loadDomains(ctx).size

    /**
     * Load domains for current profile: custom block + remote/local list + builtin.
     * Custom allow applied later by TunConfigAdapter whitelist.
     */
    fun loadDomains(ctx: Context): List<String> {
        val p = profile(ctx)
        val f = listFile(ctx, p)
        val stamp = (if (f.exists()) f.lastModified() else 0L) xor
            File(ctx.filesDir, CUSTOM_BLOCK).let { if (it.exists()) it.lastModified() else 0L }
        val hit = cachedDomains
        if (hit != null && cachedProfile == p.name && cachedStamp == stamp) return hit

        val out = LinkedHashSet<String>(4096)
        BUILTIN.forEach { out.add(normalizeDomain(it)) }
        try {
            if (f.exists()) {
                f.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        parseLine(line)?.let { out.add(it) }
                    }
                }
            }
        } catch (e: Exception) {
            DebugLog.e("adblock load", e)
        }
        loadCustomBlock(ctx).forEach { out.add(it) }
        val list = out.filter { it.isNotBlank() }.toList()
        cachedDomains = list
        cachedProfile = p.name
        cachedStamp = stamp
        return list
    }

    fun invalidateCache() {
        cachedDomains = null
        cachedStamp = 0L
    }

    fun loadCustomBlock(ctx: Context): Set<String> = readDomainFile(File(ctx.filesDir, CUSTOM_BLOCK))
    fun loadCustomAllow(ctx: Context): Set<String> = readDomainFile(File(ctx.filesDir, CUSTOM_ALLOW))

    fun addCustomBlock(ctx: Context, domain: String) {
        val n = normalizeDomain(domain)
        if (n.isBlank()) return
        val set = loadCustomBlock(ctx).toMutableSet()
        set.add(n)
        writeDomainFile(File(ctx.filesDir, CUSTOM_BLOCK), set)
    }

    fun removeCustomBlock(ctx: Context, domain: String) {
        val set = loadCustomBlock(ctx).toMutableSet()
        set.remove(normalizeDomain(domain))
        writeDomainFile(File(ctx.filesDir, CUSTOM_BLOCK), set)
    }

    fun addCustomAllow(ctx: Context, domain: String) {
        val n = normalizeDomain(domain)
        if (n.isBlank()) return
        val set = loadCustomAllow(ctx).toMutableSet()
        set.add(n)
        writeDomainFile(File(ctx.filesDir, CUSTOM_ALLOW), set)
    }

    fun removeCustomAllow(ctx: Context, domain: String) {
        val set = loadCustomAllow(ctx).toMutableSet()
        set.remove(normalizeDomain(domain))
        writeDomainFile(File(ctx.filesDir, CUSTOM_ALLOW), set)
    }

    /**
     * Download list for current profile. Atomic replace; never wipe on failure.
     * @return number of domains written, or -1 on failure
     */
    fun updateLists(ctx: Context): Int {
        val p = profile(ctx)
        val url = if (p == Profile.STRICT) URL_STRICT else URL_COMFORT
        val domains = LinkedHashSet<String>()
        var ok = false
        try {
            ok = downloadParse(url, domains)
            if (!ok || domains.size < 50) {
                DebugLog.w("adblock primary failed or too small, fallback")
                domains.clear()
                ok = downloadParse(URL_FALLBACK, domains)
            }
        } catch (e: Exception) {
            DebugLog.e("adblock update", e)
            ok = false
        }
        if (!ok || domains.isEmpty()) {
            DebugLog.w("adblock update failed — keeping previous list")
            return -1
        }
        // Merge high-value builtin
        BUILTIN.forEach { domains.add(normalizeDomain(it)) }
        val target = listFile(ctx, p)
        val tmp = File(target.parentFile, target.name + ".tmp")
        try {
            tmp.bufferedWriter().use { w ->
                domains.forEach { w.write(it); w.newLine() }
            }
            if (!tmp.renameTo(target)) {
                target.writeText(tmp.readText())
                tmp.delete()
            }
            val meta = JSONObject()
                .put("profile", p.name.lowercase())
                .put("count", domains.size)
                .put("updatedAt", java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                    .format(java.util.Date()))
                .put("url", url)
            metaFile(ctx).writeText(meta.toString())
            invalidateCache()
            DebugLog.i("adblock updated profile=${p.name} count=${domains.size}")
            return domains.size
        } catch (e: Exception) {
            DebugLog.e("adblock write", e)
            try { tmp.delete() } catch (_: Exception) {}
            return -1
        }
    }

    private fun downloadParse(url: String, out: MutableSet<String>): Boolean {
        val etagKey = "adblock_etag_" + url.hashCode()
        // ETag stored in meta companion file
        val reqBuilder = Request.Builder().url(url).get()
        val resp = client.newCall(reqBuilder.build()).execute()
        if (!resp.isSuccessful) {
            resp.close()
            return false
        }
        val body = resp.body?.string().orEmpty()
        resp.close()
        if (body.isBlank()) return false
        body.lineSequence().forEach { line ->
            parseLine(line)?.let { out.add(it) }
        }
        return out.isNotEmpty()
    }

    /**
     * Parse hosts / AdGuard / plain domain line → normalized domain or null.
     */
    fun parseLine(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty() || s.startsWith("#") || s.startsWith("!")) return null
        // AdGuard ||domain^
        if (s.startsWith("||")) {
            s = s.removePrefix("||")
            s = s.substringBefore('^').substringBefore('$').substringBefore('/')
        }
        // hosts: 0.0.0.0 domain or 127.0.0.1 domain
        if (s.startsWith("0.0.0.0") || s.startsWith("127.0.0.1") || s.startsWith("::1")) {
            val parts = s.split(Regex("\\s+"))
            if (parts.size >= 2) s = parts[1]
        }
        // strip comments
        s = s.substringBefore('#').substringBefore('!').trim()
        if (s.startsWith("http://") || s.startsWith("https://")) {
            s = s.removePrefix("https://").removePrefix("http://")
            s = s.substringBefore('/').substringBefore('?')
        }
        return normalizeDomain(s)
    }

    fun normalizeDomain(input: String): String {
        var s = input.trim().lowercase()
        if (s.isEmpty()) return ""
        s = s.removePrefix("*.")
        s = s.trim('.')
        if (s.isEmpty() || ' ' in s) return ""
        if (!s.contains('.')) return ""
        // reject pure IP
        if (s.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$"))) return ""
        // basic label check
        if (s.length > 253) return ""
        return s
    }

    /**
     * True if [host] is blocked by [blocked] set (exact or parent domain match).
     * example.com blocks a.example.com; notexample.com does not match example.com.
     */
    fun matches(host: String, blocked: Set<String>): Boolean {
        var h = normalizeDomain(host)
        if (h.isEmpty()) return false
        dnsChecked.incrementAndGet()
        while (true) {
            if (h in blocked) {
                dnsBlocked.incrementAndGet()
                return true
            }
            val i = h.indexOf('.')
            if (i <= 0) break
            h = h.substring(i + 1)
            if (!h.contains('.')) break // don't match public suffix alone naively for 2-part
        }
        return false
    }

    fun diagnose(ctx: Context, domain: String): String {
        val n = normalizeDomain(domain)
        if (n.isBlank()) return "некорректный домен"
        val allow = loadCustomAllow(ctx) + Prefs.loadAdWhitelist(ctx).map { normalizeDomain(it) }.toSet()
        if (allow.any { n == it || n.endsWith(".$it") }) {
            return "$n → РАЗРЕШЁН (пользовательское исключение)"
        }
        val blocked = loadDomains(ctx).toSet()
        return if (matches(n, blocked)) {
            "$n → БЛОК (список ${profile(ctx).name.lowercase()}, правил=${blocked.size})"
        } else {
            "$n → пропуск (нет правила)"
        }
    }

    private fun readDomainFile(f: File): Set<String> {
        if (!f.exists()) return emptySet()
        return try {
            f.readLines().mapNotNull { parseLine(it) }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun writeDomainFile(f: File, set: Set<String>) {
        f.writeText(set.sorted().joinToString("\n"))
    }
}
