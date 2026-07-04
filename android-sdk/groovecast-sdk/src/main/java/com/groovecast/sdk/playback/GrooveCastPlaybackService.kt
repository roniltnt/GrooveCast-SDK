package com.groovecast.sdk.playback

import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.groovecast.sdk.internal.utils.SdkLogger

/**
 * Declared in the SDK's `AndroidManifest.xml` with
 * `foregroundServiceType="mediaPlayback"` so Android allows the service to run
 * while the host app is in the background.
 *
 * ## Role in the playback stack
 * ```
 * Host App UI  ──►  AudioMetrics  ──►  GrooveCastSDK
 *                                            │
 *                                   ExoPlayerManager
 *                                            │
 *                                 GrooveCastPlaybackService
 *                                    (owns MediaSession)
 *                                            │
 *                               System / Bluetooth / Auto
 * ```
 *
 * Full MediaSession ↔ ExoPlayer wiring will be implemented when
 * ExoPlayerManager is extended with `MediaSession.Builder`. This stub satisfies
 * the manifest declaration so the SDK compiles and the system can bind safely.
 */
internal class GrooveCastPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        SdkLogger.d(TAG, "GrooveCastPlaybackService created")
        // MediaSession will be initialised here when ExoPlayerManager
        // is extended with full background-playback support.
    }

    // Returns null until ExoPlayer and the MediaSession are fully initialised.
    // Media3 tolerates a null return and will retry binding.
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onDestroy() {
        SdkLogger.d(TAG, "GrooveCastPlaybackService destroyed")
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private companion object {
        private const val TAG = "PlaybackService"
    }
}
