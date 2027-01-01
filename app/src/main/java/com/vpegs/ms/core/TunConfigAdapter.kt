package com.vpegs.ms.core


import org.json.JSONArray
import org.json.JSONObject
import java.net.IDN

/**
 * SOCKS-only config for Xray. TUN is handled by hev-socks5-tunnel.
 * Domain bypass relies on TLS/HTTP/QUIC sniffing (SNI/Host) → direct.
 * We intentionally do NOT resolve bypass domains to IPs (CDN shared IPs would leak).
 */
object TunConfigAdapter {
    @Volatile private var adaptCacheKey: String = ""
    @Volatile private var adaptCacheVal: String = ""

    /** Ad domains injected into routing — keep modest for mobile JSON size. */
    private const val MAX_AD_DOMAINS = 800

    /**
     * Soft cap for bypass domains in one config.
     * Xray handles thousands of domain rules; we chunk them into rule batches.
     * Above this, extras are kept in prefs/UI but skipped with a log (never silent in UI).
     */
    const val MAX_BYPASS_DOMAINS = 2000
    private const val BYPASS_CHUNK = 250

    data class AdaptResult(val json: String, val bypassApplied: Int, val bypassSkipped: Int)

    fun adapt(
        rawJson: String,
        bypassDomains: List<String> = emptyList(),
        blockAds: Boolean = false,
        adDomains: List<String> = emptyList(),
        adWhitelist: List<String> = emptyList(),
        localProxyLan: Boolean = false
    ): String {
        val key = buildString {
            append(rawJson.hashCode()).append('|')
            append(bypassDomains.hashCode()).append('|')
            append(blockAds).append('|')
            append(adDomains.size).append('|')
            append(adWhitelist.hashCode()).append('|')
            append(localProxyLan)
        }
        if (key == adaptCacheKey && adaptCacheVal.isNotBlank()) return adaptCacheVal
        val t0 = System.nanoTime()
        val out = adaptDetailed(
            rawJson, bypassDomains, blockAds, adDomains, adWhitelist, localProxyLan
        ).json
        adaptCacheKey = key
        adaptCacheVal = out
        DebugLog.i("adapt cache miss ${((System.nanoTime()-t0)/1_000_000)}ms cfg=${out.length}")
        return out
    }

