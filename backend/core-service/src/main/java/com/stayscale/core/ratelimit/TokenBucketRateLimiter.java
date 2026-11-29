package com.stayscale.core.ratelimit;

import com.stayscale.core.exception.RateLimitExceededException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Atomic Redis-backed Token Bucket rate limiter using a single Lua round-trip.
 *
 * <p>Protects search and booking mutation endpoints from abusive bursts while failing open
 * if Redis is temporarily unavailable so traveler search keeps serving from PostgreSQL.
 */
@Service
public class TokenBucketRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(TokenBucketRateLimiter.class);
    private static final String KEY_PREFIX = "stayscale:rl:";

    private static final String TOKEN_BUCKET_LUA = """
            local key = KEYS[1]
            local capacity = tonumber(ARGV[1])
            local refillRate = tonumber(ARGV[2])
            local nowMs = tonumber(ARGV[3])
            local ttlMs = tonumber(ARGV[4])

            local data = redis.call('HMGET', key, 'tokens', 'ts')
            local tokens = tonumber(data[1])
            local lastTs = tonumber(data[2])

            if tokens == nil or lastTs == nil then
                tokens = capacity
                lastTs = nowMs
            else
                local elapsedSec = math.max(0, (nowMs - lastTs) / 1000.0)
                tokens = math.min(capacity, tokens + (elapsedSec * refillRate))
                lastTs = nowMs
            end

            local allowed = 0
            local retryAfterSec = 0
            if tokens >= 1.0 then
                tokens = tokens - 1.0
                allowed = 1
            else
                retryAfterSec = math.ceil((1.0 - tokens) / math.max(0.001, refillRate))
            end

            redis.call('HMSET', key, 'tokens', string.format('%.4f', tokens), 'ts', tostring(lastTs))
            redis.call('PEXPIRE', key, ttlMs)
            return {allowed, math.floor(tokens), retryAfterSec}
            """;

    private final StringRedisTemplate redis;
    private final DefaultRedisScript<List> tokenBucketScript;
    private final int searchCapacity;
    private final double searchRefillPerSec;
    private final int bookingCapacity;
    private final double bookingRefillPerSec;

    public TokenBucketRateLimiter(
            StringRedisTemplate redis,
            @Value("${stayscale.ratelimit.search-capacity:20}") int searchCapacity,
            @Value("${stayscale.ratelimit.search-refill-per-sec:2.0}") double searchRefillPerSec,
            @Value("${stayscale.ratelimit.booking-capacity:12}") int bookingCapacity,
            @Value("${stayscale.ratelimit.booking-refill-per-sec:1.0}") double bookingRefillPerSec
    ) {
        this.redis = redis;
        this.searchCapacity = Math.max(1, searchCapacity);
        this.searchRefillPerSec = Math.max(0.1, searchRefillPerSec);
        this.bookingCapacity = Math.max(1, bookingCapacity);
        this.bookingRefillPerSec = Math.max(0.1, bookingRefillPerSec);
        this.tokenBucketScript = new DefaultRedisScript<>(TOKEN_BUCKET_LUA, List.class);
    }

    public RateLimitDecision consumeOrThrow(String bucketName, String subjectKey) {
        RateLimitDecision decision = consume(bucketName, subjectKey);
        if (!decision.allowed()) {
            throw new RateLimitExceededException(
                    String.format("Too many %s requests. Please wait %ds for your token bucket to refill.",
                            bucketName, decision.retryAfterSeconds()),
                    decision.retryAfterSeconds(),
                    decision.limit(),
                    decision.remaining()
            );
        }
        return decision;
    }

    public RateLimitDecision consume(String bucketName, String subjectKey) {
        BucketConfig cfg = configFor(bucketName);
        String key = buildKey(bucketName, subjectKey);
        long nowMs = System.currentTimeMillis();
        long ttlMs = Math.max(60_000L, (long) Math.ceil((cfg.capacity() / cfg.refillPerSec()) * 2_000.0));

        try {
            @SuppressWarnings("unchecked")
            List<Number> result = redis.execute(
                    tokenBucketScript,
                    Collections.singletonList(key),
                    String.valueOf(cfg.capacity()),
                    String.valueOf(cfg.refillPerSec()),
                    String.valueOf(nowMs),
                    String.valueOf(ttlMs)
            );
            if (result == null || result.size() < 3) {
                return RateLimitDecision.bypass(cfg.capacity(), cfg.refillPerSec());
            }
            boolean allowed = result.get(0).longValue() == 1L;
            int remaining = Math.max(0, result.get(1).intValue());
            long retryAfter = Math.max(0L, result.get(2).longValue());
            return new RateLimitDecision(allowed, cfg.capacity(), remaining, retryAfter, cfg.refillPerSec(), false);
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable during rate limit check for {}: {}", key, ex.getMessage());
            return RateLimitDecision.bypass(cfg.capacity(), cfg.refillPerSec());
        }
    }

    /** Non-consuming inspection of current bucket tokens for System Lab UI telemetry. */
    public RateLimitStatus inspect(String bucketName, String subjectKey) {
        BucketConfig cfg = configFor(bucketName);
        String key = buildKey(bucketName, subjectKey);
        try {
            Map<Object, Object> fields = redis.opsForHash().entries(key);
            if (fields == null || fields.isEmpty()) {
                return new RateLimitStatus(bucketName, cfg.capacity(), cfg.capacity(), cfg.refillPerSec(), false);
            }
            double storedTokens = Double.parseDouble(String.valueOf(fields.getOrDefault("tokens", cfg.capacity())));
            long lastTs = Long.parseLong(String.valueOf(fields.getOrDefault("ts", System.currentTimeMillis())));
            double elapsedSec = Math.max(0.0, (System.currentTimeMillis() - lastTs) / 1000.0);
            int available = (int) Math.floor(Math.min(cfg.capacity(), storedTokens + elapsedSec * cfg.refillPerSec()));
            return new RateLimitStatus(bucketName, cfg.capacity(), Math.max(0, available), cfg.refillPerSec(), false);
        } catch (DataAccessException ex) {
            return new RateLimitStatus(bucketName, cfg.capacity(), cfg.capacity(), cfg.refillPerSec(), true);
        }
    }

    private BucketConfig configFor(String bucketName) {
        if ("booking".equalsIgnoreCase(bucketName)) {
            return new BucketConfig(bookingCapacity, bookingRefillPerSec);
        }
        return new BucketConfig(searchCapacity, searchRefillPerSec);
    }

    private String buildKey(String bucketName, String subjectKey) {
        String safeSubject = (subjectKey == null || subjectKey.isBlank())
                ? "guest-demo"
                : subjectKey.trim().replaceAll("[^a-zA-Z0-9_.:-]", "_");
        return KEY_PREFIX + bucketName.toLowerCase() + ":" + safeSubject;
    }

    private record BucketConfig(int capacity, double refillPerSec) {}

    public record RateLimitDecision(
            boolean allowed,
            int limit,
            int remaining,
            long retryAfterSeconds,
            double refillPerSec,
            boolean bypassed
    ) {
        static RateLimitDecision bypass(int capacity, double refillPerSec) {
            return new RateLimitDecision(true, capacity, capacity, 0L, refillPerSec, true);
        }
    }

    public record RateLimitStatus(
            String bucket,
            int limit,
            int remaining,
            double refillPerSec,
            boolean bypassed
    ) {}
}
