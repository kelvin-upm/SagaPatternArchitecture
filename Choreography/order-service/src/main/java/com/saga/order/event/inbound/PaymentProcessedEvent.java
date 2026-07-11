package com.saga.order.event.inbound;

import java.math.BigDecimal;
import java.util.List;

/**
 * Received from the Payment Service when payment is successfully processed.
 * Triggers transition: PAYMENT_PROCESSING → PAYMENT_PROCESSED.
 *
 * <p>Items are forwarded from the original {@code order.created} payload so that
 * the Inventory Service can reserve stock without additional lookups.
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
