6package com.stayscale.core.cache;

import com.stayscale.core.dto.HotelSearchCriteria;
import com.stayscale.core.dto.PagedSearchResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * Fault-tolerant Redis Cache-Aside manager for hotel search responses.
 *
 * <p>Applies randomized TTL jitter (default 45–60s) to prevent synchronized cache stampedes,
 * and gracefully falls back to PostgreSQL ({@code X-Cache-Status: BYPASS}) whenever Redis
 * is stopped or unreachable.
 */
@Service
public class SearchCacheService {

    private static final Logger log = LoggerFactory.getLogger(SearchCacheService.class);
    private static final String KEY_PREFIX = "stayscale:search:";

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final long minTtlSeconds;
    private final long maxTtlSeconds;

    public SearchCacheService(
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            @Value("${stayscale.cache.search-ttl-min-seconds:45}") long minTtlSeconds,
            @Value("${stayscale.cache.search-ttl-max-seconds:60}") long maxTtlSeconds
    ) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.minTtlSeconds = Math.max(5L, minTtlSeconds);
        this.maxTtlSeconds = Math.max(this.minTtlSeconds, maxTtlSeconds);
    }

    /** Produces a normalized Redis key scoped by all search dimensions and A/B ranking variant. */
    public String buildSearchKey(HotelSearchCriteria c) {
        String citySlug = (c.city() == null || c.city().isBlank())
                ? "all"
                : c.city().trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
        List<String> sortedAmenities = c.amenities() == null ? List.of() :
                c.amenities().stream().map(s -> s.trim().toLowerCase(Locale.ROOT)).sorted().toList();

        String rawSignature = String.join("|",
                citySlug,
                c.query() == null ? "" : c.query().trim().toLowerCase(Locale.ROOT),
                String.valueOf(c.checkIn()),
                String.valueOf(c.checkOut()),
                String.valueOf(c.guests()),
                String.valueOf(c.rooms()),
                String.valueOf(c.maxPriceMinor()),
                String.valueOf(c.minRating()),
                String.valueOf(c.minStars()),
                String.join(",", sortedAmenities),
                c.sort() == null ? "recommended" : c.sort().trim().toLowerCase(Locale.ROOT),
                String.valueOf(c.page()),
                String.valueOf(c.size()),
                c.experimentVariant().name()
        );
        return KEY_PREFIX + citySlug + ":" + shortSha256(rawSignature);
    }

    public CacheLookup get(String key) {
        long startNanos = System.nanoTime();
        try {
            String rawJson = redis.opsForValue().get(key);
            if (rawJson == null || rawJson.isBlank()) {
                return CacheLookup.miss();
            }
            Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
            long ttlSec = (ttl != null && ttl > 0) ? ttl : 0L;
            PagedSearchResponse cached = objectMapper.readValue(rawJson, PagedSearchResponse.class);
            long elapsedMs = Math.max(1L, (System.nanoTime() - startNanos) / 1_000_000L);
            return CacheLookup.hit(cached, ttlSec, elapsedMs);
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable during search cache lookup ({}): {}", key, ex.getMessage());
            return CacheLookup.bypass();
        } catch (Exception ex) {
            log.warn("Corrupt search cache entry for key {}, evicting: {}", key, ex.getMessage());
            deleteQuietly(key);
            return CacheLookup.miss();
        }
    }

    /** Stores search result with randomized TTL jitter (`[minTtlSeconds, maxTtlSeconds]`) and returns applied TTL. */
    public long put(String key, PagedSearchResponse response) {
        long jitterTtl = minTtlSeconds == maxTtlSeconds
                ? minTtlSeconds
                : ThreadLocalRandom.current().nextLong(minTtlSeconds, maxTtlSeconds + 1);
        try {
            String json = objectMapper.writeValueAsString(response);
            redis.opsForValue().set(key, json, Duration.ofSeconds(jitterTtl));
            return jitterTtl;
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable during search cache write ({}): {}", key, ex.getMessage());
            return 0L;
        }
    }

    /** Evicts cached search entries when room availability changes so sold-out stays disappear promptly. */
    public long evictAllSearchCache() {
        try {
            Set<String> keys = redis.keys(KEY_PREFIX + "*");
            if (keys == null || keys.isEmpty()) {
                return 0L;
            }
            Long deleted = redis.delete(keys);
            return deleted != null ? deleted : keys.size();
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable while flushing search cache: {}", ex.getMessage());
            return 0L;
        }
    }

    public CacheInspection inspect() {
        long pingStart = System.nanoTime();
        try {
            String pong = redis.execute((RedisConnection conn) -> conn.ping());
            long pingMs = Math.max(1L, (System.nanoTime() - pingStart) / 1_000_000L);
            boolean connected = pong != null && "PONG".equalsIgnoreCase(pong);

            Set<String> keys = redis.keys(KEY_PREFIX + "*");
            int count = keys != null ? keys.size() : 0;
            List<CacheKeyEntry> samples = new ArrayList<>();
            if (keys != null) {
                for (String key : keys) {
                    if (samples.size() >= 8) break;
                    Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
                    samples.add(new CacheKeyEntry(key, ttl != null ? ttl : -1L));
                }
            }
            return new CacheInspection(connected, pingMs, count, minTtlSeconds, maxTtlSeconds, samples);
        } catch (DataAccessException ex) {
            return new CacheInspection(false, 0L, 0, minTtlSeconds, maxTtlSeconds, List.of());
        }
    }

    private void deleteQuietly(String key) {
        try {
            redis.delete(key);
        } catch (DataAccessException ignored) {
        }
    }

    private String shortSha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (Exception ex) {
            return Integer.toHexString(input.hashCode());
        }
    }

    public record CacheLookup(
            boolean hit,
            boolean bypassed,
            Optional<PagedSearchResponse> payload,
            long remainingTtlSeconds,
            long lookupMs
    ) {
        static CacheLookup hit(PagedSearchResponse payload, long ttlSec, long lookupMs) {
            return new CacheLookup(true, false, Optional.of(payload), ttlSec, lookupMs);
        }

        static CacheLookup miss() {
            return new CacheLookup(false, false, Optional.empty(), 0L, 0L);
        }

        static CacheLookup bypass() {
            return new CacheLookup(false, true, Optional.empty(), 0L, 0L);
        }
    }

    public record CacheKeyEntry(String key, long ttlSeconds) {}

    public record CacheInspection(
            boolean redisConnected,
            long pingLatencyMs,
            int activeKeyCount,
            long ttlMinSeconds,
            long ttlMaxSeconds,
            List<CacheKeyEntry> sampleKeys
    ) {}
}
