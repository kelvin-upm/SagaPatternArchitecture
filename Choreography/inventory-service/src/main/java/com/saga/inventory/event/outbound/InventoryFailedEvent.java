package com.saga.inventory.event.outbound;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by the Inventory Service when one or more items cannot be reserved.
 * Triggers compensation in the Payment Service (refund) and Order Service (cancel).
 */
public record InventoryFailedEvent(
        String eventId,
        String orderId,
        String customerId,
        String paymentId,
        String reason,
        String timestamp
) {
    public static InventoryFailedEvent of(
            String orderId, String customerId, String paymentId, String reason
    ) {
        return new InventoryFailedEvent(
                UUID.randomUUID().toString(),
                orderId, customerId, paymentId, reason,
                Instant.now().toString()
        );
    }
}
