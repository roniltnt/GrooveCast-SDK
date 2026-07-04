package com.groovecast.backend.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * A single playback-position sample within a {@link ListeningSession}.
 *
 * <p>Stored as an embedded sub-document inside the {@code events} array of
 * {@link ListeningSession}. There is intentionally no {@code @Document}
 * annotation here — MongoDB persists this class only as part of its parent
 * document, never as a top-level collection entry.
 *
 * <h3>Time-series upsert strategy</h3>
 * The ingest endpoint uses a MongoDB {@code $push} operation on the parent
 * session's {@code events} array. Events are appended in the order they
 * arrive; {@link #sequenceNumber} preserves their original SDK-side ordering
 * for analytics queries that must reconstruct the exact playback timeline.
 *
 * <h3>Listening-time calculation</h3>
 * {@link #intervalMs} records how many milliseconds elapsed since the
 * previous event in this session. Summing {@code intervalMs} across all
 * {@code HEARTBEAT} events gives total active listening time without
 * requiring a separate aggregation pipeline step.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HeartbeatEvent {

    // ── What happened ─────────────────────────────────────────────────────────

    /**
     * Type of this event, emitted by the Android SDK.
     *
     * <ul>
     *   <li>{@code HEARTBEAT} — periodic position sample (every ~10 s)</li>
     *   <li>{@code PLAY}      — user or auto-play started/resumed</li>
     *   <li>{@code PAUSE}     — user or system-driven pause</li>
     *   <li>{@code SEEK}      — user dragged the seek bar</li>
     *   <li>{@code STOP}      — session ended by explicit stop()</li>
     *   <li>{@code END}       — track reached its natural end</li>
     *   <li>{@code ERROR}     — playback error recorded by the SDK</li>
     * </ul>
     */
    private String eventType;

    // ── When it happened ──────────────────────────────────────────────────────

    /**
     * Wall-clock time at which the SDK recorded this event.
     *
     * Stored as UTC {@link Instant}. MongoDB serialises this as an ISODate,
     * which enables native time-range queries ({@code $gte}/{@code $lte})
     * without epoch-to-date conversion in the aggregation pipeline.
     */
    private Instant recordedAt;

    /**
     * Sequence number assigned by the SDK, starting at 0 for each session.
     *
     * Use this field — not insertion order — when reconstructing the
     * canonical event timeline, because offline-synced batches may arrive
     * out of wall-clock order.
     */
    private int sequenceNumber;

    // ── Where in the track ────────────────────────────────────────────────────

    /**
     * Playback cursor position in milliseconds at the moment this event fired.
     *
     * For {@code SEEK} events this is the <em>destination</em> position
     * (i.e. where playback resumed after the seek, not where it jumped from).
     */
    private long positionMs;

    // ── Listening-time accounting ─────────────────────────────────────────────

    /**
     * Milliseconds of continuous listening since the previous event.
     *
     * Set to {@code 0} for the first event in a session and for any event
     * that follows a pause (because no audio was rendered during the gap).
     * Summing this field over all {@code HEARTBEAT} events yields the
     * session's total active listening duration.
     */
    private long intervalMs;

    // ── Optional diagnostic payload ───────────────────────────────────────────

    /**
     * Human-readable error description, populated only when
     * {@link #eventType} is {@code "ERROR"}. Null for all other event types.
     */
    private String errorMessage;
}
