package com.groovecast.sdk.api.models

import com.google.gson.annotations.SerializedName

/**
 * The batch payload delivered to `POST /api/v1/ingest/batch`.
 *
 * ### Batching model
 * ```
 * t=0s   [HeartbeatEvent]  ─┐
 * t=10s  [HeartbeatEvent]   │
 * t=20s  [HeartbeatEvent]   │  BatchAggregator accumulates locally
 * t=30s  [HeartbeatEvent]   │
 * t=40s  [HeartbeatEvent]   │
 * t=50s  [HeartbeatEvent]  ─┘
 *                            └─► 1 × HeartbeatPayload (6 events, 60 s window)
 *                                    → POST /api/v1/ingest/batch
 * ```
 *
 * ### Offline resilience
 * When the device has no connectivity, payloads are serialized to JSON and
 * persisted in Room. [com.groovecast.sdk.sync.OfflineSyncWorker] re-sends them
 * when connectivity is restored, setting [isCrashRecovery] to `true` so the
 * backend can distinguish real-time from delayed ingestion.
 */
public data class HeartbeatPayload(

    @SerializedName("session_id")
    val sessionId: String,

    @SerializedName("track_id")
    val trackId: String,

    @SerializedName("user_id")
    val userId: String,

    @SerializedName("app_id")
    val appId: String,

    @SerializedName("sdk_version")
    val sdkVersion: String,

    @SerializedName("batch_start_ms")
    val batchStartMs: Long,

    @SerializedName("batch_end_ms")
    val batchEndMs: Long,

    @SerializedName("events")
    val events: List<HeartbeatEvent>,

    @SerializedName("is_crash_recovery")
    val isCrashRecovery: Boolean = false

) {
    init {
        require(sessionId.isNotBlank()) {
            "HeartbeatPayload.sessionId must not be blank."
        }
        require(trackId.isNotBlank()) {
            "HeartbeatPayload.trackId must not be blank."
        }
        require(userId.isNotBlank()) {
            "HeartbeatPayload.userId must not be blank."
        }
        require(appId.isNotBlank()) {
            "HeartbeatPayload.appId must not be blank."
        }
        require(events.isNotEmpty()) {
            "HeartbeatPayload must contain at least one HeartbeatEvent."
        }
        require(batchEndMs >= batchStartMs) {
            "HeartbeatPayload.batchEndMs ($batchEndMs) must be >= batchStartMs ($batchStartMs)."
        }
    }

    public val eventCount: Int
        get() = events.size

    public val batchDurationMs: Long
        get() = batchEndMs - batchStartMs

    public val peakListenedFraction: Float
        get() = events.maxOf { it.listenedFraction }

    public val totalBufferingEvents: Int
        get() = events.sumOf { it.bufferingEventCount }

    public companion object {

        /**
         * Creates a [HeartbeatPayload] from an accumulated list of [HeartbeatEvent]s.
         *
         * Derives [batchStartMs] and [batchEndMs] from the event list directly,
         * so callers do not need to track timestamps manually.
         */
        public fun fromEvents(
            sessionId:       String,
            track:           TrackInfo,
            userId:          String,
            appId:           String,
            sdkVersion:      String,
            events:          List<HeartbeatEvent>,
            isCrashRecovery: Boolean = false
        ): HeartbeatPayload {
            require(events.isNotEmpty()) {
                "Cannot create a HeartbeatPayload from an empty events list."
            }
            return HeartbeatPayload(
                sessionId       = sessionId,
                trackId         = track.trackId,
                userId          = userId,
                appId           = appId,
                sdkVersion      = sdkVersion,
                batchStartMs    = events.first().timestampMs,
                batchEndMs      = events.last().timestampMs,
                events          = events,
                isCrashRecovery = isCrashRecovery
            )
        }
    }
}
