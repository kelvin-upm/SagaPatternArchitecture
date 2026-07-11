package com.saga.order.activity;

import com.saga.order.workflow.SagaWorkflow;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;
import java.math.BigDecimal;
import java.util.List;

@ActivityInterface
public interface PaymentActivity {

    @ActivityMethod
    PaymentResult executePayment(
            String orderId,
            String customerId,
            BigDecimal amount,
            List<SagaWorkflow.WorkflowItem> items);

    @ActivityMethod
    void compensatePayment(String orderId, String customerId, String paymentId);

    class PaymentResult {
        private boolean success;
        private String paymentId;
        private String failureReason;

        public PaymentResult() {}

        public PaymentResult(boolean success, String paymentId, String failureReason) {
            this.success = success;
            this.paymentId = paymentId;
            this.failureReason = failureReason;
        }

        public boolean isSuccess() { return success; }
        public void setSuccess(boolean success) { this.success = success; }
        public String getPaymentId() { return paymentId; }
        public void setPaymentId(String paymentId) { this.paymentId = paymentId; }
        public String getFailureReason() { return failureReason; }
        public void setFailureReason(String failureReason) { this.failureReason = failureReason; }
    }
}