    fun adaptDetailed(
        rawJson: String,
        bypassDomains: List<String> = emptyList(),
        blockAds: Boolean = false,
        adDomains: List<String> = emptyList(),
        adWhitelist: List<String> = emptyList(),
        localProxyLan: Boolean = false
    ): AdaptResult {
        val root = try {
            JSONObject(rawJson)
        } catch (_: Exception) {
            return AdaptResult(rawJson, 0, 0)
        }

        val srcOutbounds = root.optJSONArray("outbounds") ?: JSONArray()
        if (srcOutbounds.length() == 0) return AdaptResult(rawJson, 0, 0)

        val supported = setOf("vless", "vmess", "trojan", "shadowsocks")
        val cleaned = JSONArray()
        var proxyOutbound: JSONObject? = null
        for (i in 0 until srcOutbounds.length()) {
            val o = srcOutbounds.optJSONObject(i) ?: continue
            val proto = o.optString("protocol").lowercase()
            if (proto !in supported) continue
            val tag = o.optString("tag")
            val copy = XrayConfigBuilder.sanitizeOutbound(JSONObject(o.toString()))
            copy.put("tag", "proxy")
            if (proxyOutbound == null || tag == "proxy") {
                proxyOutbound = copy
            }
        }
        if (proxyOutbound == null) {
            val o = srcOutbounds.optJSONObject(0) ?: return AdaptResult(rawJson, 0, 0)
            proxyOutbound = XrayConfigBuilder.sanitizeOutbound(JSONObject(o.toString()))
            proxyOutbound!!.put("tag", "proxy")
        }
        cleaned.put(proxyOutbound)
        cleaned.put(
            JSONObject().put("tag", "direct").put("protocol", "freedom")
                .put("settings", JSONObject().put("domainStrategy", "UseIP"))
        )
        cleaned.put(
            JSONObject().put("tag", "block").put("protocol", "blackhole")
                .put("settings", JSONObject())
        )

        // Normalize + dedupe, preserve order
        val allBypass = LinkedHashSet<String>()
        for (raw in bypassDomains) {
            val n = normalizeDomain(raw)
            if (n.isNotBlank()) allBypass.add(n)
        }
        val skipped = (allBypass.size - MAX_BYPASS_DOMAINS).coerceAtLeast(0)
        val domains = allBypass.toList().take(MAX_BYPASS_DOMAINS)

        val whitelist = LinkedHashSet<String>()
        for (raw in adWhitelist) {
            val n = normalizeDomain(raw)
            if (n.isNotBlank()) whitelist.add(n)
        }

        val adsBase = LinkedHashSet<String>()
        if (blockAds) {
            AdBlockEngine.BUILTIN.forEach { adsBase.add(it) }
            adDomains.forEach { adsBase.add(it) }
        }
        val ads = adsBase.map { normalizeDomain(it) }
            .filter { it.isNotBlank() && it !in whitelist }
            .distinct()
            .take(MAX_AD_DOMAINS)

        val out = JSONObject()
        out.put("log", JSONObject().put("loglevel", "warning"))

        // DNS: for large bypass lists avoid bloating dns.servers — sniffing covers SNI
        val dnsServers = JSONArray()
        if (domains.isNotEmpty() && domains.size <= 80) {
            dnsServers.put(
                JSONObject()
                    .put("address", "localhost")
                    .put("domains", JSONArray().apply {
                        domains.forEach {
                            val base = it.removePrefix("*.")
                            put("domain:$base")
                            put("full:$base")
                        }
                    })
            )
        }
        dnsServers.put("1.1.1.1").put("8.8.8.8")
        // Map blocked ad domains to localhost so DNS resolves to sinkhole even before routing
        val hosts = JSONObject()
        if (blockAds) {
            for (d in ads.take(200)) {
                // Xray dns.hosts: domain → IP
                hosts.put(d, "127.0.0.1")
            }
        }
        val dnsObj = JSONObject()
            .put("servers", dnsServers)
            .put("queryStrategy", "UseIPv4")
        if (hosts.length() > 0) dnsObj.put("hosts", hosts)
        out.put("dns", dnsObj)

        out.put(
            "inbounds",
            JSONArray().put(
                JSONObject()
                    .put("tag", "socks-in")
                    .put("port", 10808)
                    .put("listen", if (localProxyLan) "0.0.0.0" else "127.0.0.1")
                    .put("protocol", "socks")
                    .put(
                        "settings",
                        JSONObject().put("udp", true).put("auth", "noauth")
                    )
                    .put(
                        "sniffing",
                        JSONObject()
                            .put("enabled", true)
                            .put("destOverride", JSONArray().put("http").put("tls").put("quic"))
                            .put("routeOnly", false)
                    )
            )
        )
        out.put("outbounds", cleaned)

        val rules = JSONArray()
        // 1) Private / LAN → direct
        rules.put(
            JSONObject()
                .put("type", "field")
                .put("outboundTag", "direct")
                .put(
                    "ip",
                    JSONArray()
                        .put("10.0.0.0/8")
                        .put("172.16.0.0/12")
                        .put("192.168.0.0/16")
                        .put("127.0.0.0/8")
                        .put("169.254.0.0/16")
                )
        )

        // 2) User domain bypass → direct (chunked)
        if (domains.isNotEmpty()) {
            for (chunk in domains.chunked(BYPASS_CHUNK)) {
                val domainArr = JSONArray()
                for (d in chunk) {
                    for (entry in toXrayDomainMatchers(d)) {
                        domainArr.put(entry)
                    }
                }
                rules.put(
                    JSONObject()
                        .put("type", "field")
                        .put("domain", domainArr)
                        .put("outboundTag", "direct")
                )
            }
        }

        // 3) Ad whitelist → proxy (before ad block)
        if (blockAds && whitelist.isNotEmpty()) {
            val arr = JSONArray()
            whitelist.forEach {
                arr.put("domain:$it")
                arr.put("full:$it")
            }
            rules.put(
                JSONObject()
                    .put("type", "field")
                    .put("domain", arr)
                    .put("outboundTag", "proxy")
            )
        }

        // 4) Ad block → blackhole
        if (blockAds && ads.isNotEmpty()) {
            for (chunk in ads.chunked(200)) {
                val arr = JSONArray()
                chunk.forEach { arr.put("domain:$it") }
                rules.put(
                    JSONObject()
                        .put("type", "field")
                        .put("domain", arr)
                        .put("outboundTag", "block")
                )
            }
        }

        // 5) Default → proxy
        rules.put(
            JSONObject()
                .put("type", "field")
                .put("network", "tcp,udp")
                .put("outboundTag", "proxy")
        )

        out.put(
            "routing",
            JSONObject()
                .put("domainStrategy", "IPIfNonMatch")
                .put("rules", rules)
        )

        if (skipped > 0) {
            DebugLog.w("bypass: applied=${domains.size} skipped=$skipped (max=$MAX_BYPASS_DOMAINS)")
        } else if (domains.isNotEmpty()) {
            DebugLog.i("bypass: applied=${domains.size}")
        }

        return AdaptResult(out.toString(), domains.size, skipped)
    }

