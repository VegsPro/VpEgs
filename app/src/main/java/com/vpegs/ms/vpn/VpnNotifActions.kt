package com.vpegs.ms.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.util.Log
import com.vpegs.ms.MainActivity
import com.vpegs.ms.core.DebugLog
import com.vpegs.ms.data.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles notification action buttons: Stop / Start / Best.
 */
class VpnNotifActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        DebugLog.i("notif action: $action")
        when (action) {
            ACTION_STOP -> {
                context.startService(Intent(context, VpEgsVpnService::class.java).apply {
                    this.action = VpEgsVpnService.ACTION_DISCONNECT
                })
            }
            ACTION_START -> {
                val prepare = VpnService.prepare(context)
                if (prepare != null) {
                    // Need user consent — open app
                    context.startActivity(
                        Intent(context, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra("auto_connect", true)
                    )
                    return
                }
                val cfg = VpEgsVpnService.currentConfigJson
                val name = VpEgsVpnService.currentServerName ?: "VpEgs"
                if (cfg.isNullOrBlank()) {
                    // Try last selected from prefs
                    val sel = Prefs.loadSelectedId(context)
                    val servers = Prefs.loadServers(context)
                    val s = servers.find { it.id == sel } ?: servers.firstOrNull()
                    val conf = Prefs.loadConfigs(context)[s?.id]
                    if (s == null || conf.isNullOrBlank()) {
                        context.startActivity(
                            Intent(context, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                        return
                    }
                    context.startForegroundService(Intent(context, VpEgsVpnService::class.java).apply {
                        this.action = VpEgsVpnService.ACTION_CONNECT
                        putExtra(VpEgsVpnService.EXTRA_SERVER_NAME, "${s.flag} ${s.name}")
                        putExtra(VpEgsVpnService.EXTRA_CONFIG_JSON, conf)
                    })
                } else {
                    context.startForegroundService(Intent(context, VpEgsVpnService::class.java).apply {
                        this.action = VpEgsVpnService.ACTION_CONNECT
                        putExtra(VpEgsVpnService.EXTRA_SERVER_NAME, name)
                        putExtra(VpEgsVpnService.EXTRA_CONFIG_JSON, cfg)
                    })
                }
            }
            ACTION_BEST -> {
                // Open app and trigger best scan — VPN prepare may be needed
                context.startActivity(
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra("run_best", true)
                )
            }
        }
    }

    companion object {
        const val ACTION_STOP = "com.vpegs.ms.NOTIF_STOP"
        const val ACTION_START = "com.vpegs.ms.NOTIF_START"
        const val ACTION_BEST = "com.vpegs.ms.NOTIF_BEST"
    }
}
