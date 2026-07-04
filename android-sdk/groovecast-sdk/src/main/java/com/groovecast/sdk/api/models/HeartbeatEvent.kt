package com.groovecast.sdk.api.models

import com.google.gson.annotations.SerializedName

public data class HeartbeatEvent(

    @SerializedName("timestamp_ms")
    val timestampMs: Long,

    @SerializedName("position_ms")
    val positionMs: Long,

    @SerializedName("listened_fraction")
    val listenedFraction: Float,

    @SerializedName("buffering_event_count")
    val bufferingEventCount: Int = 0,

    @SerializedName("network_type")
    val networkType: String = NetworkType.UNKNOWN,

    // Null for routine heartbeat samples. Set to [EventType.END] by HeartbeatScheduler
    // on the final flush when the track reaches natural completion, so the backend
    // can mark the session document as completed without requiring host-app instrumentation.
    @SerializedName("event_type")
    val eventType: String? = null

) {
    init {
        require(timestampMs >= 0L) {
            "HeartbeatEvent.timestampMs must be non-negative. Received: $timestampMs"
        }
        require(positionMs >= 0L) {
            "HeartbeatEvent.positionMs must be non-negative. Received: $positionMs"
        }
        require(listenedFraction in 0f..1f) {
            "HeartbeatEvent.listenedFraction must be in [0.0, 1.0]. Received: $listenedFraction"
        }
        require(bufferingEventCount >= 0) {
            "HeartbeatEvent.bufferingEventCount must be non-negative. Received: $bufferingEventCount"
        }
    }

    public val hadBufferingStall: Boolean
        get() = bufferingEventCount > 0
}

public object EventType {
    public const val END:  String = "END"
    public const val STOP: String = "STOP"
}
