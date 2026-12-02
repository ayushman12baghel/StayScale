package com.stayscale.core;

import com.stayscale.core.dto.BookingResponse;
import com.stayscale.core.dto.ConfirmBookingRequest;
import com.stayscale.core.dto.CreateHoldRequest;
import com.stayscale.core.dto.HoldResponse;
import com.stayscale.core.outbox.OutboxRelayScheduler;
import com.stayscale.core.outbox.OutboxRepository;
import com.stayscale.core.service.BookingService;
import com.stayscale.core.service.HotelCatalogService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Live Part 4 Transactional Outbox &amp; Kafka Relay integration check against Postgres (5433),
 * Redis (6379), and Apache Kafka KRaft (9092).
 */
@SpringBootTest(properties = "stayscale.outbox.relay-enabled=true")
class Part4IntegrationTest {

    @Autowired
    private BookingService bookingService;

    @Autowired
    private HotelCatalogService catalogService;

    @Autowired
    private OutboxRepository outboxRepository;

    @Autowired
    private OutboxRelayScheduler outboxRelayScheduler;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    private final List<UUID> createdBookingIds = new ArrayList<>();
    private final List<String> createdIdemKeys = new ArrayList<>();
    private final List<UUID> createdOutboxIds = new ArrayList<>();

    @BeforeAll
    static void requireLocalInfra() {
        Assumptions.assumeTrue(
                isReachable("localhost", 5433) && isReachable("localhost", 6379) && isReachable("localhost", 9092),
                "Requires local Docker Postgres (5433), Redis (6379), and Kafka (9092)");
    }

    @AfterEach
    void cleanup() {
        for (UUID id : createdOutboxIds) {
            jdbc.update("DELETE FROM outbox_events WHERE id = :id", new MapSqlParameterSource("id", id));
        }
        createdOutboxIds.clear();
        for (UUID bookingId : createdBookingIds) {
            jdbc.update("DELETE FROM booking_receipts WHERE booking_id = :id", new MapSqlParameterSource("id", bookingId));
            jdbc.update("DELETE FROM bookings WHERE id = :id", new MapSqlParameterSource("id", bookingId));
        }
        createdBookingIds.clear();
        for (String key : createdIdemKeys) {
            jdbc.update("DELETE FROM idempotency_keys WHERE idempotency_key = :k",
                    new MapSqlParameterSource("k", key));
        }
        createdIdemKeys.clear();
    }

    @Test
    void bookingAndCancelPersistAtomicOutboxEventsAndRelayDrainsThemToKafka() {
        LocalDate checkIn = LocalDate.now().plusDays(11);
        LocalDate checkOut = checkIn.plusDays(2);
        String userId = "usr_demo_ayush";

        var hotel = catalogService.searchHotels("Goa", null, checkIn, checkOut, 2, 1,
                null, null, null, List.of(), "price_asc", 0, 1, userId).items().getFirst();
        var room = catalogService.getHotelDetail(hotel.id(), checkIn, checkOut, 2, 1).roomTypes().stream()
                .filter(r -> r.availableRooms() >= 1)
                .findFirst()
                .orElseThrow();

        String holdKey = "p4-hold-" + UUID.randomUUID();
        String confirmKey = "p4-confirm-" + UUID.randomUUID();
        String cancelKey = "p4-cancel-" + UUID.randomUUID();
        createdIdemKeys.addAll(List.of(holdKey, confirmKey, cancelKey));

        HoldResponse hold = bookingService.createHold(
                holdKey, userId, new CreateHoldRequest(room.id(), checkIn, checkOut, 1, 2)
        ).body();
        BookingResponse confirmed = bookingService.confirmBooking(
                confirmKey, userId, new ConfirmBookingRequest(hold.holdId(), "Ayush", "ayush@stayscale.dev", "tok_4242")
        ).body();
        createdBookingIds.add(confirmed.id());

        List<UUID> confirmEvents = jdbc.query("""
                SELECT id FROM outbox_events
                WHERE aggregate_id = :hotelId AND event_type = 'BOOKING_CONFIRMED'
                ORDER BY created_at DESC LIMIT 1
                """, new MapSqlParameterSource("hotelId", hotel.id().toString()),
                (rs, rn) -> rs.getObject("id", UUID.class));
        assertFalse(confirmEvents.isEmpty(), "confirmBooking must write BOOKING_CONFIRMED to outbox_events");
        createdOutboxIds.addAll(confirmEvents);

        outboxRelayScheduler.pollAndPublishBatch();
        Boolean publishedConfirm = jdbc.queryForObject(
                "SELECT published FROM outbox_events WHERE id = :id",
                new MapSqlParameterSource("id", confirmEvents.getFirst()),
                Boolean.class
        );
        assertEquals(Boolean.TRUE, publishedConfirm, "Outbox relay must publish BOOKING_CONFIRMED to Kafka");

        // Now cancel and verify BOOKING_CANCELLED also drains cleanly
        bookingService.cancelBooking(cancelKey, userId, confirmed.id());
        List<UUID> cancelEvents = jdbc.query("""
                SELECT id FROM outbox_events
                WHERE aggregate_id = :hotelId AND event_type = 'BOOKING_CANCELLED'
                ORDER BY created_at DESC LIMIT 1
                """, new MapSqlParameterSource("hotelId", hotel.id().toString()),
                (rs, rn) -> rs.getObject("id", UUID.class));
        assertFalse(cancelEvents.isEmpty(), "cancelBooking must write BOOKING_CANCELLED to outbox_events");
        createdOutboxIds.addAll(cancelEvents);

        outboxRelayScheduler.pollAndPublishBatch();
        assertEquals(0L, outboxRepository.getStats().pendingCount(), "All outbox events should drain cleanly");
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
