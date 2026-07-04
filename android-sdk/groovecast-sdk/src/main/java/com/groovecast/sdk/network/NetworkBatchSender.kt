package com.groovecast.sdk.network

import com.google.gson.Gson
import com.groovecast.sdk.api.models.HeartbeatPayload
import com.groovecast.sdk.internal.utils.SdkLogger
import com.groovecast.sdk.storage.db.HeartbeatDao
import com.groovecast.sdk.storage.db.entities.HeartbeatEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.IOException

// HTTP response policy:
//   2xx          → success
//   429 / 5xx    → transient; persist to Room for later retry
//   401 / 403    → auth error; discard (retrying with the same key won't help)
//   other 4xx    → client error; discard (malformed payload, not a retry candidate)
//   IOException  → no connectivity; persist to Room immediately
internal class NetworkBatchSender(
    private val api:          GrooveCastApi,
    private val heartbeatDao: HeartbeatDao,
    private val scope:        CoroutineScope
) {

    private val gson = Gson()

    /**
     * Non-suspending: launches a fire-and-forget IO coroutine so the caller
     * (BatchAggregator) is never blocked by network I/O. The heartbeat ticker
     * must keep its rhythm regardless of whether a previous batch has been delivered.
     */
    internal fun enqueue(payload: HeartbeatPayload) {
        scope.launch(Dispatchers.IO) {
            attemptDelivery(payload)
        }
    }

    private suspend fun attemptDelivery(payload: HeartbeatPayload) {
        try {
            val response = api.ingestBatch(payload)

            when {
                response.isSuccessful -> {
                    val body = response.body()
                    SdkLogger.d(
                        TAG,
                        "Delivered: sessionId=${payload.sessionId} " +
                        "events=${payload.eventCount} processed=${body?.processedCount}"
                    )
                }

                response.code() == 429 -> {
                    SdkLogger.w(TAG, "Rate limited (429) — queuing offline for retry")
                    persistToRoom(payload)
                }

                response.code() in 500..599 -> {
                    SdkLogger.w(TAG, "Server error (${response.code()}) — queuing offline for retry")
                    persistToRoom(payload)
                }

                response.code() == 401 || response.code() == 403 -> {
                    // Retrying with the same apiKey will always fail — log and discard.
                    SdkLogger.e(
                        TAG,
                        "Auth error (${response.code()}) — payload discarded. " +
                        "Verify GrooveCastConfig.apiKey is correct."
                    )
                }

                else -> {
                    // Unexpected 4xx or other: discard (retrying a bad request won't help).
                    val errorSnippet = response.errorBody()?.string()?.take(200) ?: ""
                    SdkLogger.w(
                        TAG,
                        "Unexpected response (${response.code()}) — payload discarded. $errorSnippet"
                    )
                }
            }
        } catch (e: IOException) {
            SdkLogger.d(TAG, "No network (${e.javaClass.simpleName}) — queuing offline")
            persistToRoom(payload)
        } catch (e: Exception) {
            SdkLogger.e(TAG, "Unexpected delivery error — queuing offline as fallback", e)
            persistToRoom(payload)
        }
    }

    private suspend fun persistToRoom(payload: HeartbeatPayload) {
        try {
            val entity = HeartbeatEntity.fromPayload(payload, gson)
            val rowId  = heartbeatDao.insertHeartbeat(entity)
            SdkLogger.d(
                TAG,
                "Stored offline (rowId=$rowId): sessionId=${payload.sessionId} " +
                "events=${payload.eventCount}"
            )
        } catch (e: Exception) {
            // Room INSERT failure — the payload is lost.
            // This can happen if the database has been corrupted or the disk is full.
            SdkLogger.e(TAG, "Room INSERT failed — payload lost for sessionId=${payload.sessionId}", e)
        }
    }

    private companion object {
        const val TAG = "NetworkBatchSender"
    }
}
