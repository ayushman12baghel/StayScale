package com.stayscale.core.outbox;

import com.stayscale.core.outbox.OutboxRepository.PendingOutboxRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Relays unpublished {@code outbox_events} rows to Apache Kafka in chronological FIFO order,
 * keying every message by {@code hotelId} ({@code aggregate_id}) so per-hotel events keep partition ordering.
 *
 * <p>If Kafka is down, rows remain {@code published = FALSE} with incremented retry telemetry and drain
 * automatically as soon as the broker becomes healthy.
 */
@Service
@ConditionalOnProperty(name = "stayscale.outbox.relay-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelayScheduler {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayScheduler.class);

    private final OutboxRepository outboxRepository;
    private final KafkaTemplate<Object, Object> kafkaTemplate;
    private final String topicName;
    private final int batchSize;

    public OutboxRelayScheduler(
            OutboxRepository outboxRepository,
            KafkaTemplate<Object, Object> kafkaTemplate,
            @Value("${stayscale.kafka.booking-events-topic:stayscale.booking.events}") String topicName,
            @Value("${stayscale.outbox.batch-size:50}") int batchSize
    ) {
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.topicName = topicName;
        this.batchSize = Math.max(1, batchSize);
    }

    @Scheduled(fixedDelayString = "${stayscale.outbox.poll-delay-ms:500}")
    @Transactional
    public int pollAndPublishBatch() {
        List<PendingOutboxRow> pending = outboxRepository.lockUnpublishedBatch(batchSize);
        if (pending.isEmpty()) {
            return 0;
        }

        int publishedCount = 0;
        for (PendingOutboxRow row : pending) {
            try {
                kafkaTemplate.send(topicName, row.aggregateId(), row.payloadJson())
                        .get(2, TimeUnit.SECONDS);
                outboxRepository.markPublished(row.id());
                publishedCount++;
            } catch (Exception ex) {
                log.warn("Outbox relay deferred for event {} ({}): {}",
                        row.id(), row.eventType(), ex.getMessage());
                outboxRepository.recordPublishFailure(row.id(), ex.getMessage());
                // Preserve strict FIFO ordering across pending events for the batch when broker is down.
                break;
            }
        }
        return publishedCount;
    }
}
