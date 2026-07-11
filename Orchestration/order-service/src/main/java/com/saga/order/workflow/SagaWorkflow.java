package com.saga.order.workflow;

import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;
import java.util.UUID;
import java.math.BigDecimal;
import java.util.List;

@WorkflowInterface
public interface SagaWorkflow {

    @WorkflowMethod
    void executeSaga(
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
