package com.saga.orchestrator.activity;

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
            List<WorkflowItem> items);

    @ActivityMethod
    void compensatePayment(String orderId, String customerId, String paymentId);

    class WorkflowItem {
        private String productId;
        private String productName;
        private int quantity;
        private BigDecimal price;

        public WorkflowItem() {}
        public WorkflowItem(String productId, String productName, int quantity, BigDecimal price) {
            this.productId = productId; this.productName = productName;
            this.quantity = quantity; this.price = price;
        }
        public String getProductId() { return productId; }
        public void setProductId(String p) { this.productId = p; }
        public String getProductName() { return productName; }
        public void setProductName(String p) { this.productName = p; }
        public int getQuantity() { return quantity; }
        public void setQuantity(int q) { this.quantity = q; }
        public BigDecimal getPrice() { return price; }
        public void setPrice(BigDecimal p) { this.price = p; }
    }

    class PaymentResult {
        private boolean success;
        private String paymentId;
        private String failureReason;

        public PaymentResult() {}
        public PaymentResult(boolean success, String paymentId, String failureReason) {
            this.success = success; this.paymentId = paymentId; this.failureReason = failureReason;
        }
        public boolean isSuccess() { return success; }
        public void setSuccess(boolean s) { this.success = s; }
        public String getPaymentId() { return paymentId; }
        public void setPaymentId(String p) { this.paymentId = p; }
        public String getFailureReason() { return failureReason; }
        public void setFailureReason(String f) { this.failureReason = f; }
    }
}
