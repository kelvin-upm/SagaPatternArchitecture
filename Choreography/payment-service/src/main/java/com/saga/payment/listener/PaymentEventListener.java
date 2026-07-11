package com.saga.payment.listener;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.saga.payment.config.KafkaConfig;
import com.saga.payment.event.inbound.InventoryFailedEvent;
import com.saga.payment.event.inbound.OrderCreatedEvent;
import com.saga.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Kafka event listener for the Payment Service.
 *
 * <p>Listens to {@code order.created} to process payments, and
 * {@code inventory.failed} / {@code shipment.failed} to trigger refund compensation.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class PaymentEventListener {

    private final PaymentService paymentService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = KafkaConfig.ORDER_CREATED, groupId = "payment-service-group")
    public void onOrderCreated(ConsumerRecord<String, String> record) throws Exception {
        var event = objectMapper.readValue(record.value(), OrderCreatedEvent.class);
        log.debug("[PAYMENT-LISTENER] order.created received for order {}", event.orderId());
        paymentService.processPayment(event);
    }

    @KafkaListener(topics = KafkaConfig.INVENTORY_FAILED, groupId = "payment-service-group")
    public void onInventoryFailed(ConsumerRecord<String, String> record) throws Exception {
        var event = objectMapper.readValue(record.value(), InventoryFailedEvent.class);
        log.debug("[PAYMENT-LISTENER] inventory.failed received for order {}", event.orderId());
        paymentService.handleInventoryFailed(event);
    }

}
