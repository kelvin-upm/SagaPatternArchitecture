package com.saga.order.listener;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.saga.order.config.KafkaConfig;
import com.saga.order.event.inbound.*;
import com.saga.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Kafka event listener for the Order Service.
 *
 * <p>Each listener method receives a raw string payload (no type headers),
 * deserialises it to the expected inbound event record, and delegates to
 * {@link OrderService} for state transition handling.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class OrderEventListener {

    private final OrderService orderService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = KafkaConfig.PAYMENT_PROCESSED, groupId = "order-service-group")
    public void onPaymentProcessed(ConsumerRecord<String, String> record) throws Exception {
        var event = objectMapper.readValue(record.value(), PaymentProcessedEvent.class);
        log.debug("[ORDER-LISTENER] payment.processed for order {}", event.orderId());
        orderService.handlePaymentProcessed(event);
    }

    @KafkaListener(topics = KafkaConfig.PAYMENT_FAILED, groupId = "order-service-group")
    public void onPaymentFailed(ConsumerRecord<String, String> record) throws Exception {
        var event = objectMapper.readValue(record.value(), PaymentFailedEvent.class);
        log.debug("[ORDER-LISTENER] payment.failed for order {}", event.orderId());
        orderService.handlePaymentFailed(event);
    }

    @KafkaListener(topics = KafkaConfig.INVENTORY_RESERVED, groupId = "order-service-group")
    public void onInventoryReserved(ConsumerRecord<String, String> record) throws Exception {
        var event = objectMapper.readValue(record.value(), InventoryReservedEvent.class);
        log.debug("[ORDER-LISTENER] inventory.reserved for order {}", event.orderId());
        orderService.handleInventoryReserved(event);
    }

    @KafkaListener(topics = KafkaConfig.INVENTORY_FAILED, groupId = "order-service-group")
    public void onInventoryFailed(ConsumerRecord<String, String> record) throws Exception {
        var event = objectMapper.readValue(record.value(), InventoryFailedEvent.class);
        log.debug("[ORDER-LISTENER] inventory.failed for order {}", event.orderId());
        orderService.handleInventoryFailed(event);
    }


}
