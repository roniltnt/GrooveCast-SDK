package com.groovecast.sdk.api

/**
 * Settings are fixed for the lifetime of the SDK singleton — [AudioMetrics.configure]
 * applies the first call and ignores subsequent ones.
 */
public class GrooveCastConfig private constructor(

    public val apiKey: String,

    // The SDK never interprets or hashes this value.
    public val userId: String,

    // Override to point at a staging or local server during development.
    public val baseUrl: String,

    /**
     * Number of [com.groovecast.sdk.api.models.HeartbeatEvent]s to accumulate
     * before flushing one network batch.
     *
     * At the default 10-second sampling rate:
     *  - batchSize = 6  → 1 flush per minute   (recommended)
     *  - batchSize = 1  → flush on every tick   (high battery cost)
     *  - batchSize = 30 → 1 flush per 5 minutes (max latency)
     */
    public val batchSize: Int,

    // Shorter intervals produce higher-resolution retention curves at a small battery cost.
    public val heartbeatIntervalMs: Long,

    // Must be false in production builds.
    public val enableLogging: Boolean,

    public val enableCrashReporting: Boolean,

    public val offlineSyncIntervalMinutes: Long

) {

    public class Builder(
        private val apiKey:  String,
        private val userId:  String
    ) {
        private var baseUrl:                   String = DEFAULT_BASE_URL
        private var batchSize:                 Int    = DEFAULT_BATCH_SIZE
        private var heartbeatIntervalMs:       Long   = DEFAULT_HEARTBEAT_INTERVAL_MS
        private var enableLogging:             Boolean = false
        private var enableCrashReporting:      Boolean = true
        private var offlineSyncIntervalMinutes: Long   = DEFAULT_SYNC_INTERVAL_MINUTES

        public fun baseUrl(url: String): Builder = apply {
            require(url.startsWith("http://") || url.startsWith("https://")) {
                "baseUrl must begin with http:// or https://. Received: \"$url\""
            }
            baseUrl = url.trimEnd('/')
        }

        public fun batchSize(size: Int): Builder = apply {
            require(size in 1..50) {
                "batchSize must be in [1, 50]. Received: $size"
            }
            batchSize = size
        }

        public fun heartbeatIntervalMs(ms: Long): Builder = apply {
            require(ms >= 1_000L) {
                "heartbeatIntervalMs must be >= 1000. Received: $ms"
            }
            heartbeatIntervalMs = ms
        }

        public fun enableLogging(enable: Boolean): Builder = apply {
            enableLogging = enable
        }

        public fun enableCrashReporting(enable: Boolean): Builder = apply {
            enableCrashReporting = enable
        }

        public fun offlineSyncIntervalMinutes(minutes: Long): Builder = apply {
            require(minutes >= 1L) {
                "offlineSyncIntervalMinutes must be >= 1. Received: $minutes"
            }
            offlineSyncIntervalMinutes = minutes
        }

        public fun build(): GrooveCastConfig {
            require(apiKey.isNotBlank()) {
                "apiKey must not be blank. Obtain one from the GrooveCast developer portal."
            }
            require(userId.isNotBlank()) {
                "userId must not be blank."
            }
            return GrooveCastConfig(
                apiKey                     = apiKey,
                userId                     = userId,
                baseUrl                    = baseUrl,
                batchSize                  = batchSize,
                heartbeatIntervalMs        = heartbeatIntervalMs,
                enableLogging              = enableLogging,
                enableCrashReporting       = enableCrashReporting,
                offlineSyncIntervalMinutes = offlineSyncIntervalMinutes
            )
        }
    }

    public companion object {
        public const val DEFAULT_BASE_URL:               String = "https://api.groovecast.io"
        public const val DEFAULT_BATCH_SIZE:             Int    = 6
        public const val DEFAULT_HEARTBEAT_INTERVAL_MS:  Long   = 10_000L
        public const val DEFAULT_SYNC_INTERVAL_MINUTES:  Long   = 15L
    }
}
