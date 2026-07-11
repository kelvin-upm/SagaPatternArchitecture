package com.saga.order.workflow;

import com.saga.order.activity.OrderActivity;
import com.saga.order.activity.PaymentActivity;
import com.saga.order.activity.InventoryActivity;
import com.saga.order.domain.OrderStatus;
import com.saga.order.domain.SagaState;
import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.failure.ActivityFailure;
import io.temporal.workflow.Saga;
import io.temporal.workflow.Workflow;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

@Slf4j
public class SagaWorkflowImpl implements SagaWorkflow {

    private final OrderActivity orderActivity = Workflow.newActivityStub(
            OrderActivity.class,
            ActivityOptions.newBuilder()
                    .setTaskQueue("order-task-queue")
                    .setStartToCloseTimeout(Duration.ofSeconds(15))
                    .setRetryOptions(RetryOptions.newBuilder()
                            .setMaximumAttempts(3)
                            .build())
                    .build());

    private final PaymentActivity paymentActivity = Workflow.newActivityStub(
            PaymentActivity.class,
            ActivityOptions.newBuilder()
                    .setTaskQueue("payment-task-queue")
                    .setStartToCloseTimeout(Duration.ofSeconds(30))
                    .setRetryOptions(RetryOptions.newBuilder()
                            .setMaximumAttempts(3)
                            .build())
                    .build());

    private final InventoryActivity inventoryActivity = Workflow.newActivityStub(
            InventoryActivity.class,
            ActivityOptions.newBuilder()
                    .setTaskQueue("inventory-task-queue")
                    .setStartToCloseTimeout(Duration.ofSeconds(30))
                    .setRetryOptions(RetryOptions.newBuilder()
                            .setMaximumAttempts(3)
                            .build())
                    .build());

    @Override
    public void executeSaga(
            String orderId,
            String customerId,
            BigDecimal totalAmount,
            List<WorkflowItem> items) {

        Saga.Options sagaOptions = new Saga.Options.Builder().setParallelCompensation(false).build();
        Saga saga = new Saga(sagaOptions);

        try {
            // Consolidated Step: Start Saga and transition to PAYMENT_PENDING in one database transaction
            orderActivity.startSaga(orderId);

            // Step 1: Execute Payment
            PaymentActivity.PaymentResult paymentResult = paymentActivity.executePayment(orderId, customerId, totalAmount, items);
            
            if (paymentResult.isSuccess()) {
                // Consolidated Step: Save payment ID and transition order to INVENTORY_RESERVING and saga to INVENTORY_PENDING
                orderActivity.savePaymentResult(orderId, paymentResult.getPaymentId());
                
                // Add compensation for payment execution
                saga.addCompensation(paymentActivity::compensatePayment, orderId, customerId, paymentResult.getPaymentId());
            } else {
                throw new RuntimeException("Payment declined: " + paymentResult.getFailureReason());
            }

            // Step 2: Execute Inventory
            InventoryActivity.InventoryResult inventoryResult = inventoryActivity.executeInventory(orderId, customerId, items);
            
            if (inventoryResult.isSuccess()) {
                // Consolidated Step: Save reservation ID and transition order and saga to COMPLETED
                orderActivity.saveInventoryResult(orderId, inventoryResult.getReservationId());
            } else {
                throw new RuntimeException("Inventory reserving failed: " + inventoryResult.getFailureReason());
            }

        } catch (Exception e) {
            log.error("[TEMPORAL WORKFLOW] Saga failed for order {}: {}", orderId, e.getMessage());
            
            // Mark compensation start
            orderActivity.updateOrderAndSaga(orderId, OrderStatus.CANCELLING, SagaState.COMPENSATING_PAYMENT);
            
            // Trigger automatic compensation (refund)
            try {
                saga.compensate();
            } catch (Exception ce) {
                log.error("[TEMPORAL WORKFLOW] Compensation failed for order {}: {}", orderId, ce.getMessage());
            }
            
            // Finalize failed state
            orderActivity.markSagaFailed(orderId, e.getMessage());
            
            // Re-throw to fail workflow
            throw Workflow.wrap(e);
        }
    }
}
