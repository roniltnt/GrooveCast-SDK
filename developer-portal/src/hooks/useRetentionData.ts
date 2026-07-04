import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError, isCancelledError }                from '../services/api';
import { getRetentionCurve }                          from '../services/analyticsService';
import type { RetentionCurveResponse }                from '../services/analyticsService';

const DEFAULT_BUCKET_MS = 10_000;

/** How long to wait after the last bucketSizeMs change before firing the request.
 *  Matches the typing/dragging cadence for a resolution slider. */
const DEBOUNCE_DELAY_MS = 400;

export interface UseRetentionDataOptions {
  /** Track identifier to query. An empty string suppresses fetching. */
  trackId:      string;
  /** Time-bucket width in ms. Debounced before use. Default: 10 000. */
  bucketSizeMs?: number;
  /**
   * Set to false to defer fetching (e.g. while a prerequisite is loading).
   * The hook returns to a clean idle state when false. Default: true.
   */
  enabled?: boolean;
}

export interface UseRetentionDataResult {
  /** The latest successful response, or null before the first successful fetch. */
  data: RetentionCurveResponse | null;

  /**
   * True during the initial fetch for a trackId (no data yet).
   * Show a loading skeleton when this is true.
   */
  isLoading: boolean;

  /**
   * True during any in-flight request, including refetches where data already exists.
   * Use this to show a subtle refresh spinner over the existing chart.
   */
  isValidating: boolean;

  /**
   * An ApiError if the most recent fetch failed, otherwise null.
   * Cleared on every new fetch attempt.
   */
  error: ApiError | null;

  /**
   * Triggers a new fetch with the current parameters, bypassing the debounce.
   * Safe to call repeatedly — rapid calls are collapsed by the internal refresh key.
   */
  refetch: () => void;
}

export function useRetentionData({
  trackId,
  bucketSizeMs = DEFAULT_BUCKET_MS,
  enabled      = true,
}: UseRetentionDataOptions): UseRetentionDataResult {

  const [data,         setData]         = useState<RetentionCurveResponse | null>(null);
  const [isLoading,    setIsLoading]    = useState(false);
  const [isValidating, setIsValidating] = useState(false);
  const [error,        setError]        = useState<ApiError | null>(null);

  // Incrementing this triggers a re-fetch without changing other deps.
  const [refreshKey, setRefreshKey] = useState(0);

  // When the user drags a resolution slider, bucketSizeMs fires on every
  // animation frame. We wait for 400 ms of silence before hitting the API.
  const [debouncedBucket, setDebouncedBucket] = useState(bucketSizeMs);

  useEffect(() => {
    const id = window.setTimeout(() => setDebouncedBucket(bucketSizeMs), DEBOUNCE_DELAY_MS);
    return () => window.clearTimeout(id);
  }, [bucketSizeMs]);

  const prevTrackIdRef = useRef<string | null>(null);

  useEffect(() => {
    const isNewTrack = prevTrackIdRef.current !== trackId;
    prevTrackIdRef.current = trackId;

    if (!enabled || !trackId.trim()) {
      setIsLoading(false);
      setIsValidating(false);
      if (isNewTrack) {
        setData(null);
        setError(null);
      }
      return;
    }

    const controller = new AbortController();

    // First fetch for a new track: show the loading skeleton (clear stale data).
    // Re-fetch for the same track: keep existing data, show the validating indicator.
    if (isNewTrack) {
      setData(null);
      setError(null);
      setIsLoading(true);
    }
    setIsValidating(true);
    setError(null);

    getRetentionCurve(trackId, debouncedBucket, controller.signal)
      .then((response) => {
        setData(response);
        setError(null);
        setIsLoading(false);
        setIsValidating(false);
      })
      .catch((err: unknown) => {
        // isCancelledError covers both AbortController and Axios internal cancellations.
        if (isCancelledError(err) || controller.signal.aborted) return;

        // Coerce to ApiError; the interceptor in api.ts guarantees this in
        // practice, but we guard for safety (tests, mocks, future changes).
        const apiErr: ApiError =
          err instanceof ApiError
            ? err
            : new ApiError(
                err instanceof Error ? err.message : 'Unexpected error',
                0,
                'UNKNOWN_ERROR'
              );

        setError(apiErr);
        setIsLoading(false);
        setIsValidating(false);
        // Keep stale data on error — the chart stays visible with an error banner,
        // rather than going blank. The user can refetch when ready.
      });

    return () => {
      controller.abort();
    };

  // refreshKey is intentionally in deps: incrementing it forces a re-fetch
  // without changing trackId or debouncedBucket.
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [trackId, debouncedBucket, enabled, refreshKey]);

  // useCallback ensures the returned reference is stable across renders so
  // parent components can safely pass it as a prop or add it to dep arrays.
  const refetch = useCallback(() => {
    setRefreshKey((k) => k + 1);
  }, []);

  return { data, isLoading, isValidating, error, refetch };
}
