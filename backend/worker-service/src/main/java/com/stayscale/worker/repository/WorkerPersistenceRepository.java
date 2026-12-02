package com.stayscale.worker.repository;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Provides idempotent consumer tracking ({@code processed_events}), async receipt storage
 * ({@code booking_receipts}), and Dead-Letter Topic logging ({@code dlt_events}).
 */
@Repository
public class WorkerPersistenceRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public WorkerPersistenceRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Atomically claims {@code (eventId, consumerGroup)} via PostgreSQL primary-key conflict check.
     * Returns {@code true} only on the first delivery so Kafka at-least-once retries never double-process.
     */
    public boolean tryClaimEvent(UUID eventId, String consumerGroup, String eventType) {
        int inserted = jdbc.update("""
                INSERT INTO processed_events (event_id, consumer_group, event_type)
                VALUES (:eventId, :consumerGroup, :eventType)
                ON CONFLICT (event_id, consumer_group) DO NOTHING
                """, new MapSqlParameterSource()
                .addValue("eventId", eventId)
                .addValue("consumerGroup", consumerGroup)
                .addValue("eventType", eventType));
        return inserted == 1;
    }

    public void saveBookingReceipt(
            UUID bookingId,
            UUID eventId,
            String userId,
            String recipientEmail,
            String subject,
            String receiptSummary
    ) {
        jdbc.update("""
                INSERT INTO booking_receipts (
                    id, booking_id, event_id, user_id, recipient_email, subject, receipt_summary, status
                ) VALUES (
                    :id, :bookingId, :eventId, :userId, :recipientEmail, :subject, :receiptSummary, 'DISPATCHED'
                )
                ON CONFLICT (booking_id) DO NOTHING
                """, new MapSqlParameterSource()
                .addValue("id", UUID.randomUUID())
                .addValue("bookingId", bookingId)
                .addValue("eventId", eventId)
                .addValue("userId", userId)
                .addValue("recipientEmail", recipientEmail)
                .addValue("subject", subject)
                .addValue("receiptSummary", receiptSummary));
    }

    public void markReceiptCancelled(UUID bookingId, String subject, String summary) {
        jdbc.update("""
                UPDATE booking_receipts
                SET status = 'CANCELLED_NOTIFIED',
                    subject = :subject,
                    receipt_summary = :summary,
                    dispatched_at = NOW()
                WHERE booking_id = :bookingId
                """, new MapSqlParameterSource()
                .addValue("bookingId", bookingId)
                .addValue("subject", subject)
                .addValue("summary", summary));
    }

    public void insertDltEvent(
            String topic,
            String originalTopic,
            Integer partitionId,
            Long offsetId,
            String eventKey,
            String eventType,
            String errorMessage,
            String payloadJson
    ) {
        String safeErr = errorMessage == null ? "Exhausted retries" :
                (errorMessage.length() > 1000 ? errorMessage.substring(0, 1000) : errorMessage);
        String safeJson = (payloadJson == null || payloadJson.isBlank()) ? "{}" : payloadJson;

        jdbc.update("""
                INSERT INTO dlt_events (
                    id, topic, original_topic, partition_id, offset_id,
                    event_key, event_type, error_message, payload
                ) VALUES (
                    :id, :topic, :originalTopic, :partitionId, :offsetId,
                    :eventKey, :eventType, :errorMessage, CAST(:payload AS jsonb)
                )
                """, new MapSqlParameterSource()
                .addValue("id", UUID.randomUUID())
                .addValue("topic", topic)
                .addValue("originalTopic", originalTopic)
                .addValue("partitionId", partitionId)
                .addValue("offsetId", offsetId)
                .addValue("eventKey", eventKey)
                .addValue("eventType", eventType)
                .addValue("errorMessage", safeErr)
                .addValue("payload", safeJson));
    }

    public Map<String, Long> countProcessedByGroup() {
        Map<String, Long> result = new LinkedHashMap<>();
        jdbc.query("""
                SELECT consumer_group, COUNT(*) AS cnt
                FROM processed_events
                GROUP BY consumer_group
                ORDER BY consumer_group ASC
                """, rs -> {
            result.put(rs.getString("consumer_group"), rs.getLong("cnt"));
        });
        return result;
    }
}
