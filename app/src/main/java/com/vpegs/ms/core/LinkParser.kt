package com.vpegs.ms.core

import android.util.Base64
import com.vpegs.ms.data.Protocol
import com.vpegs.ms.data.ServerNode
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.util.UUID

/**
 * Parses:
 * - share links: vless:// vmess:// trojan:// ss://
 * - base64 lists of links
 * - JSON array of full Xray configs (remarks + outbounds) — Alius and similar
 */
object LinkParser {

    /** JSONObject.optInt fails on string values like "443" in some payloads — handle both. */
    private fun JSONObject.optIntFlex(key: String, fallback: Int): Int {
        if (!has(key) || isNull(key)) return fallback
        return when (val v = opt(key)) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull() ?: fallback
            else -> fallback
        }
    }


    /** Stable id so refresh keeps the same server / config mapping. */
    fun stableId(protocol: String, address: String, port: Int, extra: String = ""): String {
        val raw = "${protocol.lowercase()}|${address.lowercase()}|$port|$extra"
        return UUID.nameUUIDFromBytes(raw.toByteArray(Charsets.UTF_8)).toString()
    }


    data class Parsed(
        val node: ServerNode,
        val configJson: String
    )

    fun parse(link: String, subscriptionId: String = ""): Parsed? {
        val trimmed = link.trim()
        return when {
            trimmed.startsWith("vless://", true) -> parseVless(trimmed, subscriptionId)
            trimmed.startsWith("vmess://", true) -> parseVmess(trimmed, subscriptionId)
            trimmed.startsWith("trojan://", true) -> parseTrojan(trimmed, subscriptionId)
            trimmed.startsWith("ss://", true) -> parseSs(trimmed, subscriptionId)
            else -> null
        }
    }

    /** Parse subscription body: JSON array / base64 links / plain links */

    /**
     * Minimal Clash/Mihomo proxy list → share-link style nodes when possible.
     * Supports ss / trojan / vmess / vless fields commonly found in YAML.
     */
    private fun parseClashYamlProxies(yaml: String, subId: String, subName: String): List<Parsed> {
        val out = ArrayList<Parsed>()
        // Split on "- name:" blocks under proxies
        val blocks = Regex("(?m)^\\s*-\\s+name:\\s*[\"']?([^\"\\n]+)[\"']?").findAll(yaml).toList()
        if (blocks.isEmpty()) return emptyList()
        val indices = blocks.map { it.range.first }
        for (bi in blocks.indices) {
            val name = blocks[bi].groupValues[1].trim()
            val start = indices[bi]
            val end = if (bi + 1 < indices.size) indices[bi + 1] else yaml.length
            val block = yaml.substring(start, end)
            fun field(key: String): String {
                val m = Regex("(?m)^\\s*$key:\\s*[\"']?([^\"\\n#]+)").find(block)
                return m?.groupValues?.get(1)?.trim()?.trim('"', '\'') ?: ""
            }
            val type = field("type").lowercase()
            val server = field("server")
            val port = field("port").toIntOrNull() ?: 443
            if (server.isBlank()) continue
            try {
                when (type) {
                    "ss", "shadowsocks" -> {
                        val cipher = field("cipher").ifBlank { field("method") }.ifBlank { "aes-128-gcm" }
                        val password = field("password")
                        val link = "ss://" + Base64.encodeToString(
                            "$cipher:$password@$server:$port".toByteArray(), Base64.NO_WRAP
                        ) + "#" + java.net.URLEncoder.encode(name, "UTF-8")
                        parse(link, subId)?.let { out.add(it.copy(node = it.node.copy(name = name.ifBlank { subName }, subscriptionId = subId))) }
                    }
                    "trojan" -> {
                        val password = field("password")
                        val sni = field("sni").ifBlank { field("servername") }
                        val link = "trojan://$password@$server:$port" +
                            (if (sni.isNotBlank()) "?sni=$sni" else "") +
                            "#" + java.net.URLEncoder.encode(name, "UTF-8")
                        parse(link, subId)?.let { out.add(it.copy(node = it.node.copy(name = name.ifBlank { subName }, subscriptionId = subId))) }
                    }
                    "vmess" -> {
                        // Minimal vmess JSON
                        val uuid = field("uuid").ifBlank { field("password") }
                        val tls = field("tls")
                        val obj = JSONObject()
                            .put("v", "2").put("ps", name).put("add", server).put("port", port.toString())
                            .put("id", uuid).put("aid", field("alterId").ifBlank { "0" })
                            .put("net", field("network").ifBlank { "tcp" })
                            .put("type", "none").put("tls", if (tls == "true" || tls == "tls") "tls" else "")
                        val link = "vmess://" + Base64.encodeToString(obj.toString().toByteArray(), Base64.NO_WRAP)
                        parse(link, subId)?.let { out.add(it.copy(node = it.node.copy(name = name.ifBlank { subName }, subscriptionId = subId))) }
                    }
                    "vless" -> {
                        val uuid = field("uuid").ifBlank { field("password") }
                        val flow = field("flow")
                        val security = field("tls").let { if (it == "true" || it == "tls") "tls" else if (field("reality-opts").isNotBlank() || field("public-key").isNotBlank()) "reality" else it.ifBlank { "none" } }
                        val sni = field("servername").ifBlank { field("sni") }
                        val pbk = field("public-key").ifBlank {
                            Regex("public-key:\\s*([^\\s]+)").find(block)?.groupValues?.get(1) ?: ""
                        }
                        val sid = field("short-id")
                        val fp = field("client-fingerprint").ifBlank { field("fingerprint") }
                        val q = buildString {
                            append("encryption=none")
                            if (security.isNotBlank()) append("&security=$security")
                            if (sni.isNotBlank()) append("&sni=$sni")
                            if (pbk.isNotBlank()) append("&pbk=$pbk")
                            if (sid.isNotBlank()) append("&sid=$sid")
                            if (fp.isNotBlank()) append("&fp=$fp")
                            if (flow.isNotBlank()) append("&flow=$flow")
                            append("&type=").append(field("network").ifBlank { "tcp" })
                        }
                        val link = "vless://$uuid@$server:$port?$q#" + java.net.URLEncoder.encode(name, "UTF-8")
                        parse(link, subId)?.let { out.add(it.copy(node = it.node.copy(name = name.ifBlank { subName }, subscriptionId = subId))) }
                    }
                    else -> { /* hysteria etc. skip if no share parser */ }
                }
            } catch (_: Exception) {}
        }
        return out
    }

    fun parseSubscriptionBody(body: String, subscriptionId: String, subName: String): List<Parsed> {
        val raw = body.trim()
        if (raw.isEmpty()) return emptyList()

        // 0) Clash / Mihomo YAML proxies (name + type + server)
        if (raw.contains("proxies:") && (raw.contains("type:") || raw.contains("server:"))) {
            val clash = parseClashYamlProxies(raw, subscriptionId, subName)
            if (clash.isNotEmpty()) return clash
        }


        // 1) Full Xray configs as JSON array
        if (raw.startsWith("[")) {
            val fromJson = parseXrayConfigArray(raw, subscriptionId)
            if (fromJson.isNotEmpty()) return fromJson
        }

        // 2) JSON object: single outbound config OR wrapper with configs/servers array
        if (raw.startsWith("{")) {
            try {
                val obj = JSONObject(raw)
                val arr = obj.optJSONArray("configs")
                    ?: obj.optJSONArray("servers")
                    ?: obj.optJSONArray("list")
                    ?: obj.optJSONArray("outbounds")
                if (arr != null && arr.length() > 0) {
                    // Array of full Xray configs?
                    val asConfigs = parseXrayConfigArray(arr.toString(), subscriptionId)
                    if (asConfigs.isNotEmpty()) return asConfigs
                    // Array of share-link strings
                    val fromLinks = ArrayList<Parsed>()
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i).trim()
                        if (s.startsWith("{")) {
                            parseXrayConfigObject(s, subscriptionId)?.let { fromLinks.add(it) }
                        } else if (s.isNotEmpty()) {
                            parse(s, subscriptionId)?.let { p ->
                                fromLinks.add(p.copy(node = p.node.copy(
                                    name = p.node.name.ifBlank { subName },
                                    subscriptionId = subscriptionId
                                )))
                            }
                        }
                    }
                    if (fromLinks.isNotEmpty()) return fromLinks
                }
            } catch (_: Exception) {}
            parseXrayConfigObject(raw, subscriptionId)?.let { return listOf(it) }
        }

        // 3) Base64 of links or JSON
        val decoded = tryDecodeBase64(raw)
        if (decoded != null) {
            if (decoded.trim().startsWith("[")) {
                val fromJson = parseXrayConfigArray(decoded, subscriptionId)
                if (fromJson.isNotEmpty()) return fromJson
            }
            return decoded.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapNotNull { line ->
                    parse(line, subscriptionId)?.let { p ->
                        p.copy(node = p.node.copy(
                            name = p.node.name.ifBlank { subName },
                            subscriptionId = subscriptionId
                        ))
                    }
                }
                .toList()
        }

        // 4) Plain multi-line links
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                parse(line, subscriptionId)?.let { p ->
                    p.copy(node = p.node.copy(
                        name = p.node.name.ifBlank { subName },
                        subscriptionId = subscriptionId
                    ))
                }
            }
            .toList()
    }

    private fun parseXrayConfigArray(json: String, subId: String): List<Parsed> {
        // Alius / panel format: JSON array of full Xray configs with "remarks" + "outbounds".
        // Avoid obj.toString() round-trip on every element (OOM / silent fail on large subs).
        return try {
            val arr = JSONArray(json)
            val out = ArrayList<Parsed>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseXrayConfigObject(obj, subId)?.let { out.add(it) }
            }
            out
        } catch (_: OutOfMemoryError) {
            // Fallback: lighter scan via regex-ish split is not reliable; try sequential
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseXrayConfigObject(json: String, subId: String): Parsed? {
        return try {
            parseXrayConfigObject(JSONObject(json), subId)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseXrayConfigObject(obj: JSONObject, subId: String): Parsed? {
        return try {
            val remarks = obj.optString("remarks").ifBlank {
                obj.optString("ps").ifBlank {
                    obj.optString("remark").ifBlank { "Server" }
                }
            }
            val outbounds = obj.optJSONArray("outbounds")
            if (outbounds == null || outbounds.length() == 0) return null

            // Prefer first real proxy outbound address (skip freedom/blackhole/dns)
            val protocol = detectProtocol(outbounds)
            val address = extractAddress(outbounds)
            val port = extractPort(outbounds)
            // Keep full provider JSON — Xray StartLoop needs complete config (dns/routing/…)
            val configJson = obj.toString()
            val portN = if (port > 0) port else 443
            val node = ServerNode(
                id = stableId(protocol.name, address.ifBlank { "—" }, portN),  // no name — names change on provider side
                name = remarks,
                country = remarks,
                flag = extractFlag(remarks).ifBlank { guessFlag(remarks, address) },
                protocol = protocol,
                address = address.ifBlank { "—" },
                port = portN,
                rawConfig = configJson,
                subscriptionId = subId
            )
            Parsed(node, configJson)
        } catch (_: Exception) {
            null
        }
    }

    private fun detectProtocol(outbounds: JSONArray): Protocol {
        for (i in 0 until outbounds.length()) {
            val o = outbounds.optJSONObject(i) ?: continue
            val tag = o.optString("tag")
            val proto = o.optString("protocol").lowercase()
            if (tag == "direct" || tag == "block" || proto in listOf("freedom", "blackhole", "dns")) continue
            return when (proto) {
                "vless" -> {
                    val stream = o.optJSONObject("streamSettings")
                    val sec = stream?.optString("security") ?: ""
                    if (sec == "reality") Protocol.VLESS_REALITY else Protocol.VLESS
                }
                "vmess" -> Protocol.VMESS
                "trojan" -> Protocol.TROJAN
                "shadowsocks" -> Protocol.SHADOWSOCKS
                "hysteria", "hysteria2" -> Protocol.HYSTERIA2
                else -> Protocol.VLESS
            }
        }
        return Protocol.VLESS
    }

    private fun extractAddress(outbounds: JSONArray): String {
        for (i in 0 until outbounds.length()) {
            val o = outbounds.optJSONObject(i) ?: continue
            val proto = o.optString("protocol").lowercase()
            if (proto in listOf("freedom", "blackhole", "dns")) continue
            val settings = o.optJSONObject("settings") ?: continue
            settings.optJSONArray("vnext")?.optJSONObject(0)?.optString("address")
                ?.takeIf { it.isNotBlank() }?.let { return it }
            settings.optJSONArray("servers")?.optJSONObject(0)?.optString("address")
                ?.takeIf { it.isNotBlank() }?.let { return it }
            // Hysteria / HY2: settings.address
            settings.optString("address").takeIf { it.isNotBlank() }?.let { return it }
            settings.optString("server").takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }

    private fun extractPort(outbounds: JSONArray): Int {
        for (i in 0 until outbounds.length()) {
            val o = outbounds.optJSONObject(i) ?: continue
            val proto = o.optString("protocol").lowercase()
            if (proto in listOf("freedom", "blackhole", "dns")) continue
            val settings = o.optJSONObject("settings") ?: continue
            settings.optJSONArray("vnext")?.optJSONObject(0)?.optInt("port", 0)
                ?.takeIf { it > 0 }?.let { return it }
            settings.optJSONArray("servers")?.optJSONObject(0)?.optInt("port", 0)
                ?.takeIf { it > 0 }?.let { return it }
            settings.optInt("port", 0).takeIf { it > 0 }?.let { return it }
        }
        return 443
    }

    private fun extractFlag(remarks: String): String {
        val flags = Regex("""[\uD83C][\uDDE6-\uDDFF][\uD83C][\uDDE6-\uDDFF]""").find(remarks)
        if (flags != null) return flags.value
        return guessFlag(remarks, "")
    }

    // ——— share links ———

    private fun parseVless(link: String, subId: String): Parsed? {
        try {
            val noScheme = link.removePrefix("vless://").removePrefix("VLESS://")
            val hashIdx = noScheme.indexOf('#')
            val name = if (hashIdx >= 0) URLDecoder.decode(noScheme.substring(hashIdx + 1), "UTF-8") else "VLESS"
            val main = if (hashIdx >= 0) noScheme.substring(0, hashIdx) else noScheme
            val qIdx = main.indexOf('?')
            val userHost = if (qIdx >= 0) main.substring(0, qIdx) else main
            val query = if (qIdx >= 0) main.substring(qIdx + 1) else ""
            val at = userHost.lastIndexOf('@')
            if (at < 0) return null
            val uuid = userHost.substring(0, at)
            val hostPort = userHost.substring(at + 1)
            val colon = hostPort.lastIndexOf(':')
            val host = if (colon >= 0) hostPort.substring(0, colon) else hostPort
            val port = if (colon >= 0) hostPort.substring(colon + 1).toIntOrNull() ?: 443 else 443
            val params = parseQuery(query)
            val security = params["security"] ?: "none"
            val network = params["type"] ?: "tcp"
            val outbound = XrayConfigBuilder.vlessOutbound(
                address = host, port = port, uuid = uuid,
                flow = params["flow"] ?: "",
                encryption = "none", // free links often put garbage in encryption=
                network = network, security = security,
                sni = params["sni"] ?: params["host"] ?: "", fp = params["fp"] ?: "",
                pbk = params["pbk"] ?: "", sid = params["sid"] ?: "", spx = params["spx"] ?: "",
                path = params["path"] ?: "", host = params["host"] ?: "", alpn = params["alpn"] ?: ""
            )
            val proto = if (security == "reality") Protocol.VLESS_REALITY else Protocol.VLESS
            val node = ServerNode(
                id = stableId(proto.name, host, port, uuid),
                name = name.ifBlank { host },
                country = name, flag = extractFlag(name).ifBlank { guessFlag(name, host) },
                protocol = proto, address = host, port = port, rawConfig = link, subscriptionId = subId
            )
            return Parsed(node, XrayConfigBuilder.build(outbound))
        } catch (_: Exception) { return null }
    }

    private fun parseVmess(link: String, subId: String): Parsed? {
        try {
            val b64 = link.removePrefix("vmess://").removePrefix("VMESS://")
            val json = String(Base64.decode(b64, Base64.DEFAULT or Base64.URL_SAFE or Base64.NO_WRAP))
            val o = JSONObject(json)
            val host = o.optString("add").ifBlank { o.optString("address") }
            if (host.isBlank()) return null
            val port = o.optIntFlex("port", 443)
            if (port <= 0) return null
            val uuid = o.optString("id")
            if (uuid.isBlank()) return null
            val name = o.optString("ps").ifBlank { host }
            var tls = o.optString("tls")
            if (tls.equals("true", true) || tls == "1") tls = "tls"
            val sni = o.optString("sni").ifBlank { o.optString("host") }
            val outbound = XrayConfigBuilder.vmessOutbound(
                address = host, port = port, uuid = uuid,
                alterId = o.optIntFlex("aid", 0), security = o.optString("scy", "auto").ifBlank { "auto" },
                network = o.optString("net", "tcp").ifBlank { "tcp" }, path = o.optString("path"),
                host = o.optString("host").ifBlank { sni }, tls = tls
            )
            val node = ServerNode(
                id = stableId(Protocol.VMESS.name, host, port, uuid),
                name = name, country = name,
                flag = extractFlag(name).ifBlank { guessFlag(name, host) },
                protocol = Protocol.VMESS, address = host, port = port,
                rawConfig = link, subscriptionId = subId
            )
            return Parsed(node, XrayConfigBuilder.build(outbound))
        } catch (_: Exception) { return null }
    }

    private fun parseTrojan(link: String, subId: String): Parsed? {
        try {
            val noScheme = link.removePrefix("trojan://").removePrefix("TROJAN://")
            val hashIdx = noScheme.indexOf('#')
            val name = if (hashIdx >= 0) URLDecoder.decode(noScheme.substring(hashIdx + 1), "UTF-8") else "Trojan"
            val main = if (hashIdx >= 0) noScheme.substring(0, hashIdx) else noScheme
            val qIdx = main.indexOf('?')
            val userHost = if (qIdx >= 0) main.substring(0, qIdx) else main
            val query = if (qIdx >= 0) main.substring(qIdx + 1) else ""
            val at = userHost.lastIndexOf('@')
            if (at < 0) return null
            val password = userHost.substring(0, at)
            val hostPort = userHost.substring(at + 1)
            val colon = hostPort.lastIndexOf(':')
            val host = if (colon >= 0) hostPort.substring(0, colon) else hostPort
            val port = if (colon >= 0) hostPort.substring(colon + 1).toIntOrNull() ?: 443 else 443
            val params = parseQuery(query)
            val outbound = XrayConfigBuilder.trojanOutbound(host, port, password, params["sni"] ?: host, params["type"] ?: "tcp")
            val node = ServerNode(
                id = stableId(Protocol.TROJAN.name, host, port),
                name = name.ifBlank { host }, country = name,
                flag = extractFlag(name).ifBlank { guessFlag(name, host) },
                protocol = Protocol.TROJAN, address = host, port = port,
                rawConfig = link, subscriptionId = subId
            )
            return Parsed(node, XrayConfigBuilder.build(outbound))
        } catch (_: Exception) { return null }
    }

    private fun parseSs(link: String, subId: String): Parsed? {
        try {
            val noScheme = link.removePrefix("ss://").removePrefix("SS://")
            val hashIdx = noScheme.indexOf('#')
            val name = if (hashIdx >= 0) URLDecoder.decode(noScheme.substring(hashIdx + 1), "UTF-8") else "SS"
            val main = if (hashIdx >= 0) noScheme.substring(0, hashIdx) else noScheme
            val at = main.lastIndexOf('@')
            val method: String; val password: String; val host: String; val port: Int
            if (at >= 0) {
                val userRaw = main.substring(0, at)
                val userPart = try {
                    val decoded = String(Base64.decode(userRaw, Base64.DEFAULT or Base64.URL_SAFE or Base64.NO_WRAP))
                    // Valid method:password always contains ':' after decode
                    if (':' in decoded) decoded else userRaw
                } catch (_: Exception) {
                    // Plain method:password (URL-decoded)
                    try { URLDecoder.decode(userRaw, "UTF-8") } catch (_: Exception) { userRaw }
                }
                val hp = main.substring(at + 1)
                val colon = userPart.indexOf(':')
                method = if (colon >= 0) userPart.substring(0, colon) else "aes-256-gcm"
                password = if (colon >= 0) userPart.substring(colon + 1) else userPart
                val c2 = hp.lastIndexOf(':')
                host = if (c2 >= 0) hp.substring(0, c2) else hp
                port = if (c2 >= 0) hp.substring(c2 + 1).toIntOrNull() ?: 8388 else 8388
            } else {
                val decoded = String(Base64.decode(main, Base64.DEFAULT or Base64.URL_SAFE or Base64.NO_WRAP))
                val at2 = decoded.lastIndexOf('@')
                val user = decoded.substring(0, at2)
                val hp = decoded.substring(at2 + 1)
                val colon = user.indexOf(':')
                method = user.substring(0, colon)
                password = user.substring(colon + 1)
                val c2 = hp.lastIndexOf(':')
                host = hp.substring(0, c2)
                port = hp.substring(c2 + 1).toInt()
            }
            val outbound = XrayConfigBuilder.shadowsocksOutbound(host, port, method, password)
            val node = ServerNode(
                id = stableId(Protocol.SHADOWSOCKS.name, host, port),
                name = name.ifBlank { host }, country = name,
                flag = extractFlag(name).ifBlank { guessFlag(name, host) },
                protocol = Protocol.SHADOWSOCKS, address = host, port = port,
                rawConfig = link, subscriptionId = subId
            )
            return Parsed(node, XrayConfigBuilder.build(outbound))
        } catch (_: Exception) { return null }
    }

    private fun parseQuery(q: String): Map<String, String> {
        if (q.isBlank()) return emptyMap()
        return q.split("&").mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null
            else URLDecoder.decode(it.substring(0, i), "UTF-8") to URLDecoder.decode(it.substring(i + 1), "UTF-8")
        }.toMap()
    }

    private fun tryDecodeBase64(s: String): String? {
        return try {
            val cleaned = s.replace("\n", "").replace("\r", "").replace(" ", "")
            String(Base64.decode(cleaned, Base64.DEFAULT or Base64.URL_SAFE or Base64.NO_WRAP))
        } catch (_: Exception) { null }
    }

    private fun guessFlag(name: String, host: String): String {
        val n = (name + " " + host).lowercase()
        return when {
            "germany" in n || "frankfurt" in n || "герман" in n || "франкфурт" in n -> "🇩🇪"
            "nether" in n || "amsterdam" in n || "нидерл" in n || "амстердам" in n -> "🇳🇱"
            "finland" in n || "helsinki" in n || "финл" in n -> "🇫🇮"
            "france" in n || "paris" in n || "франц" in n -> "🇫🇷"
            "uk" in n || "london" in n || "britain" in n -> "🇬🇧"
            "usa" in n || "america" in n || "new york" in n -> "🇺🇸"
            "singapore" in n || "сингап" in n -> "🇸🇬"
            "japan" in n || "tokyo" in n || "япон" in n -> "🇯🇵"
            "poland" in n || "warsaw" in n || "польш" in n -> "🇵🇱"
            "turkey" in n || "istanbul" in n || "турц" in n -> "🇹🇷"
            "austria" in n || "vienna" in n || "вена" in n -> "🇦🇹"
            "sweden" in n || "stockholm" in n -> "🇸🇪"
            else -> "🌐"
        }
    }
}
