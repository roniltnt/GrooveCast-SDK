package com.groovecast.sdk.analytics

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.groovecast.sdk.api.GrooveCastConfig
import com.groovecast.sdk.api.models.EventType
import com.groovecast.sdk.api.models.HeartbeatEvent
import com.groovecast.sdk.api.models.NetworkType
import com.groovecast.sdk.api.models.PlaybackState
import com.groovecast.sdk.api.models.TrackInfo
import com.groovecast.sdk.internal.utils.SdkLogger
import com.groovecast.sdk.network.NetworkBatchSender
import com.groovecast.sdk.playback.ExoPlayerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

internal class HeartbeatScheduler(
    private val context: Context,
    private val exoPlayerManager: ExoPlayerManager,
    private val networkBatchSender: NetworkBatchSender,
    private val config: GrooveCastConfig,
    private val scope: CoroutineScope
) {

    private val batchAggregator = BatchAggregator(
        config             = config,
        networkBatchSender = networkBatchSender,
        scope              = scope
    )

    // Written from the SDK orchestration layer (any thread). Read from the
    // tickerJob (IO thread). @Volatile ensures cross-thread visibility.
    @Volatile private var activeTrack: TrackInfo? = null
    @Volatile private var activeSessionId: String? = null

    private var tickerJob: Job? = null
    private var bufferingObserverJob: Job? = null

    // AtomicInteger because it is incremented by bufferingObserverJob (IO) and
    // read+reset by tickerJob (IO). Two separate coroutines = two threads.
    private val bufferingEventCounter = AtomicInteger(0)

    /**
     * If a session is already in progress, the accumulated events are flushed
     * before the new session begins so no events leak across sessions.
     */
    internal fun start(track: TrackInfo, sessionId: String) {
        val previousTrack = activeTrack
        if (previousTrack != null) {
            SdkLogger.d(TAG, "Flushing previous session (${previousTrack.trackId}) before starting new one")
            scope.launch(Dispatchers.IO) {
                batchAggregator.flush()
            }
        }

        stopTicker()
        stopBufferingObserver()
        bufferingEventCounter.set(0)

        activeTrack     = track
        activeSessionId = sessionId

        startBufferingObserver()
        startTicker()

        SdkLogger.d(
            TAG,
            "Session started: trackId=${track.trackId} | sessionId=$sessionId | " +
            "interval=${config.heartbeatIntervalMs}ms | batchSize=${config.batchSize}"
        )
    }

    /**
     * The buffering observer remains active so stall events during audio-focus
     * loss or buffering pauses are still recorded in the next sample.
     */
    internal fun pause() {
        stopTicker()
        SdkLogger.d(TAG, "Ticker paused (session preserved, buffering observer active)")
    }

    internal fun resume() {
        startTicker()
        SdkLogger.d(TAG, "Ticker resumed")
    }

    /**
     * Must be called BEFORE [ExoPlayerManager.stop] so that the final position
     * is still readable from [ExoPlayerManager.currentPositionMs].
     *
     * When [completed] is true (natural track end), the final event carries
     * [EventType.END] so the backend marks the session document as `completed = true`.
     *
     * @param completed Pass `true` when the track reached natural end-of-stream.
     */
    internal fun stopAndFlush(completed: Boolean = false) {
        stopTicker()
        stopBufferingObserver()

        val track     = activeTrack
        val sessionId = activeSessionId

        // Clear active session references before launching the IO coroutine
        // so a concurrent start() call sees a clean state immediately
        activeTrack     = null
        activeSessionId = null

        scope.launch(Dispatchers.IO) {
            if (track != null && sessionId != null) {
                val finalEvent = sampleEvent(track).let { base ->
                    if (completed) base.copy(eventType = EventType.END) else base
                }
                batchAggregator.add(finalEvent, track, sessionId)
                SdkLogger.d(TAG, "Final heartbeat captured: pos=${finalEvent.positionMs}ms completed=$completed")
            }
            batchAggregator.flush()
            SdkLogger.d(TAG, "stopAndFlush() complete (completed=$completed)")
        }
    }

    /**
     * Uses `while (isActive) { delay; sample }` rather than `scheduleAtFixedRate`
     * or `Timer` so that:
     * - Cancellation is cooperative and instant (delay is cancellable).
     * - The coroutine never overlaps with itself — the next tick starts only
     *   AFTER the current sample+batch work completes.
     * - Unhandled exceptions propagate to the SupervisorJob where they are logged.
     */
    private fun startTicker() {
        val track     = activeTrack     ?: return
        val sessionId = activeSessionId ?: return

        tickerJob?.cancel()
        tickerJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(config.heartbeatIntervalMs)

                // Re-read volatile refs after the delay; they may have changed
                // if stop() was called while we were waiting
                val currentTrack     = activeTrack     ?: break
                val currentSessionId = activeSessionId ?: break

                // Only sample when audio frames are actively being rendered.
                // Skip ticks during Loading (buffering) or Paused states — position
                // is not advancing and the event would add noise to the retention curve.
                val state = exoPlayerManager.playbackState.value
                if (state is PlaybackState.Playing) {
                    val event = sampleEvent(currentTrack)
                    batchAggregator.add(event, currentTrack, currentSessionId)
                    SdkLogger.d(
                        TAG,
                        "Tick: pos=${event.positionMs}ms | " +
                        "fraction=${"%.2f".format(event.listenedFraction)} | " +
                        "stalls=${event.bufferingEventCount} | net=${event.networkType}"
                    )
                } else {
                    SdkLogger.d(TAG, "Tick skipped — not Playing (${state::class.simpleName})")
                }
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    /**
     * Counts discrete transitions into [PlaybackState.Loading].
     *
     * "Discrete" means: successive Loading emissions only count as ONE stall.
     * This prevents a single buffering event from inflating the counter if
     * ExoPlayer briefly re-emits [PlaybackState.Loading] during re-buffering.
     */
    private fun startBufferingObserver() {
        bufferingObserverJob?.cancel()
        bufferingObserverJob = scope.launch(Dispatchers.IO) {
            var prevState: PlaybackState = PlaybackState.Idle
            exoPlayerManager.playbackState.collect { state ->
                if (state is PlaybackState.Loading && prevState !is PlaybackState.Loading) {
                    val count = bufferingEventCounter.incrementAndGet()
                    SdkLogger.d(TAG, "Buffering stall #$count detected")
                }
                prevState = state
            }
        }
    }

    private fun stopBufferingObserver() {
        bufferingObserverJob?.cancel()
        bufferingObserverJob = null
    }

    /**
     * Non-suspend because every data source it touches is either @Volatile or
     * AtomicInteger — no locking is needed.
     */
    private fun sampleEvent(track: TrackInfo): HeartbeatEvent {
        val positionMs        = exoPlayerManager.currentPositionMs
        val listenedFraction  = computeListenedFraction(positionMs, track.durationMs)
        val bufferingCount    = bufferingEventCounter.getAndSet(0)
        val networkType       = detectNetworkType()

        return HeartbeatEvent(
            timestampMs         = System.currentTimeMillis(),
            positionMs          = positionMs,
            listenedFraction    = listenedFraction,
            bufferingEventCount = bufferingCount,
            networkType         = networkType
        )
    }

    /**
     * Returns 0.0 for live streams (duration == 0) so the backend correctly
     * identifies them as non-completable content.
     *
     * Clamped to [0.0, 1.0] to guard against rounding errors in long-running
     * streams where position can briefly exceed reported duration.
     */
    private fun computeListenedFraction(positionMs: Long, durationMs: Long): Float {
        if (durationMs <= 0L) return 0f
        return (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Uses [NetworkCapabilities] on API 23+ and falls back to the deprecated
     * [android.net.NetworkInfo] API on older devices.
     */
    private fun detectNetworkType(): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            when {
                caps == null ->
                    NetworkType.NONE
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ->
                    NetworkType.WIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ->
                    NetworkType.CELLULAR
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ->
                    NetworkType.ETHERNET
                else ->
                    NetworkType.UNKNOWN
            }
        } else {
            @Suppress("DEPRECATION")
            when (cm.activeNetworkInfo?.type) {
                ConnectivityManager.TYPE_WIFI     -> NetworkType.WIFI
                ConnectivityManager.TYPE_MOBILE   -> NetworkType.CELLULAR
                ConnectivityManager.TYPE_ETHERNET -> NetworkType.ETHERNET
                null                              -> NetworkType.NONE
                else                              -> NetworkType.UNKNOWN
            }
        }
    }

    private companion object {
        private const val TAG = "HeartbeatScheduler"
    }
}
