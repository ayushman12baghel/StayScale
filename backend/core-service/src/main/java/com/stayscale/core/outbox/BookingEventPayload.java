package com.stayscale.core.outbox;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Canonical Kafka domain event serialized into {@code outbox_events.payload} inside the booking transaction.
 */
public record BookingEventPayload(
        UUID eventId,
        String eventType,
        UUID bookingId,
        String userId,
        UUID hotelId,
        String hotelName,
        String hotelCity,
        UUID roomTypeId,
        String roomName,
        LocalDate checkIn,
        LocalDate checkOut,
        int roomsCount,
        int guestsCount,
        long totalPriceMinor,
        String currency,
        String guestName,
        String guestEmail,
        String paymentReference,
        String experimentVariant,
        int remainingMinAvailability,
        boolean poisonSimulate,
        String traceId,
        Instant occurredAt
) {}
