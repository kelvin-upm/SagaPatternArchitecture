package com.saga.orchestrator.event.inbound;

import java.math.BigDecimal;
import java.util.List;

/**
 * Event consumed by the Saga Orchestrator from the {@code order.lifecycle}
 * Kafka topic, representing a newly placed order ready for fulfillment.
 */
public record OrderPlacedEvent(
        String orderId,
        String customerId,
        BigDecimal totalAmount,
        List<ItemData> items,
        String timestamp) {

    public record ItemData(
            String productId,
            String productName,
            int quantity,
            BigDecimal price) {}
}
