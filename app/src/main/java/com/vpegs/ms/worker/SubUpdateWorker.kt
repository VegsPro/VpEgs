package com.vpegs.ms.worker

import android.content.Context
import android.util.Log
import androidx.work.*
import com.vpegs.ms.core.AdBlockEngine
import com.vpegs.ms.core.DebugLog
import com.vpegs.ms.core.SubscriptionUpdater
import com.vpegs.ms.data.Prefs
import java.util.concurrent.TimeUnit

/**
 * Background refresh of all auto-update subscriptions (servers + limits)
 * and periodic ad-list refresh so filters don't go stale after days.
 */
class SubUpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        return try {
            val results = SubscriptionUpdater.updateAll(applicationContext, onlyAutoUpdate = true, source = "worker")
            val ok = results.count { it.ok }
            Log.i(TAG, "sub update: $ok/${results.size} ok")
            DebugLog.i("worker: sub update $ok/${results.size}")
            results.filter { !it.ok }.forEach { DebugLog.w("worker fail ${it.subId}: ${it.error}") }
            // Refresh ad domain list so block rules stay current
            try {
                AdBlockEngine.updateLists(applicationContext)
            } catch (e: Exception) {
                Log.w(TAG, "adlist: ${e.message}")
            }
            // Touch routing stamp so next VPN connect reloads rules
            Prefs.touchRoutingStamp(applicationContext)
            if (ok == 0 && results.isNotEmpty()) Result.retry() else Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "doWork", e)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "SubUpdateWorker"
        private const val UNIQUE = "vpegs_sub_update"

        fun schedule(ctx: Context, hours: Int, enabled: Boolean) {
            val wm = WorkManager.getInstance(ctx.applicationContext)
            if (!enabled || hours <= 0) {
                wm.cancelUniqueWork(UNIQUE)
                return
            }
            // Android min period is 15 minutes; use hours as requested
            val period = hours.toLong().coerceIn(1, 168)
            val req = PeriodicWorkRequestBuilder<SubUpdateWorker>(period, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            wm.enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        /** One-shot immediate update (app open / manual). */
        fun enqueueNow(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<SubUpdateWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(ctx.applicationContext)
                .enqueueUniqueWork("${UNIQUE}_now", ExistingWorkPolicy.REPLACE, req)
        }
    }
}
