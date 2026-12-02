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

/**
 * Consumer Group #3 ({@code stayscale-analytics-group}):
 * Aggregates real-time booking &amp; experiment funnel counts idempotently in Redis
 * using {@code processed_events} to ignore duplicate deliveries.
 */
@Component
public class AnalyticsConsumer {

    public static final String CONSUMER_GROUP = "stayscale-analytics-group";
    private static final Logger log = LoggerFactory.getLogger(AnalyticsConsumer.class);

    private final WorkerPersistenceRepository repository;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    public AnalyticsConsumer(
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

        try {
            if ("BOOKING_CONFIRMED".equals(event.eventType())) {
                redis.opsForHash().increment("stayscale:worker:analytics", "confirmed_events", 1L);
                redis.opsForHash().increment("stayscale:worker:analytics", "gross_bookings_minor", event.totalPriceMinor());
                if (event.experimentVariant() != null) {
                    redis.opsForHash().increment("stayscale:worker:analytics",
                            "variant_" + event.experimentVariant().toLowerCase(), 1L);
                }
            } else if ("BOOKING_CANCELLED".equals(event.eventType())) {
                redis.opsForHash().increment("stayscale:worker:analytics", "cancelled_events", 1L);
            }
        } catch (DataAccessException ex) {
            log.warn("[{}] Redis unavailable while updating analytics: {}", CONSUMER_GROUP, ex.getMessage());
        }
    }
}
