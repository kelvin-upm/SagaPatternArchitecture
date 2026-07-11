package com.saga.order.activity;

import com.saga.order.workflow.SagaWorkflow;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;
import java.util.List;

@ActivityInterface
public interface InventoryActivity {

    @ActivityMethod
    InventoryResult executeInventory(
            String orderId,
            String customerId,
            List<SagaWorkflow.WorkflowItem> items);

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
}
