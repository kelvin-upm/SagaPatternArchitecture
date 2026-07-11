package com.saga.payment.event.inbound;

import java.math.BigDecimal;
import java.util.List;

/**
 * Received from the Order Service when a new order is submitted.
 * Triggers payment processing in the Choreography Saga.
 */
public record OrderCreatedEvent(
        String eventId,
        String orderId,
        String customerId,
        BigDecimal totalAmount,
        List<OrderItemData> items,
        String timestamp
) {
    public record OrderItemData(
            String productId,
            String productName,
            int quantity,
            BigDecimal price
    ) {}
}
