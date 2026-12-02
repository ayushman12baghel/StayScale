package com.stayscale.core.service;

import com.stayscale.core.cache.SearchCacheService;
import com.stayscale.core.config.TraceIdFilter;
import com.stayscale.core.dto.BookingResponse;
import com.stayscale.core.dto.ConfirmBookingRequest;
import com.stayscale.core.dto.CreateHoldRequest;
import com.stayscale.core.dto.HoldResponse;
import com.stayscale.core.exception.ForbiddenOperationException;
import com.stayscale.core.exception.InvalidSearchException;
import com.stayscale.core.exception.InventoryConflictException;
import com.stayscale.core.exception.ResourceNotFoundException;
import com.stayscale.core.experiment.ExperimentMetricsService;
import com.stayscale.core.experiment.ExperimentService;
import com.stayscale.core.experiment.ExperimentService.ExperimentAssignment;
import com.stayscale.core.outbox.BookingEventPayload;
import com.stayscale.core.outbox.OutboxRepository;
import com.stayscale.core.pricing.DynamicPricingEngine;
import com.stayscale.core.pricing.DynamicPricingEngine.NightInventorySnapshot;
import com.stayscale.core.pricing.PriceQuoteResponse;
import com.stayscale.core.repository.BookingRepository;
import com.stayscale.core.repository.BookingRepository.RoomOfferRow;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Orchestrates the two-phase atomic StayScale booking pipeline:
 * <ol>
 *   <li>Phase A ({@link #createHold}): Idempotency check -> Dynamic pricing quote -> Redis lock + 10-min hold.</li>
 *   <li>Phase B ({@link #confirmBooking}): Idempotency check -> Ownership &amp; Redis hold validation -> Postgres
 *       {@code SELECT FOR UPDATE} decrement + insert booking + save idempotency record atomically -> release Redis hold
 *       + evict stale search cache.</li>
 * </ol>
 */
@Service
public class BookingService {

    private static final int MAX_NIGHTS = 30;

    private final BookingRepository bookingRepository;
    private final RedisHoldService redisHoldService;
    private final DynamicPricingEngine pricingEngine;
    private final IdempotencyService idempotencyService;
    private final SearchCacheService searchCacheService;
    private final ExperimentService experimentService;
    private final ExperimentMetricsService experimentMetricsService;
    private final OutboxRepository outboxRepository;

    public BookingService(
            BookingRepository bookingRepository,
            RedisHoldService redisHoldService,
            DynamicPricingEngine pricingEngine,
            IdempotencyService idempotencyService,
            SearchCacheService searchCacheService,
            ExperimentService experimentService,
            ExperimentMetricsService experimentMetricsService,
            OutboxRepository outboxRepository
    ) {
        this.bookingRepository = bookingRepository;
        this.redisHoldService = redisHoldService;
        this.pricingEngine = pricingEngine;
        this.idempotencyService = idempotencyService;
        this.searchCacheService = searchCacheService;
        this.experimentService = experimentService;
        this.experimentMetricsService = experimentMetricsService;
        this.outboxRepository = outboxRepository;
    }

    public IdempotentOutcome<HoldResponse> createHold(String rawIdempotencyKey, String userId, CreateHoldRequest req) {
        String key = idempotencyService.requireKey(rawIdempotencyKey);
        String effectiveUserId = normalizeUserId(userId);
        String requestHash = idempotencyService.hashRequest("POST:/api/v1/holds:" + effectiveUserId, req);

        var replay = idempotencyService.findReplay(key, requestHash, HoldResponse.class);
        if (replay.isPresent()) {
            return new IdempotentOutcome<>(replay.get().httpStatus(), replay.get().body(), true);
        }

        validateHoldDates(req.checkIn(), req.checkOut());
        int totalNights = (int) ChronoUnit.DAYS.between(req.checkIn(), req.checkOut());
        int guests = req.guests() != null ? req.guests() : req.rooms() * 2;

        RoomOfferRow offer = bookingRepository.findRoomOffer(req.roomTypeId())
                .orElseThrow(() -> new ResourceNotFoundException("Room type not found: " + req.roomTypeId()));

        int requiredGuestsPerRoom = (int) Math.ceil((double) guests / req.rooms());
        if (offer.maxGuests() < requiredGuestsPerRoom) {
            throw new InvalidSearchException(String.format(
                    "Room '%s' accommodates max %d guests per room (requested %d across %d rooms)",
                    offer.roomName(), offer.maxGuests(), guests, req.rooms()));
        }

        List<NightInventorySnapshot> snapshots = bookingRepository.findInventorySnapshots(
                req.roomTypeId(), req.checkIn(), req.checkOut());
        if (snapshots.size() != totalNights) {
            throw new InventoryConflictException("Selected dates are not fully open for reservation");
        }

        Map<LocalDate, Integer> dbAvailByDate = new LinkedHashMap<>();
        for (NightInventorySnapshot snap : snapshots) {
            dbAvailByDate.put(snap.stayDate(), snap.availableRooms());
        }

        PriceQuoteResponse quote = pricingEngine.calculateQuote(
                offer.basePriceMinor(),
                offer.currency(),
                req.rooms(),
                snapshots,
                LocalDate.now()
        );

        HoldResponse draft = new HoldResponse(
                null,
                effectiveUserId,
                offer.hotelId(),
                offer.hotelName(),
                offer.hotelCity(),
                offer.hotelNeighborhood(),
                offer.hotelImageUrl(),
                offer.roomTypeId(),
                offer.roomName(),
                offer.roomImageUrl(),
                req.checkIn(),
                req.checkOut(),
                totalNights,
                req.rooms(),
                guests,
                null,
                0L,
                quote
        );

        HoldResponse created = redisHoldService.acquireHold(
                req.roomTypeId(),
                req.checkIn(),
                req.checkOut(),
                req.rooms(),
                dbAvailByDate,
                draft
        );

        ExperimentAssignment assignment = experimentService.assignRanking(effectiveUserId);
        experimentMetricsService.recordHold(assignment.variant());
        idempotencyService.store(key, "POST:/api/v1/holds", requestHash, 201, created);
        return new IdempotentOutcome<>(201, created, false);
    }

    public HoldResponse getHold(String holdId) {
        return redisHoldService.getActiveHold(holdId);
    }

    public HoldResponse getHold(String holdId, String requestingUserId) {
        HoldResponse hold = redisHoldService.getActiveHold(holdId);
        verifyHoldOwnership(hold, normalizeUserId(requestingUserId));
        return hold;
    }

    /**
     * Confirms a held checkout inside an ACID PostgreSQL transaction:
     * validates hold ownership, locks inventory rows in ascending date order, decrements availability,
     * writes the booking with its A/B experiment cohort, stores the idempotency payload atomically,
     * releases the Redis hold, and evicts stale search cache entries.
     */
    @Transactional
    public IdempotentOutcome<BookingResponse> confirmBooking(
            String rawIdempotencyKey,
            String userId,
            ConfirmBookingRequest req
    ) {
        String key = idempotencyService.requireKey(rawIdempotencyKey);
        String effectiveUserId = normalizeUserId(userId);
        String requestHash = idempotencyService.hashRequest("POST:/api/v1/bookings/confirm:" + effectiveUserId, req);

        var replay = idempotencyService.findReplay(key, requestHash, BookingResponse.class);
        if (replay.isPresent()) {
            return new IdempotentOutcome<>(replay.get().httpStatus(), replay.get().body(), true);
        }

        HoldResponse hold = redisHoldService.getActiveHold(req.holdId().trim());
        verifyHoldOwnership(hold, effectiveUserId);

        int remainingMinAvailability = bookingRepository.lockAndDecrementInventory(
                hold.roomTypeId(),
                hold.checkIn(),
                hold.checkOut(),
                hold.rooms()
        );

        ExperimentAssignment assignment = experimentService.assignRanking(effectiveUserId);
        String paymentRef = maskPaymentReference(req.paymentToken());
        UUID bookingId;
        try {
            bookingId = bookingRepository.insertConfirmedBooking(
                    hold.userId() != null ? hold.userId() : effectiveUserId,
                    hold.hotelId(),
                    hold.roomTypeId(),
                    hold.holdId(),
                    hold.checkIn(),
                    hold.checkOut(),
                    hold.rooms(),
                    hold.guests(),
                    hold.pricing().baseNightlyMinor(),
                    hold.pricing().totalStayPriceMinor(),
                    hold.pricing().currency(),
                    hold.pricing().ruleSummaries(),
                    req.guestName().trim(),
                    req.guestEmail().trim(),
                    paymentRef,
                    assignment.variant().name()
            );
        } catch (DuplicateKeyException dup) {
            throw new InventoryConflictException("Checkout hold '" + hold.holdId() + "' was already confirmed");
        }

        BookingResponse confirmed = bookingRepository.findBookingById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found after confirmation"));

        // Write Transactional Outbox row inside the exact same DB commit as bookings + inventory.
        outboxRepository.insertBookingEvent(toEventPayload("BOOKING_CONFIRMED", confirmed, remainingMinAvailability));

        idempotencyService.store(key, "POST:/api/v1/bookings/confirm", requestHash, 201, confirmed);
        redisHoldService.consumeHold(hold);
        searchCacheService.evictAllSearchCache();
        return new IdempotentOutcome<>(201, confirmed, false);
    }

    @Transactional
    public IdempotentOutcome<BookingResponse> cancelBooking(String rawIdempotencyKey, UUID bookingId) {
        return cancelBooking(rawIdempotencyKey, null, bookingId);
    }

    @Transactional
    public IdempotentOutcome<BookingResponse> cancelBooking(
            String rawIdempotencyKey,
            String requestingUserId,
            UUID bookingId
    ) {
        String key = idempotencyService.requireKey(rawIdempotencyKey);
        String endpoint = "POST:/api/v1/bookings/" + bookingId + "/cancel";
        String requestHash = idempotencyService.hashRequest(endpoint + ":" + String.valueOf(requestingUserId), bookingId);

        var replay = idempotencyService.findReplay(key, requestHash, BookingResponse.class);
        if (replay.isPresent()) {
            return new IdempotentOutcome<>(replay.get().httpStatus(), replay.get().body(), true);
        }

        BookingResponse cancelled = bookingRepository.lockAndCancelBooking(bookingId, requestingUserId);
        int remainingMinAvailability = bookingRepository.findMinRemainingAvailability(
                cancelled.roomTypeId(), cancelled.checkIn(), cancelled.checkOut());
        outboxRepository.insertBookingEvent(toEventPayload("BOOKING_CANCELLED", cancelled, remainingMinAvailability));

        idempotencyService.store(key, endpoint, requestHash, 200, cancelled);
        searchCacheService.evictAllSearchCache();
        return new IdempotentOutcome<>(200, cancelled, false);
    }

    private BookingEventPayload toEventPayload(String eventType, BookingResponse b, int remainingMinAvailability) {
        return new BookingEventPayload(
                UUID.randomUUID(),
                eventType,
                b.id(),
                b.userId(),
                b.hotelId(),
                b.hotelName(),
                b.hotelCity(),
                b.roomTypeId(),
                b.roomName(),
                b.checkIn(),
                b.checkOut(),
                b.roomsCount(),
                b.guestsCount(),
                b.totalPriceMinor(),
                b.currency(),
                b.guestName(),
                b.guestEmail(),
                b.paymentReference(),
                b.experimentVariant(),
                remainingMinAvailability,
                false,
                MDC.get(TraceIdFilter.MDC_TRACE_KEY),
                Instant.now()
        );
    }

    @Transactional(readOnly = true)
    public List<BookingResponse> listBookingsForUser(String userId) {
        return bookingRepository.findBookingsByUser(normalizeUserId(userId));
    }

    private void verifyHoldOwnership(HoldResponse hold, String requestingUserId) {
        if (hold.userId() != null && !hold.userId().isBlank() && !hold.userId().equals(requestingUserId)) {
            throw new ForbiddenOperationException("This checkout hold belongs to a different account");
        }
    }

    private void validateHoldDates(LocalDate checkIn, LocalDate checkOut) {
        if (!checkOut.isAfter(checkIn)) {
            throw new InvalidSearchException("checkOut date must be strictly after checkIn date");
        }
        long nights = ChronoUnit.DAYS.between(checkIn, checkOut);
        if (nights > MAX_NIGHTS) {
            throw new InvalidSearchException("Stay duration cannot exceed " + MAX_NIGHTS + " nights");
        }
        if (checkIn.isBefore(LocalDate.now().minusDays(1))) {
            throw new InvalidSearchException("checkIn date cannot be in the past");
        }
    }

    private String normalizeUserId(String userId) {
        return (userId != null && !userId.isBlank()) ? userId.trim() : "guest-demo";
    }

    private String maskPaymentReference(String token) {
        String clean = token.trim();
        String tail = clean.length() > 4 ? clean.substring(clean.length() - 4) : clean;
        return "PAY-" + tail.toUpperCase();
    }

    public record IdempotentOutcome<T>(int httpStatus, T body, boolean replayed) {}
}
