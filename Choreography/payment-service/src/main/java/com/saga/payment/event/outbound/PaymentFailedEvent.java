package com.saga.payment.event.outbound;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by the Payment Service when payment is declined.
 * Triggers compensation in the Order Service (cancel order).
 */
public record PaymentFailedEvent(
        String eventId,
        String orderId,
        String customerId,
        String reason,
        String timestamp
) {
    public static PaymentFailedEvent of(String orderId, String customerId, String reason) {
        return new PaymentFailedEvent(
                UUID.randomUUID().toString(),
                orderId, customerId, reason,
                Instant.now().toString()
        );
    }
}
