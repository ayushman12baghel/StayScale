package com.stayscale.core.outbox;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Transactional Outbox & Part 4 observability repository.
 *
 * <p>Rows inserted here participate in the exact same ACID transaction as {@code bookings},
 * guaranteeing zero dual-write drift even if Kafka is temporarily stopped.
 */
@Repository
public class OutboxRepository {

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public OutboxRepository(NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public UUID insertBookingEvent(BookingEventPayload event) {
        String json = objectMapper.writeValueAsString(event);
        String sql = """
                INSERT INTO outbox_events (id, aggregate_type, aggregate_id, event_type, payload, trace_id)
                VALUES (:id, :aggregateType, :aggregateId, :eventType, CAST(:payload AS jsonb), :traceId)
                """;
        jdbc.update(sql, new MapSqlParameterSource()
                .addValue("id", event.eventId())
                .addValue("aggregateType", "HOTEL")
                .addValue("aggregateId", String.valueOf(event.hotelId()))
                .addValue("eventType", event.eventType())
                .addValue("payload", json)
                .addValue("traceId", event.traceId()));
        return event.eventId();
    }

    /** Claims the oldest unpublished outbox events without blocking concurrent pollers. */
    public List<PendingOutboxRow> lockUnpublishedBatch(int limit) {
        String sql = """
                SELECT id, aggregate_id, event_type, payload::text AS payload_json, trace_id, attempts
                FROM outbox_events
                WHERE published = FALSE
                ORDER BY created_at ASC
                LIMIT :limit
                FOR UPDATE SKIP LOCKED
                """;
        return jdbc.query(sql, new MapSqlParameterSource("limit", limit), (rs, rowNum) ->
                new PendingOutboxRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("aggregate_id"),
                        rs.getString("event_type"),
                        rs.getString("payload_json"),
                        rs.getString("trace_id"),
                        rs.getInt("attempts")
                ));
    }

    public void markPublished(UUID id) {
        jdbc.update("""
                UPDATE outbox_events
                SET published = TRUE,
                    published_at = NOW(),
                    last_error = NULL
                WHERE id = :id
                """, new MapSqlParameterSource("id", id));
    }

    public void recordPublishFailure(UUID id, String errorMessage) {
        String clean = errorMessage == null ? "Unknown Kafka error" :
                (errorMessage.length() > 500 ? errorMessage.substring(0, 500) : errorMessage);
        jdbc.update("""
                UPDATE outbox_events
                SET attempts = attempts + 1,
                    last_error = :err
                WHERE id = :id
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("err", clean));
    }

    public OutboxStats getStats() {
        String sql = """
                SELECT COUNT(*) FILTER (WHERE published = FALSE) AS pending_count,
                       COUNT(*) FILTER (WHERE published = TRUE) AS published_count,
                       COUNT(*) FILTER (WHERE published = FALSE AND attempts > 0) AS retrying_count
                FROM outbox_events
                """;
        return jdbc.queryForObject(sql, new MapSqlParameterSource(), (rs, rowNum) ->
                new OutboxStats(
                        rs.getLong("pending_count"),
                        rs.getLong("published_count"),
                        rs.getLong("retrying_count")
                ));
    }

    public List<OutboxEventSummary> findRecentOutboxEvents(int limit) {
        String sql = """
                SELECT id, aggregate_id, event_type, trace_id, published, attempts, last_error, created_at, published_at
                FROM outbox_events
                ORDER BY created_at DESC
                LIMIT :limit
                """;
        return jdbc.query(sql, new MapSqlParameterSource("limit", limit), (rs, rowNum) -> {
            OffsetDateTime created = rs.getObject("created_at", OffsetDateTime.class);
            OffsetDateTime published = rs.getObject("published_at", OffsetDateTime.class);
            return new OutboxEventSummary(
                    rs.getObject("id", UUID.class),
                    rs.getString("aggregate_id"),
                    rs.getString("event_type"),
                    rs.getString("trace_id"),
                    rs.getBoolean("published"),
                    rs.getInt("attempts"),
                    rs.getString("last_error"),
                    created != null ? created.toInstant() : Instant.now(),
                    published != null ? published.toInstant() : null
            );
        });
    }

    public List<ReceiptSummary> findRecentReceipts(int limit) {
        String sql = """
                SELECT id, booking_id, event_id, user_id, recipient_email, subject, receipt_summary, status, dispatched_at
                FROM booking_receipts
                ORDER BY dispatched_at DESC
                LIMIT :limit
                """;
        return jdbc.query(sql, new MapSqlParameterSource("limit", limit), (rs, rowNum) -> {
            OffsetDateTime dispatched = rs.getObject("dispatched_at", OffsetDateTime.class);
            return new ReceiptSummary(
                    rs.getObject("id", UUID.class),
                    rs.getObject("booking_id", UUID.class),
                    rs.getObject("event_id", UUID.class),
                    rs.getString("user_id"),
                    rs.getString("recipient_email"),
                    rs.getString("subject"),
                    rs.getString("receipt_summary"),
                    rs.getString("status"),
                    dispatched != null ? dispatched.toInstant() : Instant.now()
            );
        });
    }

    public List<DltEventSummary> findRecentDltEvents(int limit) {
        String sql = """
                SELECT id, topic, original_topic, partition_id, offset_id, event_key, event_type, error_message, received_at
                FROM dlt_events
                ORDER BY received_at DESC
                LIMIT :limit
                """;
        return jdbc.query(sql, new MapSqlParameterSource("limit", limit), (rs, rowNum) -> {
            OffsetDateTime received = rs.getObject("received_at", OffsetDateTime.class);
            return new DltEventSummary(
                    rs.getObject("id", UUID.class),
                    rs.getString("topic"),
                    rs.getString("original_topic"),
                    rs.getObject("partition_id", Integer.class),
                    rs.getObject("offset_id", Long.class),
                    rs.getString("event_key"),
                    rs.getString("event_type"),
                    rs.getString("error_message"),
                    received != null ? received.toInstant() : Instant.now()
            );
        });
    }

    public Map<String, Long> countProcessedByConsumerGroup() {
        String sql = """
                SELECT consumer_group, COUNT(*) AS cnt
                FROM processed_events
                GROUP BY consumer_group
                ORDER BY consumer_group ASC
                """;
        Map<String, Long> result = new LinkedHashMap<>();
        jdbc.query(sql, rs -> {
            result.put(rs.getString("consumer_group"), rs.getLong("cnt"));
        });
        return result;
    }

    public record PendingOutboxRow(
            UUID id,
            String aggregateId,
            String eventType,
            String payloadJson,
            String traceId,
            int attempts
    ) {}

    public record OutboxStats(long pendingCount, long publishedCount, long retryingCount) {}

    public record OutboxEventSummary(
            UUID id,
            String aggregateId,
            String eventType,
            String traceId,
            boolean published,
            int attempts,
            String lastError,
            Instant createdAt,
            Instant publishedAt
    ) {}

    public record ReceiptSummary(
            UUID id,
            UUID bookingId,
            UUID eventId,
            String userId,
            String recipientEmail,
            String subject,
            String receiptSummary,
            String status,
            Instant dispatchedAt
    ) {}

    public record DltEventSummary(
            UUID id,
            String topic,
            String originalTopic,
            Integer partitionId,
            Long offsetId,
            String eventKey,
            String eventType,
            String errorMessage,
            Instant receivedAt
    ) {}
}
