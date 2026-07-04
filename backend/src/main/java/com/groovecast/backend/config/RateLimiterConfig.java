package com.groovecast.backend.config;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Bucket4j rate-limiting configuration.
 *
 * <h3>Algorithm: token bucket</h3>
 * <p>Each API key gets its own independent {@link Bucket}. The bucket holds up
 * to {@code requests-per-minute} tokens and refills them continuously (greedy
 * refill) at {@code requests-per-minute / 60} tokens per second. A new bucket
 * starts with {@code burst-capacity} tokens so that a freshly-registered key
 * cannot immediately fire a full minute's worth of requests.
 *
 * <pre>
 * Example with defaults (RPM = 60, burst = 20):
 *
 *   t=0s   → new bucket created with 20 tokens
 *   t=0s   → client fires 20 requests → 0 tokens remaining
 *   t=1s   → +1 token refilled → 1 available
 *   t=60s  → bucket fully refilled → 60 tokens
 *   t=60s  → client may send up to 60 requests before being throttled again
 * </pre>
 *
 * <h3>Storage</h3>
 * <p>Buckets are held in a {@link ConcurrentHashMap} keyed by API key string.
 * {@link ConcurrentHashMap#computeIfAbsent} provides lock-free reads and
 * lock-per-segment writes, so concurrent ingest requests for the same key
 * do not contend. This is intentionally in-process (no Redis / Hazelcast)
 * which is sufficient for a single-instance Koyeb deployment. Switching to
 * distributed state later only requires swapping the {@link Bucket} creation
 * inside {@link #bucketResolver} to use a Bucket4j {@code ProxyManager}.
 *
 * <h3>Thread safety</h3>
 * <p>{@link Bucket#tryConsumeAndReturnRemaining(long)} uses compare-and-swap
 * internally and is fully thread-safe. Multiple concurrent requests for the
 * same API key correctly decrement from the shared token count.
 */
@Slf4j
@Configuration
public class RateLimiterConfig {

    @Value("${groovecast.rate-limit.requests-per-minute:60}")
    private int requestsPerMinute;

    @Value("${groovecast.rate-limit.burst-capacity:20}")
    private int burstCapacity;

    /**
     * Per-API-key bucket cache.
     *
     * Private to this class — consumers receive the {@link #bucketResolver}
     * function rather than the map directly, so the eviction/storage strategy
     * can change without touching callers.
     */
    private final Map<String, Bucket> bucketCache = new ConcurrentHashMap<>();

    /**
     * Returns a {@link Function} that maps an API key to its rate-limit {@link Bucket}.
     *
     * <p>Calling {@code bucketResolver.apply(apiKey)} is idempotent: the same
     * {@link Bucket} instance is returned for repeated calls with the same key,
     * ensuring token state accumulates correctly across requests.
     *
     * <p>Usage in {@code ApiKeyAuthFilter}:
     * <pre>{@code
     * Bucket bucket = bucketResolver.apply(apiKey);
     * ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
     * if (!probe.isConsumed()) { // → 429 Too Many Requests }
     * }</pre>
     *
     * @return a thread-safe function from API key string to its Bucket
     */
    @Bean
    public Function<String, Bucket> bucketResolver() {
        // Build the bandwidth limit once — shared across all bucket instances
        // so all API keys enforce identical rate limits.
        Bandwidth limit = Bandwidth.builder()
                .capacity(requestsPerMinute)
                // Greedy refill: tokens are added continuously (every second),
                // NOT all at once at the minute boundary. This smooths traffic
                // and prevents a "thundering herd" at refill time.
                .refillGreedy(requestsPerMinute, Duration.ofMinutes(1))
                // New buckets start with burstCapacity tokens, not a full bucket.
                // Clients earn their full quota gradually, limiting cold-start bursts.
                .initialTokens(burstCapacity)
                .build();

        log.info(
                "Rate limiter configured: {} req/min per API key, burst={} initial tokens",
                requestsPerMinute, burstCapacity
        );

        return apiKey -> bucketCache.computeIfAbsent(
                apiKey,
                key -> Bucket.builder().addLimit(limit).build()
        );
    }
}
