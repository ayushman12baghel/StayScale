package com.stayscale.worker.consumer;

import com.stayscale.worker.model.BookingEventPayload;
import com.stayscale.worker.repository.WorkerPersistenceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.BackOff;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.retrytopic.DltStrategy;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Consumer Group #1 ({@code stayscale-receipt-group}):
 * Persists durable email/booking confirmation receipts idempotently and demonstrates
 * 3 exponential Kafka retries ({@code 1s -> 4s -> 16s}) into {@code stayscale.booking.events.dlt}.
 */
@Component
public class ReceiptAndDltConsumer {

    public static final String CONSUMER_GROUP = "stayscale-receipt-group";
    private static final Logger log = LoggerFactory.getLogger(ReceiptAndDltConsumer.class);

    private final WorkerPersistenceRepository repository;
    private final ObjectMapper objectMapper;

    public ReceiptAndDltConsumer(WorkerPersistenceRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @RetryableTopic(
            attempts = "${stayscale.worker.retry-attempts:4}",
            backOff = @BackOff(
                    delayString = "${stayscale.worker.retry-delay-ms:1000}",
                    multiplierString = "${stayscale.worker.retry-multiplier:4.0}",
                    maxDelay = 20000
            ),
            dltTopicSuffix = ".dlt",
            dltStrategy = DltStrategy.FAIL_ON_ERROR,
            numPartitions = "3",
            replicationFactor = "1",
            autoCreateTopics = "true"
    )
    @KafkaListener(
            topics = "${stayscale.kafka.booking-events-topic:stayscale.booking.events}",
            groupId = CONSUMER_GROUP
    )
    @Transactional
    public void onBookingEvent(
            String rawPayload,
            @Header(value = KafkaHeaders.RECEIVED_TOPIC, required = false) String topic
    ) {
        BookingEventPayload event = objectMapper.readValue(rawPayload, BookingEventPayload.class);

        // Intentionally throw before claiming processed_events so Spring Kafka replays 3x retries -> .dlt.
        if (event.poisonSimulate() || "POISON_TEST".equals(event.eventType())) {
            log.warn("[{}] Poison event {} received on {} — throwing to test retry/DLT pipeline",
                    CONSUMER_GROUP, event.eventId(), topic);
            throw new PoisonMessageException("Simulated receipt gateway failure for poison event " + event.eventId());
        }

        if (!repository.tryClaimEvent(event.eventId(), CONSUMER_GROUP, event.eventType())) {
            return;
        }

        if ("BOOKING_CONFIRMED".equals(event.eventType())) {
            String subject = String.format("StayScale Receipt · %s (%s)", event.hotelName(), event.roomName());
            String summary = String.format("Confirmed %s to %s (%d room, %s %.0f) · Pay %s",
                    event.checkIn(), event.checkOut(), event.roomsCount(),
                    event.currency(), event.totalPriceMinor() / 100.0, event.paymentReference());
            repository.saveBookingReceipt(
                    event.bookingId(),
                    event.eventId(),
                    event.userId(),
                    event.guestEmail(),
                    subject,
                    summary
            );
            log.info("[{}] Dispatched confirmation receipt for booking {} to {}",
                    CONSUMER_GROUP, event.bookingId(), event.guestEmail());
        } else if ("BOOKING_CANCELLED".equals(event.eventType())) {
            String subject = String.format("StayScale Cancellation · %s", event.hotelName());
            String summary = String.format("Cancelled stay %s to %s and restored room availability",
                    event.checkIn(), event.checkOut());
            repository.markReceiptCancelled(event.bookingId(), subject, summary);
            log.info("[{}] Recorded cancellation notice for booking {}", CONSUMER_GROUP, event.bookingId());
        }
    }

    @DltHandler
    public void handleDeadLetter(
            String rawPayload,
            @Header(value = KafkaHeaders.RECEIVED_TOPIC, required = false) String topic,
            @Header(value = KafkaHeaders.DLT_ORIGINAL_TOPIC, required = false) String originalTopic,
            @Header(value = KafkaHeaders.RECEIVED_PARTITION, required = false) Integer partition,
            @Header(value = KafkaHeaders.OFFSET, required = false) Long offset,
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Header(value = KafkaHeaders.DLT_EXCEPTION_MESSAGE, required = false) String dltExceptionMessage,
            @Header(value = KafkaHeaders.EXCEPTION_MESSAGE, required = false) String fallbackExceptionMessage
    ) {
        String eventType = "UNKNOWN";
        try {
            BookingEventPayload parsed = objectMapper.readValue(rawPayload, BookingEventPayload.class);
            if (parsed.eventType() != null) {
                eventType = parsed.eventType();
            }
        } catch (Exception ignored) {
        }
        String errMsg = dltExceptionMessage != null ? dltExceptionMessage : fallbackExceptionMessage;
        repository.insertDltEvent(
                topic != null ? topic : "stayscale.booking.events.dlt",
                originalTopic,
                partition,
                offset,
                key,
                eventType,
                errMsg,
                rawPayload
        );
        log.error("[DLT] Stored failed {} event from {} into dlt_events (reason={})",
                eventType, originalTopic, errMsg);
    }
}
