package com.vpegs.ms.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vpegs.ms.core.DebugLog

/** Legacy broadcast actions → VpnControlService. */
class VpnNotifActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        DebugLog.i("notif action: $action")
        val mapped = when (action) {
            ACTION_STOP -> VpnControlService.ACTION_STOP
            ACTION_START -> VpnControlService.ACTION_START
            ACTION_BEST -> VpnControlService.ACTION_BEST
            else -> null
        } ?: return
        try {
            context.startForegroundService(
                Intent(context, VpnControlService::class.java).setAction(mapped)
            )
        } catch (e: Exception) {
            try {
                context.startService(Intent(context, VpnControlService::class.java).setAction(mapped))
            } catch (e2: Exception) {
                DebugLog.e("notif route", e2)
            }
        }
    }

    companion object {
        const val ACTION_STOP = "com.vpegs.ms.NOTIF_STOP"
        const val ACTION_START = "com.vpegs.ms.NOTIF_START"
        const val ACTION_BEST = "com.vpegs.ms.NOTIF_BEST"
    }
}
