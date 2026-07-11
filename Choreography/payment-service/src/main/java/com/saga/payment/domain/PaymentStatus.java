package com.saga.payment.domain;

/**
 * Lifecycle states of a payment record.
 */
public enum PaymentStatus {
    PROCESSING,
    COMPLETED,
    FAILED,
    REFUNDED
}
