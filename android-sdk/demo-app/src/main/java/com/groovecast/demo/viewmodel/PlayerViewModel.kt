package com.groovecast.demo.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.groovecast.demo.data.demoPlaylist
import com.groovecast.sdk.api.AudioMetrics
import com.groovecast.sdk.api.models.PlaybackState
import com.groovecast.sdk.api.models.TrackInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn

class PlayerViewModel : ViewModel() {

    val demoTracks: List<TrackInfo> = demoPlaylist

    private val _selectedIndex = MutableStateFlow(0)
    val selectedIndex: StateFlow<Int> = _selectedIndex.asStateFlow()

    // SharingStarted.WhileSubscribed(5_000): keeps the upstream alive for 5 s after
    // the last subscriber disappears (e.g. screen rotates) so a config-change does
    // not tear down and re-subscribe the SDK's StateFlow unnecessarily.
    val playbackState: StateFlow<PlaybackState> = AudioMetrics.playbackState
        .stateIn(
            scope        = viewModelScope,
            started      = SharingStarted.WhileSubscribed(5_000),
            initialValue = PlaybackState.Idle
        )

    /**
     * Selects [index] in the track list and starts playback immediately.
     * If the same index is already playing, this restarts the track from zero.
     */
    fun selectAndPlay(index: Int) {
        val safeIndex = index.coerceIn(demoTracks.indices)
        _selectedIndex.value = safeIndex
        AudioMetrics.play(demoTracks[safeIndex])
    }

    /**
     * Smart play/pause toggle:
     *   Playing  → pause
     *   Paused   → resume (same session, same position)
     *   Idle / Ended → start the currently selected track
     */
    fun togglePlayPause() {
        when (playbackState.value) {
            is PlaybackState.Playing -> AudioMetrics.pause()
            is PlaybackState.Paused  -> AudioMetrics.resume()
            else                     -> selectAndPlay(_selectedIndex.value)
        }
    }

    /**
     * Seeks to [fraction] × track.durationMs.
     * Safe to call with 0f (start) or 1f (end). No-op for live streams.
     */
    fun seekTo(fraction: Float) {
        val durationMs = playbackState.value.currentTrack?.durationMs ?: return
        if (durationMs <= 0L) return
        AudioMetrics.seekTo((fraction.coerceIn(0f, 1f) * durationMs).toLong())
    }

    fun skipNext() {
        selectAndPlay(_selectedIndex.value + 1)
    }

    /**
     * If more than [RESTART_THRESHOLD_MS] into the track, seeks to 0:00.
     * Otherwise goes to the previous track (clamps at index 0).
     */
    fun skipPrevious() {
        if (playbackState.value.positionMs > RESTART_THRESHOLD_MS) {
            AudioMetrics.seekTo(0L)
        } else {
            selectAndPlay(_selectedIndex.value - 1)
        }
    }

    override fun onCleared() {
        super.onCleared()
        // Stop heartbeats and flush any pending analytics batch.
        // Does NOT call shutdown() — the SDK outlives the ViewModel.
        AudioMetrics.stop()
    }

    private companion object {
        // If the user taps "previous" and is ≥ 3 s in, we seek to 0:00
        // instead of going back to the prior track — standard music player UX.
        const val RESTART_THRESHOLD_MS = 3_000L
    }
}
