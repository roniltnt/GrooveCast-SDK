package com.groovecast.sdk.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.gson.Gson
import com.groovecast.sdk.GrooveCastSDK
import com.groovecast.sdk.internal.utils.SdkLogger
import com.groovecast.sdk.network.GrooveCastApi
import com.groovecast.sdk.storage.db.HeartbeatDao
import com.groovecast.sdk.storage.db.entities.HeartbeatEntity
import java.io.IOException

// public required — WorkManager instantiates this via reflection using the default WorkerFactory.
public class OfflineSyncWorker(
    context:      Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    private val gson = Gson()

    override suspend fun doWork(): Result {
        SdkLogger.d(TAG, "doWork() — attempt #$runAttemptCount")

        // Phase 1 init (ContentProvider-based) always runs before WorkManager jobs,
        // so getInstance() should not throw in practice. Guard defensively.
        val sdk = try {
            GrooveCastSDK.getInstance()
        } catch (e: IllegalStateException) {
            SdkLogger.e(TAG, "SDK not initialised — cannot sync. Worker will not retry.", e)
            return Result.failure()
        }

        // Phase 2 (configure) may not have run if the app was never opened since install.
        // Without a config there is no API key and no baseUrl — nothing to do.
        if (!sdk.isConfigured) {
            SdkLogger.d(TAG, "SDK not yet configured — skipping sync")
            return Result.success()
        }

        return drainQueue(
            dao = sdk.database.heartbeatDao(),
            api = sdk.retrofitClient.api
        )
    }

    private suspend fun drainQueue(dao: HeartbeatDao, api: GrooveCastApi): Result {
        dao.deleteExpired(HeartbeatEntity.MAX_RETRY_COUNT)

        val pending = dao.getPendingHeartbeats(limit = MAX_PAYLOADS_PER_RUN)

        if (pending.isEmpty()) {
            SdkLogger.d(TAG, "Queue empty — nothing to sync")
            return Result.success()
        }

        SdkLogger.d(TAG, "Syncing ${pending.size} payload(s)…")

        var deliveredCount = 0

        for (entity in pending) {
            // Deserialize. A null return means the JSON is unrecoverable — delete the row.
            val payload = entity.toPayload(gson)
            if (payload == null) {
                SdkLogger.w(TAG, "Corrupt entity (id=${entity.id}) — deleting")
                dao.deleteById(entity.id)
                continue
            }

            val controlFlow = deliverRow(dao, api, entity, payload)

            when (controlFlow) {
                RowResult.DELIVERED  -> deliveredCount++
                RowResult.STOP_RETRY -> {
                    SdkLogger.d(TAG, "Stopping run — will retry later ($deliveredCount delivered so far)")
                    return Result.retry()
                }
                RowResult.STOP_FAIL  -> {
                    SdkLogger.e(TAG, "Aborting sync — permanent failure")
                    return Result.failure()
                }
                RowResult.SKIPPED    -> { /* row incremented or deleted; continue loop */ }
            }
        }

        SdkLogger.d(TAG, "Sync complete — delivered $deliveredCount payload(s)")
        return Result.success()
    }

    private suspend fun deliverRow(
        dao:     HeartbeatDao,
        api:     GrooveCastApi,
        entity:  HeartbeatEntity,
        payload: com.groovecast.sdk.api.models.HeartbeatPayload
    ): RowResult {
        return try {
            val response = api.ingestBatch(payload)

            when {
                response.isSuccessful -> {
                    dao.deleteById(entity.id)
                    SdkLogger.d(TAG, "Synced entity (id=${entity.id}) events=${payload.eventCount}")
                    RowResult.DELIVERED
                }

                response.code() == 429 -> {
                    // Rate limited — stop and let WorkManager back off before retrying.
                    SdkLogger.w(TAG, "Rate limited (429) during sync")
                    RowResult.STOP_RETRY
                }

                response.code() == 401 || response.code() == 403 -> {
                    // Auth won't improve — abort the entire run.
                    SdkLogger.e(TAG, "Auth error (${response.code()}) — aborting sync. Check apiKey.")
                    RowResult.STOP_FAIL
                }

                else -> {
                    SdkLogger.w(TAG, "HTTP ${response.code()} for entity (id=${entity.id})")
                    retryOrDiscard(dao, entity)
                    RowResult.SKIPPED
                }
            }
        } catch (e: IOException) {
            SdkLogger.d(TAG, "Network failure (${e.javaClass.simpleName}) — stopping run")
            RowResult.STOP_RETRY
        }
    }

    private suspend fun retryOrDiscard(dao: HeartbeatDao, entity: HeartbeatEntity) {
        if (entity.retryCount >= HeartbeatEntity.MAX_RETRY_COUNT - 1) {
            SdkLogger.w(TAG, "Entity (id=${entity.id}) reached max retries — deleting")
            dao.deleteById(entity.id)
        } else {
            dao.incrementRetryCount(entity.id)
            SdkLogger.d(TAG, "Entity (id=${entity.id}) retry ${entity.retryCount + 1}/${HeartbeatEntity.MAX_RETRY_COUNT}")
        }
    }

    private enum class RowResult {
        DELIVERED,   // Payload accepted; row deleted; continue loop
        SKIPPED,     // Retryable failure; row updated; continue loop
        STOP_RETRY,  // Transient failure; stop loop; return Result.retry()
        STOP_FAIL    // Permanent failure; stop loop; return Result.failure()
    }

    private companion object {
        const val TAG                  = "OfflineSyncWorker"
        const val MAX_PAYLOADS_PER_RUN = 50
    }
}
