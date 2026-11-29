package com.stayscale.core;

import com.stayscale.core.cache.SearchCacheService;
import com.stayscale.core.dto.BookingResponse;
import com.stayscale.core.dto.ConfirmBookingRequest;
import com.stayscale.core.dto.CreateHoldRequest;
import com.stayscale.core.dto.HoldResponse;
import com.stayscale.core.dto.PagedSearchResponse;
import com.stayscale.core.dto.auth.LoginRequest;
import com.stayscale.core.dto.auth.RegisterRequest;
import com.stayscale.core.exception.ForbiddenOperationException;
import com.stayscale.core.exception.InventoryConflictException;
import com.stayscale.core.exception.RateLimitExceededException;
import com.stayscale.core.exception.UnauthorizedException;
import com.stayscale.core.experiment.ExperimentService;
import com.stayscale.core.experiment.ExperimentVariant;
import com.stayscale.core.ratelimit.TokenBucketRateLimiter;
import com.stayscale.core.service.AuthService;
import com.stayscale.core.service.BookingService;
import com.stayscale.core.service.HotelCatalogService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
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
 * Live PostgreSQL (5433) + Redis (6379) integration suite verifying Part 3 features:
 * Auth/JWT registration &amp; login, hold/booking ownership isolation, Redis search cache-aside
 * MISS -> HIT with TTL jitter, Lua Token Bucket 429 enforcement, and Murmur3 A/B ranking.
 */
