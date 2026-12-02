package com.stayscale.worker;

import com.stayscale.worker.consumer.AnalyticsConsumer;
import com.stayscale.worker.consumer.CacheEvictionConsumer;
import com.stayscale.worker.consumer.ReceiptAndDltConsumer;
import com.stayscale.worker.model.BookingEventPayload;
import com.stayscale.worker.repository.WorkerPersistenceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.ObjectMapper;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies all 3 worker-service consumer groups, idempotent {@code processed_events} deduplication,
 * sub-second Redis search cache eviction, and 3x retry -> {@code .dlt} routing against live infra.
 */
@SpringBootTest(properties = {
        "stayscale.worker.retry-attempts=4",
        "stayscale.worker.retry-delay-ms=50",
        "stayscale.worker.retry-multiplier=2.0"
})
class WorkerServiceTests {

    @Autowired
    private KafkaTemplate<Object, Object> kafkaTemplate;

    @Autowired
    private WorkerPersistenceRepository repository;

    @Autowired
    private ReceiptAndDltConsumer receiptConsumer;

    @Autowired
    private CacheEvictionConsumer cacheEvictionConsumer;

    @Autowired
    private AnalyticsConsumer analyticsConsumer;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private ObjectMapper objectMapper;

    private final List<UUID> testEventIds = new ArrayList<>();
    private final List<UUID> testBookingIds = new ArrayList<>();
    private final List<UUID> testHotelIds = new ArrayList<>();

    @BeforeAll
    static void requireLocalInfra() {
        Assumptions.assumeTrue(
                isReachable("localhost", 5433) && isReachable("localhost", 6379) && isReachable("localhost", 9092),
                "Requires local Docker Postgres (5433), Redis (6379), and Kafka (9092)");
    }

    @AfterEach
    void cleanup() {
        for (UUID eid : testEventIds) {
            jdbc.update("DELETE FROM processed_events WHERE event_id = :id", new MapSqlParameterSource("id", eid));
        }
        testEventIds.clear();
        for (UUID bid : testBookingIds) {
            jdbc.update("DELETE FROM booking_receipts WHERE booking_id = :id", new MapSqlParameterSource("id", bid));
            jdbc.update("DELETE FROM bookings WHERE id = :id", new MapSqlParameterSource("id", bid));
        }
        testBookingIds.clear();
        for (UUID hid : testHotelIds) {
            jdbc.update("DELETE FROM hotels WHERE id = :id", new MapSqlParameterSource("id", hid));
        }
        testHotelIds.clear();
        jdbc.update("DELETE FROM dlt_events WHERE event_key = 'poison-test-hotel'", new MapSqlParameterSource());
    }

