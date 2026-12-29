package com.vpegs.ms.vpn.warp

import android.content.Context
import android.util.Base64
import com.vpegs.ms.core.DebugLog
import com.vpegs.ms.core.XrayConfigBuilder
import com.vpegs.ms.data.Protocol
import com.vpegs.ms.data.SecureStore
import com.vpegs.ms.data.ServerNode
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.bouncycastle.math.ec.rfc7748.X25519
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Cloudflare WARP (WireGuard) integration for VpEgs.
 *
 * Architecture (same VpnService path as other servers):
 *   TUN → hev-socks5-tunnel → Xray SOCKS → wireguard outbound → Cloudflare
 *
 * MASQUE (HTTP/3 CONNECT-IP) requires a separate native core (usque/gomobile);
 * this build uses WireGuard transport via Xray, which is the stable path on
 * AndroidLibXrayLite without an extra binary.
 *
 * Builtin node id: [SERVER_ID], always injected first in server list.
 */
object WarpCore {
    const val SERVER_ID = "builtin_warp"
    const val SERVER_NAME = "⚙️ WARP 1.1.1.1"
    const val SUB_ID = "warp-builtin"

    private const val REG_URL = "https://api.cloudflareclient.com/v0a1922/reg"
    private const val STORE_KEY = "warp_reg_v1"
    private const val DEFAULT_ENDPOINT = "engage.cloudflareclient.com:2408"

    private val http = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun serverNode(selectedId: String? = null): ServerNode = ServerNode(
        id = SERVER_ID,
        name = SERVER_NAME,
        country = "CF",
        flag = "⚙️",
        protocol = Protocol.WARP,
        address = "engage.cloudflareclient.com",
        port = 2408,
        subscriptionId = SUB_ID,
        isSelected = selectedId == SERVER_ID
    )

    /** Ensure registration exists and return full Xray JSON for connect. */
    @Synchronized
    fun ensureConfig(ctx: Context): String {
        val existing = SecureStore.getConfig(ctx, SERVER_ID)
        if (!existing.isNullOrBlank() && existing.contains("wireguard")) {
            return existing
        }
        val reg = loadRegistration(ctx) ?: register(ctx)
        val xray = buildXrayConfig(reg)
        SecureStore.putConfig(ctx, SERVER_ID, xray)
        // also store raw reg encrypted under STORE_KEY via SecureStore map
        SecureStore.putConfig(ctx, STORE_KEY, reg.toJson().toString())
        DebugLog.i("warp: config ready device=${reg.deviceId.take(8)}")
        return xray
    }

    fun hasRegistration(ctx: Context): Boolean =
        loadRegistration(ctx) != null || !SecureStore.getConfig(ctx, SERVER_ID).isNullOrBlank()

    fun clear(ctx: Context) {
        SecureStore.putConfig(ctx, SERVER_ID, "")
        SecureStore.putConfig(ctx, STORE_KEY, "")
    }

    data class Registration(
        val privateKey: String,
        val publicKey: String,
        val deviceId: String,
        val clientId: String,
        val endpoint: String,
        val peerPublicKey: String,
        val ipv4: String,
        val ipv6: String,
        val mtu: Int = 1280
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("privateKey", privateKey)
            .put("publicKey", publicKey)
            .put("deviceId", deviceId)
            .put("clientId", clientId)
            .put("endpoint", endpoint)
            .put("peerPublicKey", peerPublicKey)
            .put("ipv4", ipv4)
            .put("ipv6", ipv6)
            .put("mtu", mtu)
    }

