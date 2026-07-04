/**
 * analyticsService.ts — Typed functions for the GrooveCast analytics API.
 *
 * Each function maps 1-to-1 with a PortalController endpoint.
 * All functions accept an optional {@link AbortSignal} so callers can
 * cancel in-flight requests (e.g. React hooks aborting on unmount).
 *
 * Type definitions here mirror the Java records in PortalController.java.
 * Keep them in sync if the backend schema changes.
 */

import { apiClient } from './api';

// ── Response types ────────────────────────────────────────────────────────────
// Mirrors PortalController.RetentionDataPointDto and PortalController.RetentionCurveResponse.

/**
 * A single point on the track's retention / heatmap curve.
 *
 * positionMs    — start of this time-bucket (e.g. 30 000 = 0:30 mark)
 * listenerCount — unique sessions present at this position (absolute count)
 * retentionRate — % of total sessions still listening (0–100, 2 d.p.)
 * dropOffRate   — % of sessions lost since the previous bucket (0–100, 2 d.p.);
 *                 0 for the first data point
 */
export interface RetentionDataPoint {
  positionMs:    number;
  listenerCount: number;
  retentionRate: number;
  dropOffRate:   number;
}

/**
 * Full response from GET /api/v1/portal/tracks/{trackId}/retention.
 *
 * points           — ordered by positionMs ascending; gaps = zero listeners (complete drop-off)
 * peakListenerCount — max listenerCount across all points; use as heatmap colour denominator
 */
export interface RetentionCurveResponse {
  trackId:           string;
  bucketSizeMs:      number;
  totalBuckets:      number;
  peakListenerCount: number;
  points:            RetentionDataPoint[];
}

/**
 * Full response from GET /api/v1/portal/tracks/{trackId}/stats.
 *
 * completionRate — completedSessions / totalSessions × 100 (2 d.p.)
 * computedAtMs  — server-side Unix timestamp (ms); helps UI show cache age
 */
export interface TrackStatsResponse {
  trackId:           string;
  totalSessions:     number;
  totalListenedMs:   number;
  avgListenedMs:     number;
  totalEventCount:   number;
  completedSessions: number;
  completionRate:    number;
  computedAtMs:      number;
}

// ── Service functions ─────────────────────────────────────────────────────────

/**
 * Fetches the audience-retention curve for a track.
 *
 * @param trackId      The track identifier to query.
 * @param bucketSizeMs Width of each time-bucket in milliseconds.
 *                     Clamped server-side to [1 000, 300 000].
 *                     Default: 10 000 (10 s) — a good balance between granularity
 *                     and data point count for the heatmap render.
 * @param signal       AbortController signal; pass to cancel when the caller unmounts.
 *
 * @throws {ApiError}  For 4xx/5xx responses and network errors.
 * @throws            The raw axios cancel error when aborted (check with isCancelledError).
 *
 * @example
 * const controller = new AbortController();
 * const curve = await getRetentionCurve('my-track-id', 10_000, controller.signal);
 * // later: controller.abort();
 */
export async function getRetentionCurve(
  trackId:      string,
  bucketSizeMs: number = 10_000,
  signal?:      AbortSignal
): Promise<RetentionCurveResponse> {
  const response = await apiClient.get<RetentionCurveResponse>(
    `/api/v1/portal/tracks/${encodeURIComponent(trackId)}/retention`,
    {
      params: { bucketSizeMs },
      signal,
    }
  );
  return response.data;
}

/**
 * Fetches aggregate dashboard statistics for a track.
 *
 * Statistics are derived from pre-computed per-session counters on the server;
 * no heavy aggregation runs at query time, so this call is fast.
 *
 * @param trackId The track identifier to query.
 * @param signal  AbortController signal for cancellation.
 *
 * @throws {ApiError} For 4xx/5xx responses and network errors.
 */
export async function getTrackStats(
  trackId: string,
  signal?: AbortSignal
): Promise<TrackStatsResponse> {
  const response = await apiClient.get<TrackStatsResponse>(
    `/api/v1/portal/tracks/${encodeURIComponent(trackId)}/stats`,
    { signal }
  );
  return response.data;
}

// ── Utility helpers (used by the portal UI) ───────────────────────────────────

/** Converts milliseconds to a "m:ss" display string (e.g. 93 000 → "1:33"). */
export function formatDuration(ms: number): string {
  const totalSeconds = Math.floor(ms / 1_000);
  const minutes      = Math.floor(totalSeconds / 60);
  const seconds      = totalSeconds % 60;
  return `${minutes}:${String(seconds).padStart(2, '0')}`;
}

/**
 * Normalises a listener count relative to the peak value into a 0–1 heatmap intensity.
 *
 * @param listenerCount  Value to normalise.
 * @param peak           Maximum listener count in the dataset (RetentionCurveResponse.peakListenerCount).
 * @returns              0.0 to 1.0 clamped; 0 when peak is 0 (no data).
 */
export function toHeatmapIntensity(listenerCount: number, peak: number): number {
  if (peak === 0) return 0;
  return Math.min(1, Math.max(0, listenerCount / peak));
}
