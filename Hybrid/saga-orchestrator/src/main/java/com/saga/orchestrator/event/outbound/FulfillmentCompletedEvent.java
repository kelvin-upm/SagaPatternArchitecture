package com.saga.orchestrator.event.outbound;

/**
 * Event published to {@code order.fulfillment.completed} topic.
 */
public record FulfillmentCompletedEvent(
        String orderId,
        String paymentId,
        String reservationId,
        String timestamp) {}
