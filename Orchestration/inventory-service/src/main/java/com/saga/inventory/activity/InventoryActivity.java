package com.saga.inventory.activity;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;
import java.math.BigDecimal;
import java.util.List;

@ActivityInterface
public interface InventoryActivity {

    @ActivityMethod
    InventoryResult executeInventory(
            String orderId,
            String customerId,
            List<WorkflowItem> items);

    @ActivityMethod
    void compensateInventory(String orderId, String customerId, String reservationId);

    class InventoryResult {
        private boolean success;
        private String reservationId;
        private String failureReason;

        public InventoryResult() {}

        public InventoryResult(boolean success, String reservationId, String failureReason) {
            this.success = success;
            this.reservationId = reservationId;
            this.failureReason = failureReason;
        }

        public boolean isSuccess() { return success; }
        public void setSuccess(boolean success) { this.success = success; }
        public String getReservationId() { return reservationId; }
        public void setReservationId(String reservationId) { this.reservationId = reservationId; }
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
