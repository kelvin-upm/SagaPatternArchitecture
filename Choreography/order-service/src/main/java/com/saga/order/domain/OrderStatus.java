package com.saga.order.domain;

/**
 * Represents the state machine of an order within the Choreography Saga.
 *
 * <pre>
 * State Transition — Happy Path:
 *   PENDING → PAYMENT_PROCESSING → PAYMENT_PROCESSED
 *           → INVENTORY_RESERVING → INVENTORY_RESERVED → COMPLETED
 *
 * State Transition — Compensation:
 *   * → CANCELLED  (triggered by payment.failed or inventory.failed)
 * </pre>
 */
public enum OrderStatus {
    PENDING,
    PAYMENT_PROCESSING,
    PAYMENT_PROCESSED,
    INVENTORY_RESERVING,
    INVENTORY_RESERVED,
    COMPLETED,
    CANCELLED
}
