package com.saga.inventory.activity;

import com.saga.inventory.domain.*;
import com.saga.inventory.repository.InventoryItemRepository;
import com.saga.inventory.repository.ReservationRepository;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.util.*;

/**
 * Temporal activity interface and implementation for inventory operations.
 *
 * <p>Runs on the {@code inventory-task-queue} Temporal worker inside the
 * Inventory Service. Mirrors the Orchestration pattern's
 * {@code InventoryActivity} + {@code InventoryActivityImpl}.
 *
 * <p><b>Hybrid distinction:</b> In the previous Hybrid design, reservation was
 * triggered by a Kafka {@code payment.processed} event. Now it is called
 * directly by Temporal's {@code FulfillmentWorkflow} after {@code PaymentActivity}
 * succeeds — guaranteeing sequential, retryable execution with automatic
 * compensation if reservation fails.
 */
@ActivityInterface
public interface InventoryActivity {

    @ActivityMethod
    InventoryResult executeInventory(
            String orderId,
            String customerId,
            List<WorkflowItem> items);

    @ActivityMethod
    void compensateInventory(String orderId, String customerId, String reservationId);

    /** Mirrors {@link com.saga.order.workflow.FulfillmentWorkflow.WorkflowItem}. */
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

    // ─── Implementation ────────────────────────────────────────────────────────

    @Component
    @Slf4j
    @RequiredArgsConstructor
    class InventoryActivityImpl implements InventoryActivity {

        private final InventoryItemRepository inventoryItemRepository;
        private final ReservationRepository reservationRepository;

        @Override
        @Transactional
        public InventoryResult executeInventory(String orderId, String customerId,
                                                List<WorkflowItem> items) {
            UUID oId = UUID.fromString(orderId);

            // Idempotency check
            if (reservationRepository.existsByOrderId(oId)) {
                log.warn("[INVENTORY-ACTIVITY] Duplicate EXECUTE for order {}, skipping.", orderId);
                return new InventoryResult(true, "EXISTING_RESERVATION", null);
            }

            // Sort items by productId to ensure consistent lock order (prevents deadlocks)
            List<WorkflowItem> sortedItems = new ArrayList<>(items);
            sortedItems.sort(Comparator.comparing(WorkflowItem::getProductId));

            List<InventoryItem> toUpdate = new ArrayList<>();

            // Phase 1: validate all items
            for (var item : sortedItems) {
                Optional<InventoryItem> opt = inventoryItemRepository.findByProductId(item.getProductId());
                if (opt.isEmpty()) {
                    String reason = "Product not found: " + item.getProductId();
                    log.warn("[INVENTORY-ACTIVITY] Reservation failed for order {}: {}", orderId, reason);
                    return new InventoryResult(false, null, reason);
                }
                InventoryItem inv = opt.get();
                if (inv.getAvailableQuantity() < item.getQuantity()) {
                    String reason = "Insufficient stock for %s: available=%d, requested=%d"
                            .formatted(item.getProductId(), inv.getAvailableQuantity(), item.getQuantity());
                    log.warn("[INVENTORY-ACTIVITY] Reservation failed for order {}: {}", orderId, reason);
                    return new InventoryResult(false, null, reason);
                }
                toUpdate.add(inv);
            }

            // Phase 2: reserve all + create reservation records
            String groupId = UUID.randomUUID().toString();
            List<Reservation> reservations = new ArrayList<>();
            for (int i = 0; i < sortedItems.size(); i++) {
                toUpdate.get(i).reserve(sortedItems.get(i).getQuantity());
                inventoryItemRepository.save(toUpdate.get(i));
                reservations.add(Reservation.builder()
                        .orderId(oId).productId(sortedItems.get(i).getProductId())
                        .quantity(sortedItems.get(i).getQuantity())
                        .status(ReservationStatus.RESERVED).build());
            }
            reservationRepository.saveAll(reservations);
            log.info("[INVENTORY-ACTIVITY] Reserved {} item(s) for order {}", sortedItems.size(), orderId);
            return new InventoryResult(true, groupId, null);
        }

        @Override
        @Transactional
        public void compensateInventory(String orderId, String customerId, String reservationId) {
            UUID oId = UUID.fromString(orderId);
            List<Reservation> active = reservationRepository
                    .findByOrderIdAndStatus(oId, ReservationStatus.RESERVED);

            if (active.isEmpty()) {
                log.warn("[INVENTORY-ACTIVITY] No active reservations to release for order {}", orderId);
            } else {
                for (Reservation r : active) {
                    inventoryItemRepository.findByProductId(r.getProductId()).ifPresent(item -> {
                        item.release(r.getQuantity());
                        inventoryItemRepository.save(item);
                    });
                    r.setStatus(ReservationStatus.RELEASED);
                    reservationRepository.save(r);
                }
                log.info("[INVENTORY-ACTIVITY] Released {} reservation(s) for order {}", active.size(), orderId);
            }
        }
    }
}
