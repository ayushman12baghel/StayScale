package com.stayscale.worker.consumer;

import com.stayscale.worker.model.BookingEventPayload;
import com.stayscale.worker.repository.WorkerPersistenceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Consumer Group #2 ({@code stayscale-cache-evict-group}):
 * Reacts asynchronously to inventory mutations and sellouts by evicting matching city/global
 * search keys in Redis in under 1 second.
 */
@Component
public class CacheEvictionConsumer {

    public static final String CONSUMER_GROUP = "stayscale-cache-evict-group";
    private static final Logger log = LoggerFactory.getLogger(CacheEvictionConsumer.class);

    private final WorkerPersistenceRepository repository;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    public CacheEvictionConsumer(
            WorkerPersistenceRepository repository,
            StringRedisTemplate redis,
            ObjectMapper objectMapper
    ) {
        this.repository = repository;
        this.redis = redis;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(
            topics = "${stayscale.kafka.booking-events-topic:stayscale.booking.events}",
            groupId = CONSUMER_GROUP
    )
    @Transactional
    public void onBookingEvent(String rawPayload) {
        BookingEventPayload event = objectMapper.readValue(rawPayload, BookingEventPayload.class);
        if (event.poisonSimulate() || "POISON_TEST".equals(event.eventType())) {
            return;
        }
        if (!repository.tryClaimEvent(event.eventId(), CONSUMER_GROUP, event.eventType())) {
            return;
        }

        long evicted = evictCityAndAllCaches(event.hotelCity());
        log.info("[{}] Processed {} for {} (remainingAvail={}, evictedKeys={})",
                CONSUMER_GROUP, event.eventType(), event.hotelCity(),
                event.remainingMinAvailability(), evicted);
    }

    public long evictCityAndAllCaches(String city) {
        String citySlug = (city == null || city.isBlank())
                ? "all"
                : city.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
        try {
            Set<String> keysToDelete = new HashSet<>();
            Set<String> cityKeys = redis.keys("stayscale:search:" + citySlug + ":*");
            Set<String> allKeys = redis.keys("stayscale:search:all:*");
            if (cityKeys != null) keysToDelete.addAll(cityKeys);
            if (allKeys != null) keysToDelete.addAll(allKeys);
            if (keysToDelete.isEmpty()) {
                return 0L;
            }
            Long deleted = redis.delete(keysToDelete);
            return deleted != null ? deleted : keysToDelete.size();
        } catch (DataAccessException ex) {
            log.warn("[{}] Redis unavailable during cache eviction for {}: {}",
                    CONSUMER_GROUP, city, ex.getMessage());
            return 0L;
        }
    }
}
