package com.groovecast.sdk.network

import com.google.gson.annotations.SerializedName

internal data class IngestResponse(
    @SerializedName("success")
    val success: Boolean,

    @SerializedName("message")
    val message: String = "",

    /** Number of HeartbeatEvents the backend committed to storage. */
    @SerializedName("processed_count")
    val processedCount: Int = 0,

    @SerializedName("session_id")
    val sessionId: String = ""
)
