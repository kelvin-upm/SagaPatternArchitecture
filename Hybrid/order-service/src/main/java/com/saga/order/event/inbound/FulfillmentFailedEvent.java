package com.saga.order.event.inbound;

/**
 * Event consumed from the {@code order.fulfillment.failed} Kafka topic
 * indicating that the Temporal Saga has failed (either payment or inventory)
 * and has completed all necessary compensating rollbacks.
 */
public record FulfillmentFailedEvent(String orderId, String reason, String timestamp) {}
