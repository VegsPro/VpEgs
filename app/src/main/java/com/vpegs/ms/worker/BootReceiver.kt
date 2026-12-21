package com.vpegs.ms.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.vpegs.ms.core.DebugLog
import com.vpegs.ms.data.Prefs
import com.vpegs.ms.vpn.VpnControlService
import com.vpegs.ms.vpn.VpEgsVpnService

/** Re-schedule workers and optionally restore notification / VPN after reboot. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        try {
            val enabled = Prefs.loadBgUpdate(context)
            val hours = Prefs.loadBgUpdateHours(context)
            SubUpdateWorker.schedule(context, hours, enabled)
            if (enabled) SubUpdateWorker.enqueueNow(context)
        } catch (e: Exception) {
            DebugLog.e("boot worker", e)
        }
        try {
            if (Prefs.loadBootRestoreNotif(context) && Prefs.loadNotifEnabled(context)) {
                VpnControlService.start(context)
            }
            if (Prefs.loadBootRestoreVpn(context)) {
                if (VpnService.prepare(context) != null) return
                val sel = Prefs.loadSelectedId(context)
                val servers = Prefs.loadServers(context)
                val s = servers.find { it.id == sel } ?: servers.firstOrNull()
                val conf = s?.let { Prefs.loadConfigs(context)[it.id] }
                if (s != null && !conf.isNullOrBlank()) {
                    context.startForegroundService(Intent(context, VpEgsVpnService::class.java).apply {
                        this.action = VpEgsVpnService.ACTION_CONNECT
                        putExtra(VpEgsVpnService.EXTRA_SERVER_NAME, "${s.flag} ${s.name}")
                        putExtra(VpEgsVpnService.EXTRA_CONFIG_JSON, conf)
                    })
                }
            }
        } catch (e: Exception) {
            DebugLog.e("boot restore", e)
        }
    }
}
