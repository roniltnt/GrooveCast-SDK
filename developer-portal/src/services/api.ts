/**
 * api.ts — Axios instance and shared HTTP utilities for the GrooveCast portal.
 *
 * Environment variables (Vite convention, prefix with VITE_):
 *   VITE_API_BASE_URL  — Full base URL of the Spring Boot backend.
 *                        Local dev default: http://localhost:8080
 *                        Koyeb production:  https://<your-app>.koyeb.app
 *   VITE_API_KEY       — The API key sent in every request's x-api-key header.
 *                        Must match one of the GROOVECAST_API_KEYS values on the server.
 *
 * Usage:
 *   import { apiClient } from './api';
 *   const { data } = await apiClient.get('/api/v1/portal/tracks/abc/stats');
 */

import axios, {
  AxiosError,
  AxiosInstance,
  InternalAxiosRequestConfig,
} from 'axios';

// ── Environment ───────────────────────────────────────────────────────────────

const BASE_URL: string =
  import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080';

const API_KEY: string = import.meta.env.VITE_API_KEY ?? '';

// Warn at startup so developers see a clear message rather than a 401 cascade.
if (!API_KEY) {
  console.error(
    '[GrooveCast Portal] VITE_API_KEY is not set — every request will ' +
      'be rejected by the server with 401. Add it to your .env.local file.'
  );
}

// ── Custom error ──────────────────────────────────────────────────────────────

/**
 * Thrown by the response interceptor for any non-2xx response or network failure.
 *
 * @property status   HTTP status code; 0 for network errors, 408 for timeouts.
 * @property code     Machine-readable error code from the server's JSON body
 *                    (e.g. "invalid_api_key", "rate_limit_exceeded") or a
 *                    client-side sentinel ("NETWORK_ERROR", "TIMEOUT").
 */
export class ApiError extends Error {
  public readonly status: number;
  public readonly code:   string;

  constructor(message: string, status: number, code = 'UNKNOWN_ERROR') {
    super(message);
    this.name   = 'ApiError';
    this.status = status;
    this.code   = code;
    // Maintains correct instanceof checks after TypeScript compilation to ES5.
    Object.setPrototypeOf(this, ApiError.prototype);
  }

  /** True for authentication failures — the API key is missing or invalid. */
  get isAuthError(): boolean {
    return this.status === 401 || this.status === 403;
  }

  /** True when the server asked the client to back off. */
  get isRateLimited(): boolean {
    return this.status === 429;
  }

  /** True for client-side connectivity problems (no internet, CORS, etc.). */
  get isNetworkError(): boolean {
    return this.status === 0;
  }
}

// ── Helpers ───────────────────────────────────────────────────────────────────

/**
 * Returns true if the error was caused by an intentional request cancellation
 * via {@link AbortController}.
 *
 * Use this to suppress error-state updates for aborted requests — cancellation
 * is expected behaviour, not an error the user needs to see.
 */
export function isCancelledError(error: unknown): boolean {
  return axios.isCancel(error);
}

// ── Axios instance ────────────────────────────────────────────────────────────

const apiClient: AxiosInstance = axios.create({
  baseURL: BASE_URL,
  // Analytics aggregations can be slow on large datasets; 20 s is generous
  // but avoids spurious timeouts on the first cold-start request.
  timeout: 20_000,
  headers: {
    'Content-Type': 'application/json',
    Accept:         'application/json',
  },
});

// ── Request interceptor: inject API key ───────────────────────────────────────

apiClient.interceptors.request.use(
  (config: InternalAxiosRequestConfig) => {
    // Always inject the API key — the server's ApiKeyAuthFilter requires it
    // on every request, including analytics reads.
    if (API_KEY) {
      config.headers['x-api-key'] = API_KEY;
    }
    return config;
  },
  (error: unknown) => Promise.reject(error)
);

// ── Response interceptor: normalise errors ────────────────────────────────────
//
// The Spring Boot backend returns errors in the shape:
//   { "error": "<code>", "message": "<human text>" }
//
// We extract both fields and wrap them in an ApiError so every catch block
// in the application works with a consistent type.

apiClient.interceptors.response.use(
  // Pass-through for successful responses.
  (response) => response,

  (error: AxiosError) => {
    // ── Server responded with a 4xx / 5xx ─────────────────────────────────
    if (error.response) {
      const { status, data } = error.response;
      const body = data as Record<string, unknown> | null;

      const message =
        (typeof body?.message === 'string' ? body.message : null) ??
        `Server returned ${status}`;

      const code =
        (typeof body?.error === 'string' ? body.error : null) ??
        'SERVER_ERROR';

      return Promise.reject(new ApiError(message, status, code));
    }

    // ── Request was made but no response received ──────────────────────────
    if (error.request) {
      // Axios uses ECONNABORTED for its own timeout and ERR_CANCELED for
      // AbortController cancellations. Re-throw cancelled requests as-is
      // so isCancelledError() works correctly upstream.
      if (axios.isCancel(error)) {
        return Promise.reject(error);
      }
      if (error.code === 'ECONNABORTED') {
        return Promise.reject(
          new ApiError(
            `Request timed out after ${apiClient.defaults.timeout! / 1000}s`,
            408,
            'TIMEOUT'
          )
        );
      }
      return Promise.reject(
        new ApiError(
          'Unable to reach the server. Check your network connection.',
          0,
          'NETWORK_ERROR'
        )
      );
    }

    // ── Something went wrong before the request was sent ──────────────────
    return Promise.reject(
      new ApiError(error.message ?? 'Unexpected error', 0, 'CLIENT_ERROR')
    );
  }
);

export { apiClient };
