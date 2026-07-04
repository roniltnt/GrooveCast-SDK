package com.groovecast.backend.portal.dto;

/**
 * A single point on a track's retention curve / audience heatmap.
 *
 * <h3>What a retention curve shows</h3>
 * <p>Plot {@link #positionMs} on the X-axis and {@link #retentionRate} on the
 * Y-axis to draw the audience-retention graph familiar from YouTube Studio.
 * A steep drop at a particular position is a drop-off point — the moment most
 * listeners abandon the track. The {@link #dropOffRate} value gives the
 * magnitude of that drop as a percentage, making it easy to rank positions
 * by "hurt" without manual differencing on the frontend.
 *
 * <h3>What a heatmap shows</h3>
 * <p>Plot each bucket as a horizontal bar coloured by {@link #listenerCount}
 * (or {@link #retentionRate}) relative to the peak bucket. This makes the
 * most-replayed sections immediately visible, independent of total audience size.
 *
 * <h3>Bucket semantics</h3>
 * <p>Each instance represents the half-open interval
 * {@code [positionMs, positionMs + bucketSizeMs)}. The bucket size is chosen
 * by the portal client when calling the retention endpoint and is echoed back
 * in the {@code RetentionCurveResponse.bucketSizeMs} field so the frontend
 * knows exactly what width to draw each bar.
 *
 * @param positionMs     Start of this time-bucket in milliseconds (e.g. 30 000 = 0:30 mark).
 *                       Buckets with zero listeners are omitted from the result set —
 *                       their absence on the X-axis signals complete listener drop-off.
 * @param listenerCount  Number of unique listening sessions that produced at least one
 *                       HEARTBEAT/PLAY/PAUSE/SEEK event inside this bucket.
 *                       Absolute value; useful for tooltips ("42 listeners were here").
 * @param retentionRate  Percentage of sessions (out of the total for this track) that
 *                       were present at this position. Range: 0.0–100.0, two decimal places.
 *                       The first bucket in the response is the reference point
 *                       (not necessarily 100% — listeners who skipped the intro are excluded).
 * @param dropOffRate    Percentage of sessions lost between the previous bucket and this one.
 *                       Always ≥ 0.0. Zero for the first bucket (no previous reference point).
 *                       A spike here signals a chapter boundary, ad insertion, or content quality issue.
 */
public record RetentionDataPointDto(
        long   positionMs,
        long   listenerCount,
        double retentionRate,
        double dropOffRate
) {}
