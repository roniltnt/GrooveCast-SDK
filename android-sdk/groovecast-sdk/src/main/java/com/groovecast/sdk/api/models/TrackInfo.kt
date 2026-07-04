package com.groovecast.sdk.api.models

import com.google.gson.annotations.SerializedName

/**
 * Every field annotated with [@SerializedName] uses snake_case so the object can
 * be serialized directly into the JSON payload sent to the backend without any
 * manual mapping step.
 */
public data class TrackInfo(

    @SerializedName("track_id")
    val trackId: String,

    @SerializedName("title")
    val title: String,

    @SerializedName("artist")
    val artist: String,

    @SerializedName("audio_url")
    val audioUrl: String,

    // Pass 0 when the duration is unknown (e.g. live streams).
    @SerializedName("duration_ms")
    val durationMs: Long = 0L,

    @SerializedName("album_art_url")
    val albumArtUrl: String? = null,

    @SerializedName("genre")
    val genre: String? = null,

    @SerializedName("metadata")
    val metadata: Map<String, String> = emptyMap()

) {
    init {
        require(trackId.isNotBlank()) {
            "TrackInfo.trackId must not be blank."
        }
        require(title.isNotBlank()) {
            "TrackInfo.title must not be blank."
        }
        require(artist.isNotBlank()) {
            "TrackInfo.artist must not be blank."
        }
        require(audioUrl.isNotBlank()) {
            "TrackInfo.audioUrl must not be blank."
        }
        require(audioUrl.startsWith("http://") || audioUrl.startsWith("https://")) {
            "TrackInfo.audioUrl must be a valid HTTP or HTTPS URI. Received: \"$audioUrl\""
        }
        require(durationMs >= 0L) {
            "TrackInfo.durationMs must be non-negative. Received: $durationMs"
        }
    }

    public val hasKnownDuration: Boolean
        get() = durationMs > 0L

    public val durationLabel: String
        get() {
            if (!hasKnownDuration) return "Live"
            val totalSeconds = durationMs / 1_000L
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            return "$minutes:${seconds.toString().padStart(2, '0')}"
        }

    public class Builder(
        private val trackId:  String,
        private val title:    String,
        private val artist:   String,
        private val audioUrl: String
    ) {
        private var durationMs:   Long                    = 0L
        private var albumArtUrl:  String?                 = null
        private var genre:        String?                 = null
        private var metadata:     MutableMap<String, String> = mutableMapOf()

        public fun durationMs(ms: Long):         Builder = apply { durationMs  = ms }
        public fun albumArtUrl(url: String?):    Builder = apply { albumArtUrl = url }
        public fun genre(genre: String?):        Builder = apply { this.genre  = genre }

        public fun metadata(key: String, value: String): Builder = apply {
            metadata[key] = value
        }

        public fun metadata(map: Map<String, String>): Builder = apply {
            metadata = map.toMutableMap()
        }

        public fun build(): TrackInfo = TrackInfo(
            trackId    = trackId,
            title      = title,
            artist     = artist,
            audioUrl   = audioUrl,
            durationMs  = durationMs,
            albumArtUrl = albumArtUrl,
            genre       = genre,
            metadata    = metadata.toMap()
        )
    }
}
