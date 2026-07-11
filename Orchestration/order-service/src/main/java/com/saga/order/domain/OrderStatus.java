package com.saga.order.domain;

/**
 * Order lifecycle statuses — driven by the Saga Orchestrator.
 * Transitions are applied by the orchestrator based on command replies.
 */
public enum OrderStatus {
    PENDING,
    PAYMENT_PROCESSING,
    PAYMENT_PROCESSED,
    INVENTORY_RESERVING,
    INVENTORY_RESERVED,
    COMPLETED,
    CANCELLING,   // compensation in progress
    CANCELLED
}
