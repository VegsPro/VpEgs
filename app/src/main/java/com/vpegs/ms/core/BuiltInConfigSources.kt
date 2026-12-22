package com.vpegs.ms.core

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Built-in VpEgs Config ⭐ — VixHub host API.
 *
 * Canonical source (VixHub):
 *   https://vix.mstrblock.workers.dev/download/VPN/config.json?key=vpn
 *
 * Response shape (verified):
 *   { "updated_at": "...", "count": N, "configs": [ "vmess://...", "ss://...", ... ] }
 */
object BuiltInConfigSources {
    const val SUB_ID = "vpegs-builtin"
    const val SUB_NAME = "VpEgs Config ⭐"

    /** Primary VixHub download URL — only source for built-in servers. */
    const val PRIMARY_URL =
        "https://vix.mstrblock.workers.dev/download/VPN/config.json?key=vpn"

    const val FOLDER = "VPN"
    const val FILENAME = "config.json"
    const val FOLDER_KEY = "vpn"
    const val HOST_BASE = "https://vix.mstrblock.workers.dev"

    /** Soft cap matching current VixHub payload size. */
    const val MAX_SERVERS = 200

    /** Stable URL stored on the subscription row. */
    const val SUB_URL: String = PRIMARY_URL

    /**
     * Resolve download URL. Always prefers [PRIMARY_URL].
     * Optional alternate hosts may be tried by callers on hard failure.
     */
    fun resolveDownloadUrl(client: OkHttpClient = defaultClient()): String = PRIMARY_URL

    /** Ordered candidate URLs for resilient fetch (first = canonical). */
    fun candidateUrls(): List<String> = listOf(PRIMARY_URL)

    fun defaultClient(): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

    /** Lightweight HEAD/GET probe used in debug; does not log body. */
    fun probe(client: OkHttpClient = defaultClient()): ProbeResult {
        return try {
            val req = Request.Builder()
                .url(PRIMARY_URL)
                .header("Accept", "application/json")
                .header("User-Agent", "VpEgs/2.4")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                ProbeResult(resp.code, body.length, body.startsWith("{"))
            }
        } catch (e: Exception) {
            ProbeResult(-1, 0, false, e.message)
        }
    }

    data class ProbeResult(
        val httpCode: Int,
        val bytes: Int,
        val looksJson: Boolean,
        val error: String? = null
    )
}