    /**
     * Convert a stored domain entry into Xray domain matchers.
     * - example.com → domain:example.com (includes subdomains)
     * - *.example.com → domain:example.com
     * - full: kept exact via full:
     */
    fun toXrayDomainMatchers(entry: String): List<String> {
        val e = entry.trim().lowercase()
        if (e.isEmpty()) return emptyList()
        if (e.startsWith("*.")) {
            val base = e.removePrefix("*.")
            return if (base.isNotBlank()) listOf("domain:$base") else emptyList()
        }
        // domain: matches domain + subdomains in Xray
        return listOf("domain:$e", "full:$e")
    }

    /**
     * Normalize user input to a storage form.
     * Accepts: example.com, www., https://…/path, :port, *.example.com, IDN.
     * Rejects: empty, spaces mid-label, pure IPs (optional), garbage.
     */
    fun normalizeDomain(input: String): String {
        var s = input.trim()
        if (s.isEmpty()) return ""
        // URL → host
        s = s.removePrefix("https://").removePrefix("http://").removePrefix("HTTPS://").removePrefix("HTTP://")
        s = s.substringBefore('/').substringBefore('?').substringBefore('#')
        if ('@' in s) s = s.substringAfter('@')
        // strip port (but keep IPv6 intact — we don't support raw IPv6 bypass here)
        if (s.count { it == ':' } == 1) s = s.substringBefore(':')
        s = s.trim().trim('.')
        if (s.isEmpty()) return ""

        val wildcard = s.startsWith("*.")
        val core = if (wildcard) s.removePrefix("*.") else s
        if (core.isEmpty()) return ""

        // IDN → punycode
        val ascii = try {
            IDN.toASCII(core).lowercase()
        } catch (_: Exception) {
            core.lowercase()
        }

        if (!isValidDomainLabel(ascii)) return ""

        // Keep www as typed if user wants exact host — but storage without forced strip
        // For consistency strip trailing trailing dots already done
        return if (wildcard) "*.$ascii" else ascii
    }

    private fun isValidDomainLabel(d: String): Boolean {
        if (d.length < 3 || d.length > 253) return false
        if ('.' !in d) return false
        if (d.startsWith(".") || d.endsWith(".") || d.contains("..")) return false
        if (d.any { it.isWhitespace() }) return false
        // labels
        val labels = d.split('.')
        if (labels.size < 2) return false
        for (lab in labels) {
            if (lab.isEmpty() || lab.length > 63) return false
            if (!lab.first().isLetterOrDigit() || !lab.last().isLetterOrDigit()) {
                // allow punycode xn--
                if (!lab.startsWith("xn--")) return false
            }
            if (lab.any { !it.isLetterOrDigit() && it != '-' }) return false
        }
        // reject pure numeric TLD-less
        if (d.all { it.isDigit() || it == '.' }) return false
        return true
    }
}
