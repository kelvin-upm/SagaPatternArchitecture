package com.saga.order.event.inbound;

/**
 * Received from the Inventory Service when one or more items cannot be reserved.
 * Triggers compensation: order → CANCELLED.
 */
public record InventoryFailedEvent(
        String eventId,
        String orderId,
        String customerId,
        String paymentId,
        String reason,
        String timestamp
) {}
