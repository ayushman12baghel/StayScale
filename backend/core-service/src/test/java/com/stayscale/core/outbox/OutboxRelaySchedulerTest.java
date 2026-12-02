package com.stayscale.core.outbox;

import com.stayscale.core.outbox.OutboxRepository.PendingOutboxRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutboxRelaySchedulerTest {

    @Mock
    private OutboxRepository outboxRepository;

    @Mock
    private KafkaTemplate<Object, Object> kafkaTemplate;

    private OutboxRelayScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new OutboxRelayScheduler(outboxRepository, kafkaTemplate, "stayscale.booking.events", 50);
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesPendingRowsInOrderKeyedByHotelId() {
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        var r1 = new PendingOutboxRow(id1, "hotel-1", "BOOKING_CONFIRMED", "{\"eventId\":\"1\"}", "t1", 0);
        var r2 = new PendingOutboxRow(id2, "hotel-2", "BOOKING_CANCELLED", "{\"eventId\":\"2\"}", "t2", 0);

        when(outboxRepository.lockUnpublishedBatch(50)).thenReturn(List.of(r1, r2));
        when(kafkaTemplate.send(anyString(), any(), any()))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        int published = scheduler.pollAndPublishBatch();

        assertEquals(2, published);
        verify(kafkaTemplate).send("stayscale.booking.events", "hotel-1", "{\"eventId\":\"1\"}");
        verify(kafkaTemplate).send("stayscale.booking.events", "hotel-2", "{\"eventId\":\"2\"}");
        verify(outboxRepository).markPublished(id1);
        verify(outboxRepository).markPublished(id2);
        verify(outboxRepository, never()).recordPublishFailure(any(), anyString());
    }

    @Test
    void stopsBatchOnKafkaFailureAndKeepsEventsUnpublishedToPreserveFifoOrder() {
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        var r1 = new PendingOutboxRow(id1, "hotel-1", "BOOKING_CONFIRMED", "{\"eventId\":\"1\"}", "t1", 0);
        var r2 = new PendingOutboxRow(id2, "hotel-1", "BOOKING_CANCELLED", "{\"eventId\":\"2\"}", "t2", 0);

        when(outboxRepository.lockUnpublishedBatch(50)).thenReturn(List.of(r1, r2));
        CompletableFuture<SendResult<Object, Object>> failed = new CompletableFuture<>();
        failed.completeExceptionally(new RuntimeException("Broker unavailable"));
        when(kafkaTemplate.send("stayscale.booking.events", "hotel-1", "{\"eventId\":\"1\"}")).thenReturn(failed);

        int published = scheduler.pollAndPublishBatch();

        assertEquals(0, published);
        verify(outboxRepository, never()).markPublished(any());
        verify(outboxRepository).recordPublishFailure(eq(id1), contains("Broker unavailable"));
        verify(kafkaTemplate, times(1)).send(anyString(), any(), any());
    }
}