    private fun loadRegistration(ctx: Context): Registration? {
        val raw = SecureStore.getConfig(ctx, STORE_KEY) ?: return null
        return try {
            val j = JSONObject(raw)
            Registration(
                privateKey = j.getString("privateKey"),
                publicKey = j.getString("publicKey"),
                deviceId = j.getString("deviceId"),
                clientId = j.optString("clientId", ""),
                endpoint = j.optString("endpoint", DEFAULT_ENDPOINT),
                peerPublicKey = j.getString("peerPublicKey"),
                ipv4 = j.optString("ipv4", "172.16.0.2/32"),
                ipv6 = j.optString("ipv6", ""),
                mtu = j.optInt("mtu", 1280)
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun register(ctx: Context): Registration {
        val (priv, pub) = generateKeyPair()
        val privB64 = Base64.encodeToString(priv, Base64.NO_WRAP)
        val pubB64 = Base64.encodeToString(pub, Base64.NO_WRAP)

        val tos = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())

        val body = JSONObject()
            .put("key", pubB64)
            .put("install_id", "")
            .put("fcm_token", "")
            .put("tos", tos)
            .put("model", "Android")
            .put("serial_number", "")
            .put("locale", "en_US")
            .toString()

        val req = Request.Builder()
            .url(REG_URL)
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("User-Agent", "okhttp/3.12.1")
            .header("CF-Client-Version", "a-6.30-3596")
            .build()

        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("WARP reg HTTP ${resp.code}: ${text.take(120)}")
            }
            val j = JSONObject(text)
            val id = j.getString("id")
            val account = j.optJSONObject("account")
            val config = j.getJSONObject("config")
            val peers = config.getJSONArray("peers")
            val peer = peers.getJSONObject(0)
            val endpointObj = peer.optJSONObject("endpoint")
            val host = endpointObj?.optString("host")?.ifBlank { null }
            val v4 = endpointObj?.optString("v4")?.ifBlank { null }
            val port = endpointObj?.optString("port")?.ifBlank { null } ?: "2408"
            val endpoint = when {
                !host.isNullOrBlank() -> "$host:$port"
                !v4.isNullOrBlank() -> "$v4:$port"
                else -> DEFAULT_ENDPOINT
            }
            val peerPub = peer.getString("public_key")
            val iface = config.getJSONObject("interface")
            val addresses = iface.getJSONObject("addresses")
            val ipv4 = addresses.optString("v4").let { if (it.contains("/")) it else "$it/32" }
            val ipv6 = addresses.optString("v6").let {
                when {
                    it.isBlank() -> ""
                    it.contains("/") -> it
                    else -> "$it/128"
                }
            }
            val clientId = config.optString("client_id", account?.optString("id", "") ?: "")

            val reg = Registration(
                privateKey = privB64,
                publicKey = pubB64,
                deviceId = id,
                clientId = clientId,
                endpoint = endpoint,
                peerPublicKey = peerPub,
                ipv4 = ipv4,
                ipv6 = ipv6
            )
            SecureStore.putConfig(ctx, STORE_KEY, reg.toJson().toString())
            DebugLog.i("warp: registered device=${id.take(8)} ep=$endpoint")
            return reg
        }
    }

    private fun generateKeyPair(): Pair<ByteArray, ByteArray> {
        val priv = ByteArray(X25519.SCALAR_SIZE)
        val pub = ByteArray(X25519.POINT_SIZE)
        val rnd = SecureRandom()
        rnd.nextBytes(priv)
        // WireGuard clamp
        priv[0] = (priv[0].toInt() and 248).toByte()
        priv[31] = (priv[31].toInt() and 127).toByte()
        priv[31] = (priv[31].toInt() or 64).toByte()
        X25519.scalarMultBase(pub, 0, priv, 0)
        return priv to pub
    }

    fun buildXrayConfig(reg: Registration): String {
        val addresses = JSONArray().put(reg.ipv4)
        if (reg.ipv6.isNotBlank()) addresses.put(reg.ipv6)

        val peer = JSONObject()
            .put("publicKey", reg.peerPublicKey)
            .put("endpoint", reg.endpoint)
            .put("allowedIPs", JSONArray().put("0.0.0.0/0").put("::/0"))
            .put("keepAlive", 25)

        // clientId as reserved if present (Cloudflare)
        if (reg.clientId.isNotBlank()) {
            try {
                val reserved = Base64.decode(reg.clientId, Base64.NO_WRAP)
                if (reserved.isNotEmpty()) {
                    val arr = JSONArray()
                    reserved.forEach { arr.put(it.toInt() and 0xff) }
                    peer.put("clientId", arr) // some cores use this field name
                }
            } catch (_: Exception) {}
        }

        val settings = JSONObject()
            .put("secretKey", reg.privateKey)
            .put("address", addresses)
            .put("peers", JSONArray().put(peer))
            .put("mtu", reg.mtu)
            .put("domainStrategy", "ForceIP")

        val outbound = JSONObject()
            .put("tag", "proxy")
            .put("protocol", "wireguard")
            .put("settings", settings)

        return XrayConfigBuilder.build(outbound, listOf("1.1.1.1", "1.0.0.1", "8.8.8.8"))
    }
}
