package com.saga.orchestrator.listener;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.saga.orchestrator.config.KafkaConfig;
import com.saga.orchestrator.event.inbound.OrderPlacedEvent;
import com.saga.orchestrator.workflow.FulfillmentWorkflow;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

@Component
@Slf4j
@RequiredArgsConstructor
public class OrchestratorListener {

    private final WorkflowClient workflowClient;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = KafkaConfig.ORDER_LIFECYCLE, groupId = "hybrid-orchestrator-group")
    public void handleOrderPlaced(String payload) {
        log.info("[ORCHESTRATOR-LISTENER] Received order.lifecycle event payload: {}", payload);

        try {
            OrderPlacedEvent event = objectMapper.readValue(payload, OrderPlacedEvent.class);
            log.info("[ORCHESTRATOR-LISTENER] Deserialized order: {}", event.orderId());

            // Map event items to workflow items
            List<FulfillmentWorkflow.WorkflowItem> workflowItems = event.items().stream()
                    .map(i -> new FulfillmentWorkflow.WorkflowItem(
                            i.productId(), i.productName(), i.quantity(), i.price()))
                    .toList();

            // Configure Workflow Options (ID matches order UUID).
            // workflowExecutionTimeout: hard cap on saga lifetime — prevents history bloat in
            // postgres-temporal and ensures Temporal GC cleans up completed workflows promptly.
            WorkflowOptions options = WorkflowOptions.newBuilder()
                    .setTaskQueue("order-task-queue")
                    .setWorkflowId(event.orderId())
                    .setWorkflowExecutionTimeout(Duration.ofSeconds(60))
                    .setWorkflowRunTimeout(Duration.ofSeconds(60))
                    .build();

            // Create workflow stub
            FulfillmentWorkflow workflow = workflowClient.newWorkflowStub(FulfillmentWorkflow.class, options);

            // Execute Workflow Asynchronously
            WorkflowClient.start(workflow::executeFulfillment,
                    event.orderId(), event.customerId(), event.totalAmount(), workflowItems);

            log.info("[ORCHESTRATOR-LISTENER] Successfully triggered Temporal FulfillmentWorkflow for order {}", event.orderId());

        } catch (Exception e) {
            log.error("[ORCHESTRATOR-LISTENER] Failed to process order placed event: {}", e.getMessage(), e);
        }
    }
}
