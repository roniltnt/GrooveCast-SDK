package com.groovecast.sdk.storage.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.google.gson.Gson
import com.groovecast.sdk.api.models.HeartbeatPayload
import com.groovecast.sdk.internal.utils.SdkLogger

// Persistence strategy — serialize the full payload as JSON (not split into N columns):
//   - The schema stays stable even as HeartbeatPayload evolves.
//   - OfflineSyncWorker can re-send the payload verbatim without reconstruction.
//   - The original batchStartMs/batchEndMs timestamps are preserved exactly.
//
// sessionId and trackId are denormalized so DAO queries can filter rows
// without deserializing payloadJson for every row.
@Entity(
    tableName = "heartbeat_queue",
    indices = [
        // Fast lookup when OfflineSyncWorker deletes all rows for a cancelled session
        Index(value = ["session_id"]),
        // Fast ORDER BY for FIFO delivery
        Index(value = ["created_at_ms"])
    ]
)
internal data class HeartbeatEntity(

    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    @ColumnInfo(name = "payload_json")
    val payloadJson: String,

    /** Denormalized; queried directly without deserializing [payloadJson]. */
    @ColumnInfo(name = "session_id")
    val sessionId: String,

    /** Denormalized; queried directly without deserializing [payloadJson]. */
    @ColumnInfo(name = "track_id")
    val trackId: String,

    /** Unix epoch ms at the time of row insertion — FIFO delivery ordering. */
    @ColumnInfo(name = "created_at_ms")
    val createdAtMs: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "retry_count")
    val retryCount: Int = 0

) {

    /**
     * Sets [HeartbeatPayload.isCrashRecovery] to `true` because any payload
     * retrieved from the offline queue was, by definition, not delivered in
     * real-time. The backend uses this flag to exclude retried payloads from
     * live dashboard aggregations.
     *
     * Returns `null` if deserialization fails (e.g. corrupted JSON from a
     * schema migration). The caller should delete the row on null to prevent
     * it from blocking the queue.
     */
    fun toPayload(gson: Gson): HeartbeatPayload? = runCatching {
        gson.fromJson(payloadJson, HeartbeatPayload::class.java)
            .copy(isCrashRecovery = true)
    }.getOrElse { error ->
        SdkLogger.e(ENTITY_TAG, "Failed to deserialize HeartbeatEntity(id=$id): ${error.message}")
        null
    }

    companion object {

        /**
         * 5 retries × 15-minute WorkManager minimum interval = 75 minutes of offline tolerance.
         * After 75 minutes of failed delivery the events are too stale to be useful for the
         * real-time retention dashboard, so discarding is correct.
         */
        const val MAX_RETRY_COUNT: Int = 5

        fun fromPayload(payload: HeartbeatPayload, gson: Gson): HeartbeatEntity =
            HeartbeatEntity(
                payloadJson  = gson.toJson(payload),
                sessionId    = payload.sessionId,
                trackId      = payload.trackId,
                createdAtMs  = System.currentTimeMillis(),
                retryCount   = 0
            )

        private const val ENTITY_TAG = "HeartbeatEntity"
    }
}
