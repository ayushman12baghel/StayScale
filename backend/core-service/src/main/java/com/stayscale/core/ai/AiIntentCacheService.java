package com.stayscale.core.ai;

import com.stayscale.core.dto.ai.ParsedSearchFilters;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Tier 1 Redis Intent Cache for AI-parsed natural language search parameters.
 *
 * <p>Scoped by today's ISO date so relative date phrases like "this weekend" or "tomorrow"
 * naturally roll over on day boundaries while repeat queries avoid redundant LLM calls.
 */
@Service
public class AiIntentCacheService {

    private static final Logger log = LoggerFactory.getLogger(AiIntentCacheService.class);
    private static final String KEY_PREFIX = "stayscale:ai:intent:";

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final long ttlSeconds;

    public AiIntentCacheService(
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            @Value("${stayscale.ai.intent-cache-ttl-seconds:1800}") long ttlSeconds
    ) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.ttlSeconds = Math.max(60L, ttlSeconds);
    }

    public String buildKey(String normalizedQuery, LocalDate today) {
        String sig = today + "|" + normalizedQuery.toLowerCase(Locale.ROOT);
        return KEY_PREFIX + today + ":" + shortSha256(sig);
    }

    public Optional<CachedIntent> get(String normalizedQuery, LocalDate today) {
        String key = buildKey(normalizedQuery, today);
        try {
            String raw = redis.opsForValue().get(key);
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(raw, CachedIntent.class));
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable during AI intent lookup ({}): {}", key, ex.getMessage());
            return Optional.empty();
        } catch (Exception ex) {
            deleteQuietly(key);
            return Optional.empty();
        }
    }

    public void put(String normalizedQuery, LocalDate today, CachedIntent entry) {
        String key = buildKey(normalizedQuery, today);
        try {
            String json = objectMapper.writeValueAsString(entry);
            redis.opsForValue().set(key, json, Duration.ofSeconds(ttlSeconds));
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable during AI intent cache write ({}): {}", key, ex.getMessage());
        }
    }

    public int countActiveKeys() {
        try {
            Set<String> keys = redis.keys(KEY_PREFIX + "*");
            return keys != null ? keys.size() : 0;
        } catch (DataAccessException ex) {
            return 0;
        }
    }

    public long flushAll() {
        try {
            Set<String> keys = redis.keys(KEY_PREFIX + "*");
            if (keys == null || keys.isEmpty()) {
                return 0L;
            }
            Long deleted = redis.delete(keys);
            return deleted != null ? deleted : keys.size();
        } catch (DataAccessException ex) {
            return 0L;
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
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8))).substring(0, 16);
        } catch (Exception ex) {
            return Integer.toHexString(input.hashCode());
        }
    }

    public record CachedIntent(
            ParsedSearchFilters filters,
            String originProvider,
            String originModel
    ) {}
}