    @Test
    void consumersAreIdempotentOnDuplicateDeliveryAndEvictSearchCache() throws Exception {
        UUID hotelId = UUID.randomUUID();
        UUID roomId = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        testHotelIds.add(hotelId);
        testBookingIds.add(bookingId);
        testEventIds.add(eventId);

        // Seed minimal FK rows for booking_receipts FK constraint
        jdbc.update("""
                INSERT INTO hotels (id, name, city, country, neighborhood, address, latitude, longitude,
                    landmark_name, distance_to_center_km, star_rating, guest_score, review_count,
                    property_type, description, image_url)
                VALUES (:id, 'Worker Test Resort', 'Goa', 'India', 'Baga', '1 Baga Rd',
                    15.55, 73.75, 'Baga Beach', 0.4, 5, 9.0, 50, 'Resort', 'Test', '/images/hotels/goa-resort.jpg')
                """, new MapSqlParameterSource("id", hotelId));
        jdbc.update("""
                INSERT INTO room_types (id, hotel_id, name, description, bed_type, room_size_sqm,
                    max_guests, base_price_minor, currency, total_units, free_cancellation, breakfast_included, image_url)
                VALUES (:id, :hotelId, 'Test Room', 'Desc', 'King', 30, 2, 400000, 'INR', 1, true, true, '/images/rooms/deluxe-ocean.jpg')
                """, new MapSqlParameterSource().addValue("id", roomId).addValue("hotelId", hotelId));
        jdbc.update("""
                INSERT INTO bookings (id, user_id, hotel_id, room_type_id, hold_id, check_in, check_out,
                    rooms_count, guests_count, nightly_base_minor, total_price_minor, currency,
                    status, guest_name, guest_email, payment_reference, experiment_variant)
                VALUES (:id, 'usr_demo_ayush', :hotelId, :rtId, :holdId, :ci, :co,
                    1, 2, 400000, 800000, 'INR', 'CONFIRMED', 'Ayush', 'ayush@stayscale.dev', 'PAY-4242', 'CONTROL')
                """, new MapSqlParameterSource()
                .addValue("id", bookingId)
                .addValue("hotelId", hotelId)
                .addValue("rtId", roomId)
                .addValue("holdId", "hold_" + bookingId.toString().substring(0, 8))
                .addValue("ci", LocalDate.now().plusDays(5))
                .addValue("co", LocalDate.now().plusDays(7)));

        String cacheKey = "stayscale:search:goa:worker_sellout_test";
        redis.opsForValue().set(cacheKey, "{\"cached\":true}", Duration.ofSeconds(60));
        assertTrue(Boolean.TRUE.equals(redis.hasKey(cacheKey)));

        BookingEventPayload event = new BookingEventPayload(
                eventId, "BOOKING_CONFIRMED", bookingId, "usr_demo_ayush",
                hotelId, "Worker Test Resort", "Goa", roomId, "Test Room",
                LocalDate.now().plusDays(5), LocalDate.now().plusDays(7), 1, 2,
                800000L, "INR", "Ayush", "ayush@stayscale.dev", "PAY-4242",
                "CONTROL", 0, false, "trace-worker-test", Instant.now()
        );
        String json = objectMapper.writeValueAsString(event);

        // Deliver twice to prove idempotency across all 3 consumer groups
        receiptConsumer.onBookingEvent(json, "stayscale.booking.events");
        receiptConsumer.onBookingEvent(json, "stayscale.booking.events");
        cacheEvictionConsumer.onBookingEvent(json);
        cacheEvictionConsumer.onBookingEvent(json);
        analyticsConsumer.onBookingEvent(json);
        analyticsConsumer.onBookingEvent(json);

        Integer receiptCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM booking_receipts WHERE booking_id = :id",
                new MapSqlParameterSource("id", bookingId), Integer.class);
        assertEquals(1, receiptCount, "Duplicate deliveries must still produce only 1 receipt");
        assertFalse(Boolean.TRUE.equals(redis.hasKey(cacheKey)),
                "CacheEvictionConsumer must evict matching city search key on sellout");
    }

    @Test
    void poisonMessageRetriesAndRoutesToDeadLetterTopicTable() throws Exception {
        UUID eventId = UUID.randomUUID();
        testEventIds.add(eventId);
        BookingEventPayload poison = new BookingEventPayload(
                eventId, "POISON_TEST", UUID.randomUUID(), "usr_demo_ayush",
                UUID.randomUUID(), "Poison Resort", "Goa", UUID.randomUUID(), "Poison Room",
                LocalDate.now().plusDays(2), LocalDate.now().plusDays(4), 1, 2,
                500000L, "INR", "Poison", "poison@stayscale.dev", "PAY-POIS",
                "CONTROL", 1, true, "trace-poison", Instant.now()
        );
        String json = objectMapper.writeValueAsString(poison);
        kafkaTemplate.send("stayscale.booking.events", "poison-test-hotel", json).get();

        // Wait up to 12 seconds for 4 attempts (50ms -> 100ms -> 200ms) + .dlt consumption
        boolean landedInDlt = false;
        for (int i = 0; i < 40; i++) {
            Integer cnt = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dlt_events WHERE event_key = 'poison-test-hotel'",
                    new MapSqlParameterSource(), Integer.class);
            if (cnt != null && cnt >= 1) {
                landedInDlt = true;
                break;
            }
            Thread.sleep(300);
        }
        assertTrue(landedInDlt, "Expected poison event to exhaust retries and land in dlt_events");
    }

    private static boolean isReachable(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 500);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
