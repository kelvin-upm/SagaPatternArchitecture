package com.saga.order.event.inbound;

/**
 * Event consumed from the {@code order.fulfillment.completed} Kafka topic
 * indicating that the Temporal Saga has successfully completed payment
 * charging and inventory reservation.
 */
public record FulfillmentCompletedEvent(
        String orderId,
        String paymentId,
        String reservationId,
        String timestamp) {}
