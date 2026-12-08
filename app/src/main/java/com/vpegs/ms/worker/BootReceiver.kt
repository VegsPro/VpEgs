package com.vpegs.ms.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vpegs.ms.data.Prefs

/** Re-schedule background subscription updates after reboot. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != Intent.ACTION_QUICKBOOT_POWERON
        ) return
        try {
            val enabled = Prefs.loadBgUpdate(context)
            val hours = Prefs.loadBgUpdateHours(context)
            SubUpdateWorker.schedule(context, hours, enabled)
            // Kick one update after boot when network is up
            if (enabled) SubUpdateWorker.enqueueNow(context)
        } catch (_: Exception) {}
    }
}
