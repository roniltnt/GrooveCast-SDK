package com.groovecast.sdk.analytics

import com.groovecast.sdk.BuildConfig
import com.groovecast.sdk.api.GrooveCastConfig
import com.groovecast.sdk.api.models.HeartbeatEvent
import com.groovecast.sdk.api.models.HeartbeatPayload
import com.groovecast.sdk.api.models.TrackInfo
import com.groovecast.sdk.internal.utils.SdkLogger
import com.groovecast.sdk.network.NetworkBatchSender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Batching rationale:
//   Default batchSize=6, heartbeatIntervalMs=10 000ms → 1 network request per 60s
//   instead of 6 → 83% reduction in radio wake-ups and TCP handshakes.
//
// DEADLOCK PREVENTION:
//   drainAndSend() acquires the Mutex ONLY to snapshot+clear the queue.
//   NetworkBatchSender.enqueue() happens OUTSIDE the lock because holding
//   the Mutex across I/O would stall the entire ticker for hundreds of ms.
internal class BatchAggregator(
    private val config: GrooveCastConfig,
    private val networkBatchSender: NetworkBatchSender,
    private val scope: CoroutineScope
) {

    private val mutex = Mutex()
    private val pendingEvents = mutableListOf<HeartbeatEvent>()

    // Session metadata is updated on every add() and used when building the
    // HeartbeatPayload. Stored here (rather than as constructor params) because
    // the session is not known at aggregator construction time.
    private var activeTrack: TrackInfo? = null
    private var activeSessionId: String? = null

    /**
     * If adding this event brings the queue to [config.batchSize], the batch
     * is automatically flushed to [NetworkBatchSender]. The flush happens
     * outside the queue lock so network I/O never blocks subsequent [add] calls.
     */
    internal suspend fun add(
        event:     HeartbeatEvent,
        track:     TrackInfo,
        sessionId: String
    ) {
        val shouldFlush: Boolean = mutex.withLock {
            // Update session context on every add so we always have the latest
            // metadata when the batch is eventually flushed.
            activeTrack     = track
            activeSessionId = sessionId

            pendingEvents.add(event)
            val size = pendingEvents.size

            SdkLogger.d(TAG, "Event queued ($size / ${config.batchSize}): " +
                "pos=${event.positionMs}ms fraction=${"%.3f".format(event.listenedFraction)}")

            size >= config.batchSize
        }

        if (shouldFlush) {
            SdkLogger.d(TAG, "Batch threshold (${config.batchSize}) reached — auto-flushing")
            drainAndSend()
        }
    }

    /**
     * Called when a session ends or when a new track starts (to prevent prior-session
     * events from polluting the new session's batch). No-op if the queue is empty.
     */
    internal suspend fun flush() {
        drainAndSend()
    }

    /**
     * Used in crash-recovery scenarios where the session context is no longer
     * valid and attaching stale events to a new session would corrupt analytics.
     */
    internal suspend fun reset() {
        mutex.withLock {
            val dropped = pendingEvents.size
            pendingEvents.clear()
            activeTrack     = null
            activeSessionId = null
            if (dropped > 0) {
                SdkLogger.w(TAG, "reset(): discarded $dropped un-sent event(s) — session invalidated")
            }
        }
    }

    /**
     * ### Why the snapshot pattern?
     * Holding the Mutex across [NetworkBatchSender.enqueue] would block every
     * concurrent [add] call for the duration of the network request (potentially
     * hundreds of milliseconds). The snapshot pattern:
     *  1. Acquires the lock.
     *  2. Copies the list and clears the queue (fast, in-memory).
     *  3. Releases the lock.
     *  4. Constructs the payload and calls enqueue() with no lock held.
     *
     * ### Concurrent flush safety
     * If two coroutines call [drainAndSend] concurrently:
     *  - The first drains the queue; the second finds it empty and short-circuits.
     *  - No events are sent twice; no events are lost.
     */
    private suspend fun drainAndSend() {
        data class BatchSnapshot(
            val events:    List<HeartbeatEvent>,
            val track:     TrackInfo,
            val sessionId: String
        )

        // Snapshot under lock — fast, no I/O
        val snapshot: BatchSnapshot? = mutex.withLock {
            if (pendingEvents.isEmpty()) return@withLock null
            val track     = activeTrack     ?: return@withLock null
            val sessionId = activeSessionId ?: return@withLock null

            BatchSnapshot(
                events    = pendingEvents.toList(),
                track     = track,
                sessionId = sessionId
            ).also {
                pendingEvents.clear()
                SdkLogger.d(TAG, "Queue drained: ${it.events.size} event(s) snapshotted")
            }
        }

        snapshot ?: return

        // Build the wire-format payload — derives batchStartMs/batchEndMs from event
        // timestamps so the backend sees the real sampling window.
        val payload = HeartbeatPayload.fromEvents(
            sessionId       = snapshot.sessionId,
            track           = snapshot.track,
            userId          = config.userId,
            appId           = config.apiKey,
            sdkVersion      = BuildConfig.SDK_VERSION,
            events          = snapshot.events,
            isCrashRecovery = false   // OfflineSyncWorker sets this to true on retry
        )

        SdkLogger.d(
            TAG,
            "Dispatching payload: sessionId=${snapshot.sessionId} | " +
            "trackId=${snapshot.track.trackId} | " +
            "events=${snapshot.events.size} | " +
            "window=${payload.batchDurationMs}ms | " +
            "peak=${"%,.2f".format(payload.peakListenedFraction * 100)}%"
        )

        networkBatchSender.enqueue(payload)
    }

    private companion object {
        private const val TAG = "BatchAggregator"
    }
}
