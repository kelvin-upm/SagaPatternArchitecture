package com.saga.payment.event.inbound;

/**
 * Received from the Inventory Service when reservation fails.
 * Triggers payment compensation (refund).
 */
public record InventoryFailedEvent(
        String eventId,
        String orderId,
        String customerId,
        String paymentId,
        String reason,
        String timestamp
) {}
