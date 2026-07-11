package com.saga.orchestrator.workflow;

import com.saga.orchestrator.activity.InventoryActivity;
import com.saga.orchestrator.activity.KafkaPublishActivity;
import com.saga.orchestrator.activity.PaymentActivity;
import io.temporal.activity.ActivityOptions;
import io.temporal.activity.LocalActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.failure.ActivityFailure;
import io.temporal.workflow.Async;
import io.temporal.workflow.Promise;
import io.temporal.workflow.Saga;
import io.temporal.workflow.Workflow;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

@Slf4j
public class FulfillmentWorkflowImpl implements FulfillmentWorkflow {

    // Reduced: 200ms → 400ms → 800ms (max 3s) instead of 1s → 2s → 4s → 8s → 10s.
    // Idempotency guards on both activities make 3 attempts sufficient.
    private final RetryOptions retryOptions = RetryOptions.newBuilder()
            .setInitialInterval(Duration.ofMillis(200))
            .setMaximumInterval(Duration.ofSeconds(3))
            .setBackoffCoefficient(2.0)
            .setMaximumAttempts(3)
            .build();

    // Downstream activities running on their respective queues.
    // scheduleToStartTimeout: fail fast if task sits in queue >5s (surfaces backlog pressure).
    // scheduleToCloseTimeout: hard outer deadline prevents zombie sagas.
    private final PaymentActivity paymentActivity = Workflow.newActivityStub(
            PaymentActivity.class,
            ActivityOptions.newBuilder()
                    .setTaskQueue("payment-task-queue")
                    .setScheduleToStartTimeout(Duration.ofSeconds(5))
                    .setStartToCloseTimeout(Duration.ofSeconds(15))
                    .setScheduleToCloseTimeout(Duration.ofSeconds(30))
                    .setRetryOptions(retryOptions)
                    .build());

    private final InventoryActivity inventoryActivity = Workflow.newActivityStub(
            InventoryActivity.class,
            ActivityOptions.newBuilder()
                    .setTaskQueue("inventory-task-queue")
                    .setScheduleToStartTimeout(Duration.ofSeconds(5))
                    .setStartToCloseTimeout(Duration.ofSeconds(15))
                    .setScheduleToCloseTimeout(Duration.ofSeconds(30))
                    .setRetryOptions(retryOptions)
                    .build());

    // Standard Activity: runs on order-task-queue. Reverted from Local Activity
    // to prevent blocking workflow worker threads and causing queue exhaustion when Kafka blocks.
    private final KafkaPublishActivity kafkaPublishActivity = Workflow.newActivityStub(
            KafkaPublishActivity.class,
            ActivityOptions.newBuilder()
                    .setTaskQueue("order-task-queue")
                    .setStartToCloseTimeout(Duration.ofSeconds(5))
                    .build());

    @Override
    public void executeFulfillment(String orderId, String customerId,
                                   BigDecimal totalAmount, List<WorkflowItem> items) {
        log.info("[ORCHESTRATOR-WORKFLOW] Starting fulfillment workflow for order {}", orderId);

        Saga.Options sagaOptions = new Saga.Options.Builder()
                .setParallelCompensation(false)
                .build();
        Saga saga = new Saga(sagaOptions);

        try {
            // Map workflow items to activity items
            List<PaymentActivity.WorkflowItem> paymentItems = items.stream()
                    .map(i -> new PaymentActivity.WorkflowItem(
                            i.getProductId(), i.getProductName(), i.getQuantity(), i.getPrice()))
                    .toList();

            List<InventoryActivity.WorkflowItem> inventoryItems = items.stream()
                    .map(i -> new InventoryActivity.WorkflowItem(
                            i.getProductId(), i.getProductName(), i.getQuantity(), i.getPrice()))
                    .toList();

            // Step 1: Execute Payment synchronously
            log.info("[ORCHESTRATOR-WORKFLOW] Executing Payment activity for order {}", orderId);
            PaymentActivity.PaymentResult paymentResult = paymentActivity.executePayment(
                    orderId, customerId, totalAmount, paymentItems
            );

            // Register compensation if payment succeeded
            if (paymentResult.isSuccess()) {
                saga.addCompensation(paymentActivity::compensatePayment,
                        orderId, customerId, paymentResult.getPaymentId());
            } else {
                throw new RuntimeException("Payment declined: " + paymentResult.getFailureReason());
            }

            // Step 2: Execute Inventory activity synchronously (only after payment succeeded)
            log.info("[ORCHESTRATOR-WORKFLOW] Executing Inventory activity for order {}", orderId);
            InventoryActivity.InventoryResult inventoryResult = inventoryActivity.executeInventory(
                    orderId, customerId, inventoryItems
            );

            // Register compensation if inventory succeeded
            if (inventoryResult.isSuccess()) {
                saga.addCompensation(inventoryActivity::compensateInventory,
                        orderId, customerId, inventoryResult.getReservationId());
            } else {
                throw new RuntimeException("Inventory reservation failed: " + inventoryResult.getFailureReason());
            }

            // Step 3: Notify Order Service of success via Kafka
            kafkaPublishActivity.publishCompleted(orderId, paymentResult.getPaymentId(), inventoryResult.getReservationId());
            log.info("[ORCHESTRATOR-WORKFLOW] Fulfillment successfully completed sequentially for order {}", orderId);

        } catch (Exception e) {
            String failureReason = getRootCauseMessage(e);
            log.warn("[ORCHESTRATOR-WORKFLOW] Fulfillment failed for order {}: {}. Initiating compensation...", orderId, failureReason);

            try {
                // Compensate (refund payment if executed)
                saga.compensate();
                log.info("[ORCHESTRATOR-WORKFLOW] Compensation completed successfully for order {}", orderId);
            } catch (Exception ce) {
                log.error("[ORCHESTRATOR-WORKFLOW] Critical error during saga compensation for order {}: {}", orderId, ce.getMessage());
            }

            // Notify Order Service of failure via Kafka
            kafkaPublishActivity.publishFailed(orderId, failureReason);
        }
    }

    private String getRootCauseMessage(Throwable throwable) {
        if (throwable instanceof ActivityFailure) {
            return throwable.getCause() != null ? throwable.getCause().getMessage() : throwable.getMessage();
        }
        return throwable.getMessage();
    }
}
