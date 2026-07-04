package com.groovecast.demo.data

import com.groovecast.sdk.api.models.TrackInfo

// SoundHelix audio is royalty-free and publicly accessible — no hosting required
// for development testing.
internal val demoPlaylist: List<TrackInfo> = listOf(
    TrackInfo.Builder(
        trackId  = "demo_track_01",
        title    = "Midnight Echoes",
        artist   = "Luna Keys",
        audioUrl = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3"
    )
        .durationMs(372_000L)
        .genre("Electronic")
        .metadata("source", "SoundHelix")
        .build(),

    TrackInfo.Builder(
        trackId  = "demo_track_02",
        title    = "Coastal Drift",
        artist   = "The Tide Band",
        audioUrl = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-2.mp3"
    )
        .durationMs(308_000L)
        .genre("Ambient")
        .metadata("source", "SoundHelix")
        .build(),

    TrackInfo.Builder(
        trackId  = "demo_track_03",
        title    = "Neon Horizon",
        artist   = "Skyline Collective",
        audioUrl = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-3.mp3"
    )
        .durationMs(420_000L)
        .genre("Synthwave")
        .metadata("source", "SoundHelix")
        .build(),

    TrackInfo.Builder(
        trackId  = "demo_track_04",
        title    = "Urban Pulse",
        artist   = "Street Beats",
        audioUrl = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-4.mp3"
    )
        .durationMs(265_000L)
        .genre("Hip-Hop")
        .metadata("source", "SoundHelix")
        .build(),

    TrackInfo.Builder(
        trackId  = "demo_track_05",
        title    = "Open Fields",
        artist   = "Meadow Sounds",
        audioUrl = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-5.mp3"
    )
        .durationMs(341_000L)
        .genre("Folk")
        .metadata("source", "SoundHelix")
        .build()
)
