package com.groovecast.sdk.api

import com.groovecast.sdk.GrooveCastSDK
import com.groovecast.sdk.api.models.PlaybackState
import com.groovecast.sdk.api.models.TrackInfo
import com.groovecast.sdk.internal.utils.SdkLogger
import kotlinx.coroutines.flow.StateFlow

/**
 * ## Error contract
 * **AudioMetrics never throws.** Every method is wrapped in [executeGuarded], which
 * catches all SDK-internal exceptions and logs them without propagating to the
 * host app. An SDK bug must never crash the host app.
 *
 * ## Thread safety
 * All methods are safe to call from any thread.
 */
public object AudioMetrics {

    private const val TAG = "AudioMetrics"

    /**
     * Emits on the thread that ExoPlayer reports state changes on (main thread).
     * Safe to collect from the main thread in Compose, Fragment, or Activity.
     */
    public val playbackState: StateFlow<PlaybackState>
        get() = GrooveCastSDK.getInstance().playbackState

    public val currentTrack: TrackInfo?
        get() = GrooveCastSDK.getInstance().playbackState.value.currentTrack

    /**
     * Must be called before any playback or analytics method.
     * Subsequent calls are no-ops (first call wins).
     */
    public fun configure(config: GrooveCastConfig) {
        // requiresConfig = false because this IS the configure call.
        executeGuarded(operation = "configure", requiresConfig = false) {
            GrooveCastSDK.getInstance().configure(config)
        }
    }

    /**
     * If another track is already playing or paused, [stop] is called first so the
     * previous session's buffered heartbeats are flushed before the new session begins.
     */
    public fun play(track: TrackInfo) {
        executeGuarded("play") {
            GrooveCastSDK.getInstance().startPlayback(track)
        }
    }

    /**
     * The analytics session ID is preserved so that [resume] continues the same
     * session rather than creating a new one. No network requests are made.
     */
    public fun pause() {
        executeGuarded("pause") {
            GrooveCastSDK.getInstance().pausePlayback()
        }
    }

    public fun resume() {
        executeGuarded("resume") {
            GrooveCastSDK.getInstance().resumePlayback()
        }
    }

    /**
     * Any buffered [com.groovecast.sdk.api.models.HeartbeatEvent]s are flushed
     * to the backend immediately. If the device is offline, the events are
     * persisted to Room and retried by WorkManager when connectivity returns.
     */
    public fun stop() {
        executeGuarded("stop") {
            GrooveCastSDK.getInstance().stopPlayback()
        }
    }

    /**
     * Analytics continuity is maintained — the next heartbeat event will record
     * the post-seek position, producing the correct retention curve shape on the backend.
     */
    public fun seekTo(positionMs: Long) {
        executeGuarded("seekTo") {
            require(positionMs >= 0L) {
                "seekTo: positionMs must be non-negative. Received: $positionMs"
            }
            GrooveCastSDK.getInstance().seekTo(positionMs)
        }
    }

    /**
     * After [shutdown], the SDK cannot be reused within the same process.
     * A fresh initialization requires an app restart (since [com.groovecast.sdk.initializer.GrooveCastInitializer]
     * is only invoked once per process lifecycle).
     *
     * Typical call sites: user logout (to prevent analytics from leaking across user sessions)
     * or [android.app.Application.onTerminate].
     */
    public fun shutdown() {
        // requiresConfig = false: shutdown must work even if configure() was skipped.
        executeGuarded(operation = "shutdown", requiresConfig = false) {
            GrooveCastSDK.getInstance().shutdown()
        }
    }

    /**
     * Protects every public SDK operation with three layers of defence:
     *
     * 1. **Initialization guard**: The SDK singleton must exist (created by
     *    [com.groovecast.sdk.initializer.GrooveCastInitializer]). If not, skip and log.
     *
     * 2. **Configuration guard** (when [requiresConfig] = true): [configure] must
     *    have been called before playback methods are invoked.
     *
     * 3. **Catch-all exception handler**: Any exception escaping the [block] is
     *    caught and logged. The SDK swallows its own failures to protect the host app.
     */
    private fun executeGuarded(
        operation:     String,
        requiresConfig: Boolean = true,
        block:         () -> Unit
    ) {
        try {
            if (!GrooveCastSDK.isInitialized) {
                SdkLogger.e(
                    TAG,
                    "[$operation] SDK is not initialized. " +
                    "Ensure GrooveCastInitializer is registered under " +
                    "InitializationProvider in the SDK AndroidManifest.xml."
                )
                return
            }

            if (requiresConfig && !GrooveCastSDK.getInstance().isConfigured) {
                SdkLogger.e(
                    TAG,
                    "[$operation] SDK is not configured. " +
                    "Call AudioMetrics.configure(GrooveCastConfig) before any playback method."
                )
                return
            }

            block()

        } catch (e: IllegalArgumentException) {
            // Caller passed invalid arguments (e.g. negative seekTo position).
            // Surface as an error log rather than a crash to uphold the no-crash contract.
            SdkLogger.e(TAG, "[$operation] Invalid argument: ${e.message}")
        } catch (e: Exception) {
            // Unexpected internal SDK failure — always a bug in the SDK.
            SdkLogger.e(TAG, "[$operation] Internal SDK error — please report this bug.", e)
        }
    }
}
