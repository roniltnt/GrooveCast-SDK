package com.groovecast.sdk

import android.content.Context
import com.groovecast.sdk.api.GrooveCastConfig
import com.groovecast.sdk.api.models.PlaybackState
import com.groovecast.sdk.api.models.TrackInfo
import com.groovecast.sdk.analytics.HeartbeatScheduler
import com.groovecast.sdk.internal.utils.SdkLogger
import com.groovecast.sdk.network.NetworkBatchSender
import com.groovecast.sdk.network.RetrofitClient
import com.groovecast.sdk.playback.ExoPlayerManager
import com.groovecast.sdk.storage.db.GrooveCastDatabase
import com.groovecast.sdk.sync.SyncScheduler
import com.groovecast.sdk.telemetry.CrashReporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

// INTERNAL CLASS. Host apps must not reference this class directly.
// All public API interactions go through AudioMetrics (the public facade).
internal class GrooveCastSDK private constructor(
    internal val appContext: Context
) {

    // SupervisorJob: a child coroutine failure does NOT cancel sibling coroutines.
    // ExoPlayerManager switches to Dispatchers.Main internally for player creation,
    // since ExoPlayer requires the main thread.
    internal val sdkScope: CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Calls heartbeatScheduler.stopAndFlush(completed=true) when ExoPlayer emits
    // STATE_ENDED so the backend receives an END event and marks the session
    // document completed=true without any host-app interaction.
    @Volatile
    private var playbackEndObserverJob: Job? = null

    @Volatile
    private var _config: GrooveCastConfig? = null

    /**
     * Throws [IllegalStateException] if accessed before [configure] is called.
     * In practice, [com.groovecast.sdk.api.AudioMetrics.executeGuarded] prevents this.
     */
    internal val config: GrooveCastConfig
        get() = _config ?: error(
            "GrooveCastSDK has not been configured. " +
            "Call AudioMetrics.configure(GrooveCastConfig) before using any playback method."
        )

    internal val isConfigured: Boolean
        get() = _config != null

    // Safety invariant: every component that reads [config] is ONLY accessed from
    // within [executeGuarded] in AudioMetrics, which first checks [isConfigured].
    // Therefore lazy evaluation is safe — [config] will be set before any component
    // that depends on it is ever touched.

    internal val database: GrooveCastDatabase by lazy {
        GrooveCastDatabase.create(appContext)
    }

    // Reads config.baseUrl and config.apiKey; safe to access only after configure().
    internal val retrofitClient: RetrofitClient by lazy {
        RetrofitClient.create(config)
    }

    internal val networkBatchSender: NetworkBatchSender by lazy {
        NetworkBatchSender(
            api          = retrofitClient.api,
            heartbeatDao = database.heartbeatDao(),
            scope        = sdkScope
        )
    }

    // Constructed lazily so ExoPlayer is never created unless the host app
    // actually calls play(). Created on the main thread inside ExoPlayerManager.
    internal val exoPlayerManager: ExoPlayerManager by lazy {
        ExoPlayerManager(appContext, sdkScope)
    }

    internal val heartbeatScheduler: HeartbeatScheduler by lazy {
        HeartbeatScheduler(
            context            = appContext,       // needed for ConnectivityManager (network-type detection)
            exoPlayerManager   = exoPlayerManager,
            networkBatchSender = networkBatchSender,
            config             = config,
            scope              = sdkScope
        )
    }

    internal val crashReporter: CrashReporter by lazy {
        CrashReporter(networkBatchSender, config)
    }

    internal val syncScheduler: SyncScheduler by lazy {
        SyncScheduler(appContext)
    }

    internal val playbackState: StateFlow<PlaybackState>
        get() = exoPlayerManager.playbackState

    /**
     * A lightweight observer is launched that suspends until [PlaybackState.Ended]
     * is emitted, then calls [HeartbeatScheduler.stopAndFlush] with `completed = true`
     * so the backend marks the session as complete. The observer self-terminates after
     * handling the transition.
     */
    internal fun startPlayback(track: TrackInfo) {
        playbackEndObserverJob?.cancel()

        val sessionId = UUID.randomUUID().toString()
        SdkLogger.d(TAG, "startPlayback | trackId=${track.trackId} session=$sessionId")
        exoPlayerManager.play(track, sessionId)
        heartbeatScheduler.start(track, sessionId)

        playbackEndObserverJob = sdkScope.launch(Dispatchers.IO) {
            exoPlayerManager.playbackState.first { it is PlaybackState.Ended }
            SdkLogger.d(TAG, "Natural track completion detected — flushing as completed")
            heartbeatScheduler.stopAndFlush(completed = true)
        }
    }

    internal fun pausePlayback() {
        SdkLogger.d(TAG, "pausePlayback")
        exoPlayerManager.pause()
        heartbeatScheduler.pause()
    }

    internal fun resumePlayback() {
        SdkLogger.d(TAG, "resumePlayback")
        exoPlayerManager.resume()
        heartbeatScheduler.resume()
    }

    /**
     * The natural-completion observer is cancelled first to prevent a double-flush
     * if [stopPlayback] races with a [PlaybackState.Ended] emission.
     * HeartbeatScheduler is stopped before ExoPlayer so accumulated events are
     * flushed while the final position is still readable.
     */
    internal fun stopPlayback() {
        SdkLogger.d(TAG, "stopPlayback — flushing pending heartbeat batch")
        playbackEndObserverJob?.cancel()
        playbackEndObserverJob = null
        heartbeatScheduler.stopAndFlush()
        exoPlayerManager.stop()
    }

    internal fun seekTo(positionMs: Long) {
        SdkLogger.d(TAG, "seekTo ${positionMs}ms")
        exoPlayerManager.seekTo(positionMs)
    }

    /**
     * Calling [configure] more than once is a no-op. The first call wins.
     */
    internal fun configure(config: GrooveCastConfig) {
        if (isConfigured) {
            SdkLogger.w(TAG, "configure() called more than once. The first call wins — ignoring.")
            return
        }

        _config = config
        SdkLogger.isLoggingEnabled = config.enableLogging
        SdkLogger.d(TAG, "Phase 2 complete. apiKey=${config.apiKey.take(8)}*** userId=${config.userId}")

        if (config.enableCrashReporting) {
            crashReporter.install()
        }

        syncScheduler.schedulePeriodicSync(config.offlineSyncIntervalMinutes)
    }

    /**
     * After this call, the singleton reference is cleared. Because
     * [com.groovecast.sdk.initializer.GrooveCastInitializer] runs only once per process,
     * re-initialization is not possible without a full app restart.
     *
     * Each sub-shutdown is wrapped in [runCatching] so a partial failure does not
     * block the remaining teardown steps.
     */
    internal fun shutdown() {
        SdkLogger.d(TAG, "shutdown() — releasing resources")
        playbackEndObserverJob?.cancel()
        playbackEndObserverJob = null
        runCatching { heartbeatScheduler.stopAndFlush() }
        runCatching { exoPlayerManager.release() }
        runCatching { database.close() }
        sdkScope.cancel("GrooveCastSDK.shutdown() called")
        synchronized(Companion) { instance = null }
        SdkLogger.d(TAG, "SDK shut down cleanly.")
    }

    internal companion object {
        private const val TAG = "GrooveCastSDK"

        @Volatile
        private var instance: GrooveCastSDK? = null

        /**
         * @throws IllegalStateException when called before [GrooveCastInitializer]
         *   has run. In normal usage this cannot happen — the ContentProvider-based
         *   initializer completes before any application code executes.
         */
        internal fun getInstance(): GrooveCastSDK =
            instance ?: throw IllegalStateException(
                "GrooveCastSDK is not initialized.\n" +
                "Verify that GrooveCastInitializer is registered under " +
                "InitializationProvider in the SDK's AndroidManifest.xml " +
                "and that the manifest is merged into the host app's manifest."
            )

        /**
         * Uses double-checked locking so concurrent ContentProvider startups
         * (possible on some OEM ROMs) do not create two instances.
         *
         * Called exclusively by [com.groovecast.sdk.initializer.GrooveCastInitializer].
         * Must not be called by host-app code.
         */
        internal fun initializeInternal(context: Context): GrooveCastSDK =
            instance ?: synchronized(this) {
                instance ?: GrooveCastSDK(context.applicationContext).also {
                    instance = it
                    SdkLogger.d(TAG, "Phase 1 complete — context stored, components pending config.")
                }
            }

        internal val isInitialized: Boolean
            get() = instance != null
    }
}
