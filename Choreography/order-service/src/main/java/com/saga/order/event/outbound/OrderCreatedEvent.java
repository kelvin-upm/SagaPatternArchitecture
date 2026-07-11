package com.saga.order.event.outbound;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Published by the Order Service when a new order is accepted.
 * This event initiates the Choreography Saga.
 *
 * <p>Items are included so that the Inventory Service can reserve stock
 * without querying the Order Service directly (decoupled choreography).
 */
public record OrderCreatedEvent(
        String eventId,
        String orderId,
        String customerId,
        BigDecimal totalAmount,
        List<OrderItemData> items,
        String timestamp
) {

    /**
     * Nested record representing a single line item within the event payload.
     */
    public record OrderItemData(
            String productId,
            String productName,
            int quantity,
            BigDecimal price
    ) {}

    public static OrderCreatedEvent of(
            String orderId,
            String customerId,
            BigDecimal totalAmount,
            List<OrderItemData> items
    ) {
        return new OrderCreatedEvent(
                UUID.randomUUID().toString(),
                orderId,
                customerId,
                totalAmount,
                items,
                Instant.now().toString()
        );
    }
}
