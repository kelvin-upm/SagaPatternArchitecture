package com.saga.order.event.inbound;

import java.util.List;

/**
 * Received from the Inventory Service when all requested items are successfully reserved.
 * Triggers transition: PAYMENT_PROCESSED → INVENTORY_RESERVED → COMPLETED.
 */
public record InventoryReservedEvent(
        String eventId,
        String orderId,
        String customerId,
        String reservationId,
        List<ReservedItem> items,
        String timestamp
) {
    public record ReservedItem(String productId, int quantity) {}
}
