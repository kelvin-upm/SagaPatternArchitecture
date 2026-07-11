package com.saga.inventory.activity;

import com.saga.inventory.domain.*;
import com.saga.inventory.repository.InventoryItemRepository;
import com.saga.inventory.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@Slf4j
@RequiredArgsConstructor
public class InventoryActivityImpl implements InventoryActivity {

    private final InventoryItemRepository inventoryItemRepository;
    private final ReservationRepository reservationRepository;

    @Override
    @Transactional
    public InventoryResult executeInventory(
            String orderId,
            String customerId,
            List<WorkflowItem> items) {

        UUID oId = UUID.fromString(orderId);

        // Idempotency check
        if (reservationRepository.existsByOrderId(oId)) {
            log.warn("[INVENTORY-ACTIVITY] Duplicate EXECUTE command for order {}, skipping.", orderId);
            return new InventoryResult(true, "EXISTING_RESERVATION", null);
        }

        // Sort items by product ID alphabetically to ensure a consistent lock acquisition order and prevent deadlocks
        List<WorkflowItem> sortedItems = new ArrayList<>(items);
        sortedItems.sort(Comparator.comparing(WorkflowItem::getProductId));

        List<InventoryItem> toUpdate = new ArrayList<>();

        // Phase 1: validate all (pessimistic lock)
        for (var item : sortedItems) {
            Optional<InventoryItem> opt = inventoryItemRepository.findByProductIdForUpdate(item.getProductId());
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
                    .orderId(oId)
                    .productId(sortedItems.get(i).getProductId())
                    .quantity(sortedItems.get(i).getQuantity())
                    .status(ReservationStatus.RESERVED)
                    .build());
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
