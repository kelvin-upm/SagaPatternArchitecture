package com.saga.orchestrator.workflow;

import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

import java.math.BigDecimal;
import java.util.List;

@WorkflowInterface
public interface FulfillmentWorkflow {

    @WorkflowMethod
    void executeFulfillment(
            String orderId,
            String customerId,
            BigDecimal totalAmount,
            List<WorkflowItem> items);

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
}
