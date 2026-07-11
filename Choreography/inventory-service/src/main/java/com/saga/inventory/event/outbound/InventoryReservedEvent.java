package com.saga.inventory.event.outbound;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Published by the Inventory Service when all items in an order are successfully reserved.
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

    public static InventoryReservedEvent of(
            String orderId, String customerId, String reservationId, List<ReservedItem> items
    ) {
        return new InventoryReservedEvent(
                UUID.randomUUID().toString(),
                orderId, customerId, reservationId, items,
                Instant.now().toString()
        );
    }
}
