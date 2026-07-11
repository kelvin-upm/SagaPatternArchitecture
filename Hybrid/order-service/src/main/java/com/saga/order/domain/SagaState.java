package com.saga.order.domain;

/**
 * Internal state machine for the Hybrid Saga's Temporal FulfillmentWorkflow.
 *
 * <p>Mirrors the Orchestration pattern's {@code SagaState}. The workflow
 * progresses this state in response to activity outcomes.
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
 *
 * <p><b>Hybrid distinction vs. Orchestration:</b> In the Orchestration pattern
 * the workflow is triggered synchronously on HTTP POST. In the Hybrid pattern,
 * the workflow is triggered asynchronously from a Kafka {@code order.lifecycle}
 * event — the Order Service already returned HTTP 201 to the client before
 * this state machine even starts.
 */
public enum SagaState {
    STARTED,
    PAYMENT_PENDING,
    PAYMENT_SUCCEEDED,
    INVENTORY_PENDING,
    INVENTORY_SUCCEEDED,
    COMPLETED,
    COMPENSATING_PAYMENT,  // Temporal compensates: refunds payment
    FAILED                 // Terminal; order is CANCELLED
}
