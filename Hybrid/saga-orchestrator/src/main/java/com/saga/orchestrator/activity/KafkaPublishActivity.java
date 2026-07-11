package com.saga.orchestrator.activity;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.saga.orchestrator.config.KafkaConfig;
import com.saga.orchestrator.event.outbound.FulfillmentCompletedEvent;
import com.saga.orchestrator.event.outbound.FulfillmentFailedEvent;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;

@ActivityInterface
public interface KafkaPublishActivity {

    @ActivityMethod
    void publishCompleted(String orderId, String paymentId, String reservationId);

    @ActivityMethod
    void publishFailed(String orderId, String reason);

    // ─── Implementation ────────────────────────────────────────────────────────

    @Component
    @Slf4j
    @RequiredArgsConstructor
    class KafkaPublishActivityImpl implements KafkaPublishActivity {

        private final KafkaTemplate<String, Object> kafkaTemplate;
        private final ObjectMapper objectMapper;

        @Override
        public void publishCompleted(String orderId, String paymentId, String reservationId) {
            try {
                FulfillmentCompletedEvent event = new FulfillmentCompletedEvent(
                        orderId, paymentId, reservationId, Instant.now().toString());
                String json = objectMapper.writeValueAsString(event);
                kafkaTemplate.send(KafkaConfig.ORDER_FULFILLMENT_COMPLETED, orderId, json);
                log.info("[ORCHESTRATOR-ACTIVITY] Published order.fulfillment.completed for order {}", orderId);
            } catch (Exception e) {
                log.error("[ORCHESTRATOR-ACTIVITY] Failed to serialize completion event", e);
                throw new RuntimeException("Serialization failure", e);
            }
        }

        @Override
        public void publishFailed(String orderId, String reason) {
            try {
                FulfillmentFailedEvent event = new FulfillmentFailedEvent(
                        orderId, reason, Instant.now().toString());
                String json = objectMapper.writeValueAsString(event);
                kafkaTemplate.send(KafkaConfig.ORDER_FULFILLMENT_FAILED, orderId, json);
                log.warn("[ORCHESTRATOR-ACTIVITY] Published order.fulfillment.failed for order {}: {}", orderId, reason);
            } catch (Exception e) {
                log.error("[ORCHESTRATOR-ACTIVITY] Failed to serialize failure event", e);
                throw new RuntimeException("Serialization failure", e);
            }
        }
    }
}
