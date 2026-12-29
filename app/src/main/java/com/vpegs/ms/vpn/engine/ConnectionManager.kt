package com.vpegs.ms.vpn.engine

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.util.Log
import com.vpegs.ms.core.DebugLog
import com.vpegs.ms.vpn.VpEgsVpnService
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Single entry for VPN connect/disconnect. Prevents double-start of Xray.
 * Actual work remains in [VpEgsVpnService]; this coordinates generation & state.
 */
object ConnectionManager {
    private const val TAG = "ConnMgr"

    private val generation = AtomicInteger(0)
    private val state = AtomicReference(ConnectionState.DISCONNECTED)
    @Volatile var lastError: String? = null
        private set
    @Volatile var currentServerLabel: String = ""
        private set

    fun state(): ConnectionState = state.get()

    fun generation(): Int = generation.get()

    fun setState(s: ConnectionState, err: String? = null) {
        state.set(s)
        if (err != null) lastError = err
        if (s == ConnectionState.DISCONNECTED || s == ConnectionState.CONNECTED) {
            if (s == ConnectionState.CONNECTED) lastError = null
        }
        DebugLog.i("conn state=$s err=${err?.take(80)}")
        Log.i(TAG, "state=$s")
    }

    /**
     * Request connect. Returns false if a connect is already in progress.
     */
    fun requestConnect(ctx: Context, serverName: String, configJson: String): Boolean {
        val cur = state.get()
        if (cur == ConnectionState.STARTING_CORE || cur == ConnectionState.WAITING_CORE_READY ||
            cur == ConnectionState.STARTING_TUNNEL || cur == ConnectionState.PREPARING
        ) {
            DebugLog.w("conn: ignore connect — busy $cur")
            return false
        }
        if (configJson.isBlank()) {
            setState(ConnectionState.ERROR, "Пустой конфиг")
            return false
        }
        // Basic JSON sanity
        val t = configJson.trim()
        if (!t.startsWith("{") || !t.contains("outbound")) {
            // some configs are full xray JSON without the word in first line — still require braces
            if (!t.startsWith("{")) {
                setState(ConnectionState.ERROR, "Конфиг не JSON")
                return false
            }
        }
        currentServerLabel = serverName
        val gen = generation.incrementAndGet()
        setState(ConnectionState.PREPARING)
        val i = Intent(ctx, VpEgsVpnService::class.java).apply {
            action = VpEgsVpnService.ACTION_CONNECT
            putExtra(VpEgsVpnService.EXTRA_SERVER_NAME, serverName)
            putExtra(VpEgsVpnService.EXTRA_CONFIG_JSON, configJson)
            putExtra(VpEgsVpnService.EXTRA_GENERATION, gen)
        }
        try {
            ctx.applicationContext.startForegroundService(i)
            return true
        } catch (e: Exception) {
            setState(ConnectionState.ERROR, "startService: ${e.message}")
            return false
        }
    }

    fun requestDisconnect(ctx: Context) {
        generation.incrementAndGet() // invalidate in-flight connect
        setState(ConnectionState.STOPPING)
        try {
            ctx.applicationContext.startService(
                Intent(ctx, VpEgsVpnService::class.java).apply {
                    action = VpEgsVpnService.ACTION_DISCONNECT
                }
            )
        } catch (e: Exception) {
            setState(ConnectionState.DISCONNECTED, e.message)
        }
    }

    fun onServiceConnected() {
        setState(ConnectionState.CONNECTED)
    }

    fun onServiceDisconnected() {
        setState(ConnectionState.DISCONNECTED)
    }

    fun onServiceError(msg: String) {
        setState(ConnectionState.ERROR, msg)
    }

    fun onStage(s: ConnectionState) {
        state.set(s)
        DebugLog.i("conn stage=$s")
    }

    fun needsVpnPermission(ctx: Context): Boolean =
        VpnService.prepare(ctx) != null
}
