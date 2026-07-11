package com.saga.payment.event.outbound;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Published by the Payment Service when a payment is refunded as part of
 * saga compensation (triggered by inventory.failed or shipment.failed).
 */
public record PaymentRefundedEvent(
        String eventId,
        String orderId,
        String customerId,
        String paymentId,
        BigDecimal amount,
        String reason,
        String timestamp
) {
    public static PaymentRefundedEvent of(
            String orderId, String customerId, String paymentId,
            BigDecimal amount, String reason
    ) {
        return new PaymentRefundedEvent(
                UUID.randomUUID().toString(),
                orderId, customerId, paymentId, amount, reason,
                Instant.now().toString()
        );
    }
}
