package com.groovecast.sdk.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.groovecast.sdk.internal.utils.SdkLogger
import java.util.concurrent.TimeUnit

internal class SyncScheduler(private val context: Context) {

    internal fun schedulePeriodicSync(intervalMinutes: Long) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val workRequest = PeriodicWorkRequestBuilder<OfflineSyncWorker>(
            repeatInterval         = intervalMinutes,
            repeatIntervalTimeUnit = TimeUnit.MINUTES,
            // Flex interval: OS can run the job any time in the last 5 minutes of each
            // window, allowing task batching for battery efficiency and fewer radio wake-ups.
            flexTimeInterval       = FLEX_INTERVAL_MINUTES,
            flexTimeIntervalUnit   = TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                BACKOFF_DELAY_SECONDS,
                TimeUnit.SECONDS
            )
            .build()

        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(
                WORK_NAME,
                // KEEP prevents duplicate jobs from stacking up across app launches
                // if a job with this name already exists in WorkManager's database.
                ExistingPeriodicWorkPolicy.KEEP,
                workRequest
            )

        SdkLogger.d(
            TAG,
            "Periodic sync scheduled — interval=${intervalMinutes}min " +
            "flex=${FLEX_INTERVAL_MINUTES}min"
        )
    }

    internal fun cancelSync() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        SdkLogger.d(TAG, "Periodic sync cancelled")
    }

    private companion object {
        const val TAG                   = "SyncScheduler"
        const val WORK_NAME             = "groovecast_offline_sync"
        const val FLEX_INTERVAL_MINUTES = 5L
        const val BACKOFF_DELAY_SECONDS = 30L
    }
}
