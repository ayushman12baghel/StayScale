package com.stayscale.core.outbox;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables the outbox relay poller and declares core Kafka topics with 3 partitions
 * keyed by {@code hotel_id}.
 */
@Configuration
@EnableScheduling
public class KafkaTopicConfig {

    @Bean
    public NewTopic bookingEventsTopic(
            @Value("${stayscale.kafka.booking-events-topic:stayscale.booking.events}") String topicName
    ) {
        return TopicBuilder.name(topicName)
                .partitions(3)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic bookingEventsDltTopic(
            @Value("${stayscale.kafka.booking-events-topic:stayscale.booking.events}") String topicName
    ) {
        return TopicBuilder.name(topicName + ".dlt")
                .partitions(3)
                .replicas(1)
                .build();
    }
}
