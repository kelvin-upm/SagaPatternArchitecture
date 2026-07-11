package com.saga.order.event.outbound;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Event published to the {@code order.lifecycle} Kafka topic when a new order
 * is accepted by the Order Service.
 *
 * <p>This replaces the previous {@code OrderCreatedEvent} published to
 * {@code order.created}. The Temporal FulfillmentWorkflow worker consumes
 * this event to start a new {@link com.saga.order.workflow.FulfillmentWorkflow}
 * instance for each order.
 */
public record OrderPlacedEvent(
        String orderId, String customerId, BigDecimal totalAmount,
        List<ItemData> items, String timestamp) {

    public record ItemData(String productId, String productName, int quantity, BigDecimal price) {}

    public static OrderPlacedEvent of(String orderId, String customerId,
                                      BigDecimal totalAmount, List<ItemData> items) {
        return new OrderPlacedEvent(orderId, customerId, totalAmount, items, Instant.now().toString());
    }
}
