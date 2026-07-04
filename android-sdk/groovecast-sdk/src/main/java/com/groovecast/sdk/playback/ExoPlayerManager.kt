package com.groovecast.sdk.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.groovecast.sdk.api.models.PlaybackState
import com.groovecast.sdk.api.models.TrackInfo
import com.groovecast.sdk.internal.utils.SdkLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// ExoPlayer.Builder.build() MUST be called on the main thread (Media3 contract).
// We do this inside an init coroutine dispatched on Dispatchers.Main.immediate
// and store the result in a CompletableDeferred<ExoPlayer>. Control methods also
// dispatch to Dispatchers.Main.immediate and await that deferred, so control calls
// issued before creation is complete are queued and execute in order.
internal class ExoPlayerManager(
    private val context: Context,
    private val scope: CoroutineScope
) {

    private val _playbackState = MutableStateFlow<PlaybackState>(PlaybackState.Idle)
    internal val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    // @Volatile because HeartbeatScheduler reads this on a Dispatchers.IO coroutine
    // while the main thread writes it.
    @Volatile
    internal var currentPositionMs: Long = 0L
        private set

    // Written exclusively from the main thread (inside Dispatchers.Main.immediate
    // coroutines), so no @Volatile needed — Player.Listener callbacks also run on main.
    private var currentTrack: TrackInfo? = null
    private var currentSessionId: String? = null

    private var positionTrackerJob: Job? = null
    private var isNoisyReceiverRegistered = false

    /**
     * Android does NOT automatically pause audio on headphone removal — without
     * this receiver the audio would abruptly switch to the speaker at full volume.
     */
    private val noisyAudioReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                SdkLogger.d(TAG, "Headphones unplugged — pausing to prevent unwanted speaker output")
                pause()
            }
        }
    }

    /**
     * Completing the deferred before attaching the Player.Listener is intentional:
     * any listener callback that calls [playerDeferred.getCompleted()] is guaranteed
     * to succeed because the listener is registered AFTER completion.
     */
    private val playerDeferred = CompletableDeferred<ExoPlayer>()

    private val audioFocusHandler: AudioFocusHandler by lazy {
        AudioFocusHandler(
            context = context,
            listener = object : AudioFocusListener {

                override fun onFocusGained(resumePlayback: Boolean) {
                    scope.launch(Dispatchers.Main.immediate) {
                        val player = playerDeferred.await()
                        player.volume = VOLUME_NORMAL
                        if (resumePlayback &&
                            player.playbackState == Player.STATE_READY &&
                            !player.isPlaying
                        ) {
                            SdkLogger.d(TAG, "Focus regained — auto-resuming after transient loss")
                            player.play()
                        }
                    }
                }

                override fun onFocusLostTransient() {
                    // Phone call ringing, assistant activated: pause silently.
                    // AudioFocusHandler will deliver onFocusGained(resumePlayback=true)
                    // when the interruption ends and we should auto-resume.
                    scope.launch(Dispatchers.Main.immediate) {
                        SdkLogger.d(TAG, "Transient focus loss — pausing (will auto-resume)")
                        playerDeferred.await().pause()
                    }
                }

                override fun onFocusLostPermanent() {
                    // Phone call connected, another music app took over.
                    // Stop (don't pause) and release focus — user must actively resume.
                    scope.launch(Dispatchers.Main.immediate) {
                        SdkLogger.d(TAG, "Permanent focus loss — stopping playback")
                        stopInternal()
                        audioFocusHandler.abandonFocus()
                    }
                }

                override fun onVolumeDuck() {
                    // Short GPS prompt or notification chime: reduce volume to 20%.
                    // The player keeps running — the interruption is brief and transparent.
                    scope.launch(Dispatchers.Main.immediate) {
                        SdkLogger.d(TAG, "Ducking volume → $VOLUME_DUCK")
                        playerDeferred.await().volume = VOLUME_DUCK
                    }
                }

                override fun onVolumeRestore() {
                    scope.launch(Dispatchers.Main.immediate) {
                        SdkLogger.d(TAG, "Restoring volume → $VOLUME_NORMAL")
                        playerDeferred.await().volume = VOLUME_NORMAL
                    }
                }
            }
        )
    }

    // All callbacks are guaranteed by Media3 to arrive on the main thread.
    // This lets us call playerDeferred.getCompleted() safely.
    private val playerListener: Player.Listener = object : Player.Listener {

        /**
         * STATE_READY + isPlaying transitions are handled in [onIsPlayingChanged],
         * which is the canonical callback for Playing ↔ Paused distinctions.
         */
        override fun onPlaybackStateChanged(exoState: Int) {
            val track     = currentTrack     ?: return
            val sessionId = currentSessionId ?: return

            when (exoState) {
                Player.STATE_BUFFERING -> {
                    stopPositionTracking()
                    _playbackState.value = PlaybackState.Loading(track)
                    SdkLogger.d(TAG, "Buffering: ${track.trackId}")
                }

                Player.STATE_ENDED -> {
                    stopPositionTracking()
                    unregisterNoisyReceiver()
                    audioFocusHandler.abandonFocus()
                    _playbackState.value = PlaybackState.Ended(track)
                    SdkLogger.d(TAG, "Ended: ${track.trackId}")
                    // Clear session so stale references don't appear in edge-case callbacks
                    currentTrack     = null
                    currentSessionId = null
                }

                Player.STATE_IDLE -> {
                    stopPositionTracking()
                    _playbackState.value = PlaybackState.Idle
                    SdkLogger.d(TAG, "Idle")
                }

                Player.STATE_READY -> {
                    // isPlaying drives the Playing/Paused distinction — handled below
                }
            }
        }

        /**
         * The definitive callback for distinguishing Playing from Paused.
         *
         * ExoPlayer delivers this after [onPlaybackStateChanged](STATE_READY),
         * so by the time we read [ExoPlayer.currentPosition] the value is stable.
         */
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val track     = currentTrack     ?: return
            val sessionId = currentSessionId ?: return
            // Safe: listener is attached only after playerDeferred.complete()
            val player    = if (playerDeferred.isCompleted) playerDeferred.getCompleted() else return

            if (isPlaying) {
                currentPositionMs  = player.currentPosition
                _playbackState.value = PlaybackState.Playing(
                    track      = track,
                    positionMs = currentPositionMs,
                    sessionId  = sessionId
                )
                startPositionTracking()
                SdkLogger.d(TAG, "Playing: ${track.trackId} @ ${currentPositionMs}ms")
            } else if (player.playbackState == Player.STATE_READY) {
                // STATE_READY + isPlaying=false means Paused (not Ended or Idle)
                stopPositionTracking()
                currentPositionMs  = player.currentPosition
                _playbackState.value = PlaybackState.Paused(
                    track      = track,
                    positionMs = currentPositionMs,
                    sessionId  = sessionId
                )
                SdkLogger.d(TAG, "Paused: ${track.trackId} @ ${currentPositionMs}ms")
            }
        }

        /**
         * Fires on seek and other position jumps. Syncing [currentPositionMs]
         * immediately here prevents HeartbeatScheduler from reading a stale value
         * in the 1-second window between seek and the next position-tracker tick.
         */
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            currentPositionMs = newPosition.positionMs
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                SdkLogger.d(
                    TAG,
                    "Seek: ${oldPosition.positionMs}ms → ${newPosition.positionMs}ms"
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            SdkLogger.e(TAG, "Player error [${error.errorCodeName}]: ${error.message}", error)
            stopPositionTracking()
            unregisterNoisyReceiver()
            audioFocusHandler.abandonFocus()

            _playbackState.value = PlaybackState.Error(
                message = buildErrorMessage(error),
                track   = currentTrack,
                cause   = error
            )

            // Clear session so the host app can call play() again immediately
            currentTrack     = null
            currentSessionId = null
            currentPositionMs = 0L
        }
    }

    init {
        scope.launch(Dispatchers.Main.immediate) {
            val player = ExoPlayer.Builder(context).build()

            // Complete the deferred BEFORE adding the listener so that any listener
            // callback calling playerDeferred.getCompleted() finds a completed deferred.
            playerDeferred.complete(player)
            player.addListener(playerListener)

            SdkLogger.d(TAG, "ExoPlayer created on main thread (Media3 ${getMedia3Version()}).")
        }
    }

    /**
     * Audio focus is requested before the player is prepared. If focus is
     * permanently denied, a [PlaybackState.Error] is emitted and the track is not loaded.
     */
    internal fun play(track: TrackInfo, sessionId: String) {
        scope.launch(Dispatchers.Main.immediate) {
            val player = playerDeferred.await()

            stopPositionTracking()
            unregisterNoisyReceiver()

            // Write tracking vars BEFORE prepare() so that the first listener
            // callbacks (STATE_BUFFERING) already see the correct track and sessionId.
            currentTrack      = track
            currentSessionId  = sessionId
            currentPositionMs = 0L

            val focusResult = audioFocusHandler.requestFocus()
            if (focusResult == AudioManager.AUDIOFOCUS_REQUEST_FAILED) {
                SdkLogger.e(TAG, "Audio focus denied — aborting play() for ${track.trackId}")
                _playbackState.value = PlaybackState.Error(
                    message = "Audio focus could not be acquired. " +
                              "Another app may hold focus exclusively.",
                    track   = track
                )
                // Reset tracking so the host app can retry cleanly
                currentTrack     = null
                currentSessionId = null
                return@launch
            }

            val mediaItem = MediaItem.Builder()
                .setUri(Uri.parse(track.audioUrl))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist)
                        .setArtworkUri(track.albumArtUrl?.let { Uri.parse(it) })
                        .setGenre(track.genre)
                        .build()
                )
                .build()

            player.setMediaItem(mediaItem)
            player.prepare()
            player.playWhenReady = true

            registerNoisyReceiver()

            SdkLogger.d(TAG, "Prepared: ${track.trackId} (focusResult=$focusResult)")
        }
    }

    /**
     * The analytics session ID is preserved by [HeartbeatScheduler]; calling
     * [resume] continues the same session rather than starting a new one.
     */
    internal fun pause() {
        scope.launch(Dispatchers.Main.immediate) {
            val player = playerDeferred.await()
            if (player.isPlaying) {
                player.pause()
                SdkLogger.d(TAG, "pause() called")
            }
        }
    }

    /**
     * Re-requests audio focus in case it was lost while paused.
     */
    internal fun resume() {
        scope.launch(Dispatchers.Main.immediate) {
            val focusResult = audioFocusHandler.requestFocus()
            if (focusResult != AudioManager.AUDIOFOCUS_REQUEST_FAILED) {
                playerDeferred.await().play()
                SdkLogger.d(TAG, "resume() — focus=$focusResult")
            } else {
                SdkLogger.w(TAG, "resume() — audio focus denied, cannot resume")
            }
        }
    }

    /**
     * [HeartbeatScheduler] must be stopped (and flushed) before calling this
     * — orchestrated by [com.groovecast.sdk.GrooveCastSDK.stopPlayback].
     */
    internal fun stop() {
        scope.launch(Dispatchers.Main.immediate) {
            stopInternal()
        }
    }

    /**
     * [currentPositionMs] is updated immediately via [onPositionDiscontinuity]
     * so the next HeartbeatScheduler tick sees the post-seek position.
     */
    internal fun seekTo(positionMs: Long) {
        scope.launch(Dispatchers.Main.immediate) {
            playerDeferred.await().seekTo(positionMs)
        }
    }

    internal fun release() {
        scope.launch(Dispatchers.Main.immediate) {
            stopPositionTracking()
            unregisterNoisyReceiver()
            audioFocusHandler.abandonFocus()

            if (playerDeferred.isCompleted) {
                val player = playerDeferred.getCompleted()
                player.removeListener(playerListener)
                player.release()
            }

            currentTrack      = null
            currentSessionId  = null
            currentPositionMs = 0L
            _playbackState.value = PlaybackState.Idle

            SdkLogger.d(TAG, "ExoPlayer released.")
        }
    }

    /**
     * Stops the player without releasing it. The ExoPlayer instance remains alive
     * and can be reused by the next [play] call.
     *
     * Must be called from a [Dispatchers.Main.immediate] coroutine.
     */
    private fun stopInternal() {
        stopPositionTracking()
        unregisterNoisyReceiver()
        audioFocusHandler.abandonFocus()

        if (playerDeferred.isCompleted) {
            playerDeferred.getCompleted().let { player ->
                player.stop()
                player.clearMediaItems()
            }
        }

        currentTrack      = null
        currentSessionId  = null
        currentPositionMs = 0L
        _playbackState.value = PlaybackState.Idle
        SdkLogger.d(TAG, "stopInternal() — player stopped, media cleared")
    }

    /**
     * Runs on the main thread so [ExoPlayer.currentPosition] is accessed on its
     * required thread. Writes [currentPositionMs] as a @Volatile field that
     * HeartbeatScheduler reads on a background thread.
     *
     * Also re-emits [PlaybackState.Playing] each tick so UI observers get smooth
     * seek-bar updates without the host app managing its own position polling.
     */
    private fun startPositionTracking() {
        positionTrackerJob?.cancel()
        positionTrackerJob = scope.launch(Dispatchers.Main.immediate) {
            while (isActive && playerDeferred.isCompleted) {
                val player = playerDeferred.getCompleted()

                if (player.isPlaying) {
                    currentPositionMs = player.currentPosition

                    // Refresh Playing state so UI seekbars update smoothly
                    val track     = currentTrack     ?: break
                    val sessionId = currentSessionId ?: break
                    _playbackState.value = PlaybackState.Playing(
                        track      = track,
                        positionMs = currentPositionMs,
                        sessionId  = sessionId
                    )
                }

                delay(POSITION_UPDATE_INTERVAL_MS)
            }
        }
    }

    private fun stopPositionTracking() {
        positionTrackerJob?.cancel()
        positionTrackerJob = null
    }

    private fun registerNoisyReceiver() {
        if (!isNoisyReceiverRegistered) {
            context.registerReceiver(
                noisyAudioReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            )
            isNoisyReceiverRegistered = true
            SdkLogger.d(TAG, "Noisy audio receiver registered")
        }
    }

    private fun unregisterNoisyReceiver() {
        if (isNoisyReceiverRegistered) {
            runCatching { context.unregisterReceiver(noisyAudioReceiver) }
            isNoisyReceiverRegistered = false
            SdkLogger.d(TAG, "Noisy audio receiver unregistered")
        }
    }

    private fun buildErrorMessage(error: PlaybackException): String = buildString {
        append("Playback failed [${error.errorCodeName}]")
        error.message?.let { append(": $it") }
    }

    private fun getMedia3Version(): String = runCatching {
        androidx.media3.common.util.UnstableApi::class.java.`package`?.implementationVersion
            ?: "unknown"
    }.getOrDefault("unknown")

    private companion object {
        private const val TAG = "ExoPlayerManager"

        private const val VOLUME_NORMAL = 1.0f

        // Low enough to be clearly subordinate to the interrupting audio,
        // high enough that the user knows playback is still live.
        private const val VOLUME_DUCK = 0.2f

        // 1 second is a good balance: granular enough for a smooth UI seekbar
        // without flooding the main thread or creating GC pressure from excessive
        // PlaybackState.Playing object allocations.
        private const val POSITION_UPDATE_INTERVAL_MS = 1_000L
    }
}
