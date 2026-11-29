package com.stayscale.core.controller;

import com.stayscale.core.dto.BookingResponse;
import com.stayscale.core.dto.ConfirmBookingRequest;
import com.stayscale.core.dto.CreateHoldRequest;
import com.stayscale.core.dto.HoldResponse;
import com.stayscale.core.exception.UnauthorizedException;
import com.stayscale.core.ratelimit.TokenBucketRateLimiter;
import com.stayscale.core.ratelimit.TokenBucketRateLimiter.RateLimitDecision;
import com.stayscale.core.security.AuthenticatedUser;
import com.stayscale.core.service.BookingService;
import com.stayscale.core.service.BookingService.IdempotentOutcome;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Authenticated REST endpoints for two-phase atomic reservations:
 * 1) Place 10-minute checkout holds ({@code POST /api/v1/holds}),
 * 2) Confirm payment idempotently ({@code POST /api/v1/bookings/confirm}),
 * 3) View and cancel personal bookings ({@code GET /api/v1/bookings}, {@code POST /api/v1/bookings/{id}/cancel}).
 */
@RestController
@RequestMapping("/api/v1")
public class BookingController {

    private final BookingService bookingService;
    private final TokenBucketRateLimiter rateLimiter;

    public BookingController(BookingService bookingService, TokenBucketRateLimiter rateLimiter) {
        this.bookingService = bookingService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/holds")
    public ResponseEntity<HoldResponse> createHold(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateHoldRequest request
    ) {
        AuthenticatedUser user = requireUser(currentUser);
        RateLimitDecision quota = rateLimiter.consumeOrThrow("booking", user.id());
        IdempotentOutcome<HoldResponse> outcome = bookingService.createHold(idempotencyKey, user.id(), request);
        return ResponseEntity.status(outcome.httpStatus())
                .header("X-Idempotency-Replayed", String.valueOf(outcome.replayed()))
                .header("X-RateLimit-Limit", String.valueOf(quota.limit()))
                .header("X-RateLimit-Remaining", String.valueOf(quota.remaining()))
                .body(outcome.body());
    }

    @GetMapping("/holds/{holdId}")
    public HoldResponse getHold(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable String holdId
    ) {
        return bookingService.getHold(holdId, requireUser(currentUser).id());
    }

    @PostMapping("/bookings/confirm")
    public ResponseEntity<BookingResponse> confirmBooking(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ConfirmBookingRequest request
    ) {
        AuthenticatedUser user = requireUser(currentUser);
        RateLimitDecision quota = rateLimiter.consumeOrThrow("booking", user.id());
        IdempotentOutcome<BookingResponse> outcome = bookingService.confirmBooking(idempotencyKey, user.id(), request);
        return ResponseEntity.status(outcome.httpStatus())
                .header("X-Idempotency-Replayed", String.valueOf(outcome.replayed()))
                .header("X-RateLimit-Limit", String.valueOf(quota.limit()))
                .header("X-RateLimit-Remaining", String.valueOf(quota.remaining()))
                .body(outcome.body());
    }

    @PostMapping("/bookings/{id}/cancel")
    public ResponseEntity<BookingResponse> cancelBooking(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable UUID id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey
    ) {
        AuthenticatedUser user = requireUser(currentUser);
        IdempotentOutcome<BookingResponse> outcome = bookingService.cancelBooking(idempotencyKey, user.id(), id);
        return ResponseEntity.status(outcome.httpStatus())
                .header("X-Idempotency-Replayed", String.valueOf(outcome.replayed()))
                .body(outcome.body());
    }

    @GetMapping("/bookings")
    public List<BookingResponse> listBookings(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return bookingService.listBookingsForUser(requireUser(currentUser).id());
    }

    private AuthenticatedUser requireUser(AuthenticatedUser currentUser) {
        if (currentUser == null) {
            throw new UnauthorizedException("Sign in to reserve rooms or access bookings");
        }
        return currentUser;
    }
}
