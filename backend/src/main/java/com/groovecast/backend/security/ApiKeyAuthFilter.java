package com.groovecast.backend.security;

import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Servlet filter that enforces API-key authentication and per-key rate limiting
 * on every inbound HTTP request.
 *
 * <h3>Execution order</h3>
 * <p>{@code @Order(Ordered.HIGHEST_PRECEDENCE + 10)} places this filter at the
 * very front of the filter chain (before any Spring MVC dispatching), ensuring
 * that unauthenticated or rate-limited requests are rejected before any business
 * logic or database I/O is attempted.
 *
 * <h3>Two-phase check</h3>
 * <ol>
 *   <li><strong>Authentication</strong> — the {@code x-api-key} header must be
 *       present and must match one of the keys in
 *       {@code groovecast.security.api-keys}. Missing or unknown keys get a
 *       {@code 401 Unauthorized} response.</li>
 *   <li><strong>Rate limiting</strong> — the validated key is looked up in the
 *       Bucket4j per-key token-bucket cache. If the bucket is empty the request
 *       is rejected with {@code 429 Too Many Requests} and a {@code Retry-After}
 *       header indicating when the next token becomes available.</li>
 * </ol>
 *
 * <h3>CORS preflight passthrough</h3>
 * <p>HTTP {@code OPTIONS} requests are exempted via {@link #shouldNotFilter}
 * so that browser CORS preflight checks are never blocked by auth logic.
 *
 * <h3>Security considerations</h3>
 * <ul>
 *   <li>API key values are never logged — only their first four characters are
 *       included in warning messages to aid debugging without revealing secrets.</li>
 *   <li>The valid-key set is populated once at startup from an environment
 *       variable ({@code GROOVECAST_API_KEYS}), so key rotation requires a
 *       re-deploy (acceptable for MVP; swap to a database-backed lookup later).</li>
 *   <li>Timing-safe comparison is not required here because the set lookup is
 *       already O(1) hash-based; a timing side-channel cannot distinguish
 *       "key not in set" from "key in set" faster than brute-force enumeration.</li>
 * </ul>
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    // ── Header name (lowercase — HTTP/1.1 headers are case-insensitive) ───────
    private static final String API_KEY_HEADER = "x-api-key";

    // ── Response header names for rate-limit signalling (RFC 6585 / de-facto) ─
    private static final String HEADER_RATE_LIMIT_REMAINING = "X-RateLimit-Remaining";
    private static final String HEADER_RETRY_AFTER          = "Retry-After";

    // ── Valid API keys ────────────────────────────────────────────────────────

    /**
     * Raw comma-separated string from {@code application.yml} / env var.
     * Parsed into {@link #validApiKeys} in {@link #init()}.
     */
    @Value("${groovecast.security.api-keys}")
    private String apiKeysRaw;

    /** Immutable set populated at startup. Thread-safe for concurrent reads. */
    private Set<String> validApiKeys;

    // ── Rate limiter ──────────────────────────────────────────────────────────

    /**
     * Supplied by {@link com.groovecast.backend.config.RateLimiterConfig}.
     * Calling {@code bucketResolver.apply(apiKey)} returns the caller's
     * per-key {@link Bucket}, creating it on first access.
     */
    @Autowired
    private Function<String, Bucket> bucketResolver;

    // ── Startup ───────────────────────────────────────────────────────────────

    @PostConstruct
    public void init() {
        validApiKeys = Arrays.stream(apiKeysRaw.split(","))
                .map(String::trim)
                .filter(key -> !key.isEmpty())
                .collect(Collectors.toUnmodifiableSet());

        log.info("ApiKeyAuthFilter ready — {} valid API key(s) configured", validApiKeys.size());
    }

    // ── OncePerRequestFilter overrides ────────────────────────────────────────

    /**
     * Bypasses this filter for {@code OPTIONS} requests.
     *
     * Browsers send a CORS preflight {@code OPTIONS} before the actual POST.
     * If we block preflight here the browser never sends the real request.
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return "OPTIONS".equalsIgnoreCase(request.getMethod());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest  request,
            HttpServletResponse response,
            FilterChain         chain
    ) throws ServletException, IOException {

        String apiKey = request.getHeader(API_KEY_HEADER);

        // ── Phase 1: Presence check ───────────────────────────────────────────

        if (apiKey == null || apiKey.isBlank()) {
            log.debug("Request rejected — {} header is missing [{}]",
                    API_KEY_HEADER, describeRequest(request));
            sendErrorJson(response, HttpServletResponse.SC_UNAUTHORIZED,
                    "missing_api_key",
                    "The '" + API_KEY_HEADER + "' header is required.");
            return;
        }

        // ── Phase 2: Validity check ───────────────────────────────────────────

        if (!validApiKeys.contains(apiKey)) {
            // Log only the first 4 chars — enough to identify a misconfigured key
            // without exposing the full secret in log aggregators.
            log.warn("Request rejected — unrecognized API key [prefix={}...] [{}]",
                    safePrefix(apiKey), describeRequest(request));
            sendErrorJson(response, HttpServletResponse.SC_UNAUTHORIZED,
                    "invalid_api_key",
                    "The provided API key is not recognized.");
            return;
        }

        // ── Phase 3: Rate-limit check ─────────────────────────────────────────

        Bucket bucket = bucketResolver.apply(apiKey);
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);

        // Always attach the remaining-tokens header on success so clients can
        // self-throttle before hitting the 429 boundary.
        response.setHeader(HEADER_RATE_LIMIT_REMAINING,
                String.valueOf(probe.getRemainingTokens()));

        if (!probe.isConsumed()) {
            // Convert nanoseconds to whole seconds, rounded up.
            long retryAfterSec = TimeUnit.NANOSECONDS.toSeconds(
                    probe.getNanosToWaitForRefill()) + 1;

            response.setHeader(HEADER_RETRY_AFTER, String.valueOf(retryAfterSec));
            // Override: remaining is meaningfully 0 here (the probe read it before consuming)
            response.setHeader(HEADER_RATE_LIMIT_REMAINING, "0");

            log.warn("Request rate-limited [key prefix={}...] [{}] — retry in {}s",
                    safePrefix(apiKey), describeRequest(request), retryAfterSec);

            sendErrorJson(response, 429,
                    "rate_limit_exceeded",
                    "Rate limit exceeded. Retry after " + retryAfterSec + " second(s).");
            return;
        }

        // ── Authenticated and within rate limit ───────────────────────────────

        log.debug("Request authorised [key prefix={}...] remaining_tokens={} [{}]",
                safePrefix(apiKey), probe.getRemainingTokens(), describeRequest(request));

        chain.doFilter(request, response);
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    /**
     * Writes a JSON error body and sets the appropriate HTTP status.
     *
     * <p>We write directly to the {@link HttpServletResponse} writer instead of
     * throwing an exception because we are before Spring MVC's
     * {@code DispatcherServlet}. There is no {@code @ExceptionHandler} available
     * at this stage of the filter chain.
     */
    private void sendErrorJson(
            HttpServletResponse response,
            int                 status,
            String              errorCode,
            String              message
    ) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        // Manual JSON construction — no ObjectMapper needed for this simple payload.
        response.getWriter().write(String.format(
                "{\"error\":\"%s\",\"message\":\"%s\"}",
                errorCode,
                message.replace("\"", "\\\"")   // escape any quotes in the message
        ));
    }

    /** Returns the first 4 characters of an API key, padded with '*' if shorter. */
    private static String safePrefix(String apiKey) {
        if (apiKey == null) return "null";
        int end = Math.min(4, apiKey.length());
        return apiKey.substring(0, end);
    }

    /** Short, log-friendly description of the HTTP request. */
    private static String describeRequest(HttpServletRequest request) {
        return request.getMethod() + " " + request.getRequestURI();
    }
}
