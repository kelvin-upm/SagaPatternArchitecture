package com.saga.payment.activity;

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

    class WorkflowItem {
        private String productId;
        private String productName;
        private int quantity;
        private BigDecimal price;

        public WorkflowItem() {}

        public WorkflowItem(String productId, String productName, int quantity, BigDecimal price) {
            this.productId = productId;
            this.productName = productName;
            this.quantity = quantity;
            this.price = price;
        }

        public String getProductId() { return productId; }
        public void setProductId(String productId) { this.productId = productId; }
        public String getProductName() { return productName; }
        public void setProductName(String productName) { this.productName = productName; }
        public int getQuantity() { return quantity; }
        public void setQuantity(int quantity) { this.quantity = quantity; }
        public BigDecimal getPrice() { return price; }
        public void setPrice(BigDecimal price) { this.price = price; }
    }
}
