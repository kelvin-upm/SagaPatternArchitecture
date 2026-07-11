package com.saga.order.event.inbound;

/**
 * Received from the Payment Service when payment fails.
 * Triggers compensation: order → CANCELLED.
 */
public record PaymentFailedEvent(
        String eventId,
        String orderId,
        String customerId,
        String reason,
        String timestamp
) {}