@SpringBootTest
class Part3IntegrationTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private HotelCatalogService catalogService;

    @Autowired
    private SearchCacheService searchCacheService;

    @Autowired
    private TokenBucketRateLimiter rateLimiter;

    @Autowired
    private BookingService bookingService;

    @Autowired
    private ExperimentService experimentService;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private StringRedisTemplate redis;

    private final List<String> createdUserIds = new ArrayList<>();
    private final List<String> createdIdemKeys = new ArrayList<>();
    private final List<UUID> createdBookingIds = new ArrayList<>();

    @BeforeAll
    static void requireLocalInfra() {
        Assumptions.assumeTrue(isReachable("localhost", 5433) && isReachable("localhost", 6379),
                "Requires local Docker Postgres (5433) and Redis (6379)");
    }

    @AfterEach
    void cleanup() {
        for (UUID bookingId : createdBookingIds) {
            jdbc.update("DELETE FROM bookings WHERE id = :id", new MapSqlParameterSource("id", bookingId));
        }
        createdBookingIds.clear();
        for (String key : createdIdemKeys) {
            jdbc.update("DELETE FROM idempotency_keys WHERE idempotency_key = :k",
                    new MapSqlParameterSource("k", key));
        }
        createdIdemKeys.clear();
        for (String uid : createdUserIds) {
            jdbc.update("DELETE FROM users WHERE id = :id", new MapSqlParameterSource("id", uid));
            redis.delete("stayscale:rl:search:" + uid);
            redis.delete("stayscale:rl:booking:" + uid);
        }
        createdUserIds.clear();
    }

    @Test
    void registersLogsInAndEnforcesDuplicateEmailAndWrongPassword() {
        String email = "traveler-" + UUID.randomUUID().toString().substring(0, 8) + "@stayscale.dev";
        var registered = authService.register(new RegisterRequest("Test Traveler", email, "pass1234"));
        createdUserIds.add(registered.user().id());

        assertNotNull(registered.token());
        assertEquals(email, registered.user().email());

        // Duplicate email must throw 409 Conflict
        assertThrows(InventoryConflictException.class, () ->
                authService.register(new RegisterRequest("Dup User", email, "pass1234")));

        // Wrong password must throw 401 Unauthorized
        assertThrows(UnauthorizedException.class, () ->
                authService.login(new LoginRequest(email, "wrongpass")));

        // Valid login succeeds with same user ID
        var loggedIn = authService.login(new LoginRequest(email, "pass1234"));
        assertEquals(registered.user().id(), loggedIn.user().id());
    }

    @Test
    void searchCacheAsideMissThenHitWithJitteredTtl() {
        searchCacheService.evictAllSearchCache();

        LocalDate checkIn = LocalDate.now().plusDays(4);
        LocalDate checkOut = checkIn.plusDays(2);
        String subject = "cache-test-" + UUID.randomUUID();

        PagedSearchResponse first = catalogService.searchHotels(
                "Goa", null, checkIn, checkOut, 2, 1,
                null, null, null, List.of(), "recommended", 0, 8, subject
        );
        assertEquals("MISS", first.cacheStatus());
        assertTrue(first.cacheTtlSeconds() >= 45 && first.cacheTtlSeconds() <= 60,
                "Expected jittered TTL in [45, 60], got " + first.cacheTtlSeconds());
        assertFalse(first.items().isEmpty());

        PagedSearchResponse second = catalogService.searchHotels(
                "Goa", null, checkIn, checkOut, 2, 1,
                null, null, null, List.of(), "recommended", 0, 8, subject
        );
        assertEquals("HIT", second.cacheStatus());
        assertTrue(second.cacheTtlSeconds() > 0);
        assertEquals(first.items().size(), second.items().size());
    }

    @Test
    void tokenBucketAllowsUpToCapacityThenThrows429RateLimit() {
        String subject = "rl-burst-" + UUID.randomUUID();
        createdUserIds.add(subject);
        redis.delete("stayscale:rl:booking:" + subject);

        for (int i = 0; i < 12; i++) {
            var decision = rateLimiter.consumeOrThrow("booking", subject);
            assertTrue(decision.allowed());
        }

        RateLimitExceededException ex = assertThrows(RateLimitExceededException.class, () ->
                rateLimiter.consumeOrThrow("booking", subject));
        assertTrue(ex.getRetryAfterSeconds() >= 1);
        assertEquals(12, ex.getLimit());
        assertEquals(0, ex.getRemaining());
    }

    @Test
    void enforcesBookingAndHoldOwnershipAcrossMultipleUsers() {
        String emailA = "owner-a-" + UUID.randomUUID().toString().substring(0, 6) + "@stayscale.dev";
        String emailB = "other-b-" + UUID.randomUUID().toString().substring(0, 6) + "@stayscale.dev";
        var userA = authService.register(new RegisterRequest("User A", emailA, "pass1234")).user();
        var userB = authService.register(new RegisterRequest("User B", emailB, "pass1234")).user();
        createdUserIds.add(userA.id());
        createdUserIds.add(userB.id());

        LocalDate checkIn = LocalDate.now().plusDays(7);
        LocalDate checkOut = checkIn.plusDays(2);
        var hotel = catalogService.searchHotels("Goa", null, checkIn, checkOut, 2, 1,
                null, null, null, List.of(), "price_asc", 0, 1, userA.id()).items().getFirst();
        var room = catalogService.getHotelDetail(hotel.id(), checkIn, checkOut, 2, 1).roomTypes().stream()
                .filter(r -> r.availableRooms() >= 1)
                .findFirst()
                .orElseThrow();

        String holdKey = "p3-hold-" + UUID.randomUUID();
        String confirmKey = "p3-confirm-" + UUID.randomUUID();
        String cancelKey = "p3-cancel-" + UUID.randomUUID();
        createdIdemKeys.addAll(List.of(holdKey, confirmKey, cancelKey));

        HoldResponse hold = bookingService.createHold(
                holdKey, userA.id(), new CreateHoldRequest(room.id(), checkIn, checkOut, 1, 2)
        ).body();

        // User B must be forbidden from viewing or confirming User A's hold
        assertThrows(ForbiddenOperationException.class, () -> bookingService.getHold(hold.holdId(), userB.id()));
        assertThrows(ForbiddenOperationException.class, () -> bookingService.confirmBooking(
                "steal-" + UUID.randomUUID(), userB.id(),
                new ConfirmBookingRequest(hold.holdId(), "Intruder", "bad@test.com", "tok_4242")));

        BookingResponse confirmed = bookingService.confirmBooking(
                confirmKey, userA.id(),
                new ConfirmBookingRequest(hold.holdId(), "User A", emailA, "tok_4242")
        ).body();
        createdBookingIds.add(confirmed.id());

        assertEquals(userA.experimentVariant(), confirmed.experimentVariant());
        assertEquals(1, bookingService.listBookingsForUser(userA.id()).size());
        assertTrue(bookingService.listBookingsForUser(userB.id()).isEmpty());

        // User B must be forbidden from cancelling User A's booking
        assertThrows(ForbiddenOperationException.class, () ->
                bookingService.cancelBooking("bad-cancel-" + UUID.randomUUID(), userB.id(), confirmed.id()));

        // User A succeeds cancelling own booking
        BookingResponse cancelled = bookingService.cancelBooking(cancelKey, userA.id(), confirmed.id()).body();
        assertEquals("CANCELLED", cancelled.status());
    }

    @Test
    void controlAndTreatmentProduceDistinctCohortAssignmentsForDemoAccounts() {
        String controlSubject = null;
        String treatmentSubject = null;
        for (int i = 0; i < 100; i++) {
            String candidate = "probe-" + i;
            var a = experimentService.assignRanking(candidate);
            if (controlSubject == null && a.variant() == ExperimentVariant.CONTROL) controlSubject = candidate;
            if (treatmentSubject == null && a.variant() == ExperimentVariant.TREATMENT) treatmentSubject = candidate;
            if (controlSubject != null && treatmentSubject != null) break;
        }
        assertNotNull(controlSubject);
        assertNotNull(treatmentSubject);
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
