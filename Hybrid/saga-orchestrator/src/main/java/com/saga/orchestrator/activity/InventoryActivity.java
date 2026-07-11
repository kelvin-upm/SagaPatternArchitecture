package com.saga.orchestrator.activity;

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

    class InventoryResult {
        private boolean success;
        private String reservationId;
        private String failureReason;

        public InventoryResult() {}
        public InventoryResult(boolean success, String reservationId, String failureReason) {
            this.success = success; this.reservationId = reservationId; this.failureReason = failureReason;
        }
        public boolean isSuccess() { return success; }
        public void setSuccess(boolean s) { this.success = s; }
        public String getReservationId() { return reservationId; }
        public void setReservationId(String r) { this.reservationId = r; }
        public String getFailureReason() { return failureReason; }
        public void setFailureReason(String f) { this.failureReason = f; }
    }
}
