package com.saga.orchestrator.event.outbound;

/**
 * Event published to {@code order.fulfillment.failed} topic.
 */
public record FulfillmentFailedEvent(
        String orderId,
        String reason,
        String timestamp) {}
