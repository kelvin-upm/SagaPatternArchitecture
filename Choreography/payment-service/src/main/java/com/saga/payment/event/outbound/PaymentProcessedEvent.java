package com.saga.payment.event.outbound;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Published by the Payment Service when payment succeeds.
 * Items from the original order are forwarded so that the Inventory Service
 * can reserve stock without querying the Order Service.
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

    public static PaymentProcessedEvent of(
            String orderId, String customerId, String paymentId,
            BigDecimal amount, List<OrderItemData> items
    ) {
        return new PaymentProcessedEvent(
                UUID.randomUUID().toString(),
                orderId, customerId, paymentId, amount, items,
                Instant.now().toString()
        );
    }
}
