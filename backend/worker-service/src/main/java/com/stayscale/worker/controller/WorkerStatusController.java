package com.stayscale.worker.controller;

import com.stayscale.worker.consumer.AnalyticsConsumer;
import com.stayscale.worker.consumer.CacheEvictionConsumer;
import com.stayscale.worker.consumer.ReceiptAndDltConsumer;
import com.stayscale.worker.repository.WorkerPersistenceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/worker")
public class WorkerStatusController {

    private final WorkerPersistenceRepository repository;
    private final String topicName;
    private final int retryAttempts;
    private final long retryDelayMs;
    private final double retryMultiplier;

    public WorkerStatusController(
            WorkerPersistenceRepository repository,
            @Value("${stayscale.kafka.booking-events-topic:stayscale.booking.events}") String topicName,
            @Value("${stayscale.worker.retry-attempts:4}") int retryAttempts,
            @Value("${stayscale.worker.retry-delay-ms:1000}") long retryDelayMs,
            @Value("${stayscale.worker.retry-multiplier:4.0}") double retryMultiplier
    ) {
        this.repository = repository;
        this.topicName = topicName;
        this.retryAttempts = retryAttempts;
        this.retryDelayMs = retryDelayMs;
        this.retryMultiplier = retryMultiplier;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        return Map.of(
                "service", "stayscale-worker-service",
                "status", "UP",
                "topic", topicName,
                "dltTopic", topicName + ".dlt",
                "consumerGroups", List.of(
                        ReceiptAndDltConsumer.CONSUMER_GROUP,
                        CacheEvictionConsumer.CONSUMER_GROUP,
                        AnalyticsConsumer.CONSUMER_GROUP
                ),
                "retryPolicy", Map.of(
                        "attempts", retryAttempts,
                        "initialDelayMs", retryDelayMs,
                        "multiplier", retryMultiplier
                ),
                "processedByGroup", repository.countProcessedByGroup()
        );
    }
}
