package com.saga.order.domain;

/**
 * Order lifecycle statuses — driven by the Temporal FulfillmentWorkflow
 * via {@code OrderActivity} callbacks.
 *
 * <p>Mirrors the Orchestration pattern's {@code OrderStatus}.
 *
 * <p><b>Hybrid distinction:</b> The initial status is {@code PENDING} (not
 * {@code PAYMENT_PROCESSING}) because the HTTP endpoint returns immediately
 * before the Temporal workflow begins. The order transitions from {@code PENDING}
 * only once Temporal's {@code startSaga} activity fires.
 */
public enum OrderStatus {
    PENDING,              // Set on HTTP POST — client receives 201 immediately
    PAYMENT_PROCESSING,   // Temporal: PaymentActivity executing
    PAYMENT_PROCESSED,    // Temporal: PaymentActivity succeeded
    INVENTORY_RESERVING,  // Temporal: InventoryActivity executing
    INVENTORY_RESERVED,   // Temporal: InventoryActivity succeeded
    COMPLETED,            // Temporal: workflow completed successfully
    CANCELLING,           // Temporal: compensation in progress
    CANCELLED             // Temporal: saga failed and compensated
}
