package com.saga.inventory.event.inbound;

import java.math.BigDecimal;
import java.util.List;

/**
 * Received from the Payment Service when payment succeeds.
 * Triggers inventory reservation.
 */
public record PaymentProcessedEvent(
        String eventId,
        String orderId,
        String customerId,
        String paymentId,
        BigDecimal amount,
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
