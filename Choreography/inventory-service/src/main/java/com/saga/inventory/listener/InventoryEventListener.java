package com.saga.inventory.listener;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.saga.inventory.config.KafkaConfig;
import com.saga.inventory.event.inbound.PaymentProcessedEvent;
import com.saga.inventory.service.InventoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Kafka event listener for the Inventory Service.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class InventoryEventListener {

    private final InventoryService inventoryService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = KafkaConfig.PAYMENT_PROCESSED, groupId = "inventory-service-group")
    public void onPaymentProcessed(ConsumerRecord<String, String> record) throws Exception {
        var event = objectMapper.readValue(record.value(), PaymentProcessedEvent.class);
        log.debug("[INVENTORY-LISTENER] payment.processed for order {}", event.orderId());
        inventoryService.reserveInventory(event);
    }
}
