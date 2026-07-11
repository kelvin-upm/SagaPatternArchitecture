package com.saga.orchestrator.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Kafka configuration for the Saga Orchestrator.
 *
 * <p>Defines outbound and inbound topics for order fulfillment status updates.
 */
@Configuration
public class KafkaConfig {

    public static final String ORDER_LIFECYCLE = "order.lifecycle";
    public static final String ORDER_FULFILLMENT_COMPLETED = "order.fulfillment.completed";
    public static final String ORDER_FULFILLMENT_FAILED = "order.fulfillment.failed";

    @Bean
    public NewTopic orderLifecycleTopic() {
        return TopicBuilder.name(ORDER_LIFECYCLE)
                .partitions(3)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic orderFulfillmentCompletedTopic() {
        return TopicBuilder.name(ORDER_FULFILLMENT_COMPLETED)
                .partitions(3)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic orderFulfillmentFailedTopic() {
        return TopicBuilder.name(ORDER_FULFILLMENT_FAILED)
                .partitions(3)
                .replicas(1)
                .build();
    }
}
