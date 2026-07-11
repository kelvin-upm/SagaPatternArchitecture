package com.saga.order.domain;

/**
 * Internal state machine for the Saga Orchestrator.
 *
 * <p>The orchestrator tracks this state independently of the Order status
 * so that compensation steps can be managed without ambiguity.
 *
 * <pre>
 * Happy path:
 *   STARTED → PAYMENT_PENDING → PAYMENT_SUCCEEDED
 *           → INVENTORY_PENDING → INVENTORY_SUCCEEDED → COMPLETED
 *
 * Compensation paths:
 *   PAYMENT_PENDING   + FAILURE → FAILED (nothing to compensate)
 *   INVENTORY_PENDING + FAILURE → COMPENSATING_PAYMENT → FAILED
 * </pre>
 */
public enum SagaState {
    STARTED,
    PAYMENT_PENDING,
    PAYMENT_SUCCEEDED,
    INVENTORY_PENDING,
    INVENTORY_SUCCEEDED,
    COMPLETED,
    COMPENSATING_PAYMENT,     // then refund payment
    FAILED                    // terminal; order is CANCELLED
}
