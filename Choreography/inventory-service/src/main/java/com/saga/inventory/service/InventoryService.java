package com.saga.inventory.service;

import com.saga.inventory.config.KafkaConfig;
import com.saga.inventory.domain.InventoryItem;
import com.saga.inventory.domain.Reservation;
import com.saga.inventory.domain.ReservationStatus;
import com.saga.inventory.event.inbound.PaymentProcessedEvent;
import com.saga.inventory.event.outbound.InventoryFailedEvent;
import com.saga.inventory.event.outbound.InventoryReservedEvent;
import com.saga.inventory.repository.InventoryItemRepository;
import com.saga.inventory.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Core business logic for inventory reservation and release.
 *
 * <p><b>Happy path</b>: On receiving {@code payment.processed}, all order items are
 * checked against available stock. If all items are available, quantities are atomically
 * reserved, reservation records are created, and {@code inventory.reserved} is published.
 *
 * <p><b>Compensation</b>: On receiving {@code shipment.failed}, active reservations
 * for the order are released back to available stock and {@code inventory.released} is published.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class InventoryService {

    private final InventoryItemRepository inventoryItemRepository;
    private final ReservationRepository reservationRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    // ── Saga Step: Reserve Inventory ──────────────────────────────────────────

    @Transactional
    public void reserveInventory(PaymentProcessedEvent event) {
        UUID orderId = UUID.fromString(event.orderId());

        // Idempotency: skip if already processed
        if (reservationRepository.existsByOrderId(orderId)) {
            log.warn("[INVENTORY] Duplicate payment.processed for order {}, skipping.", event.orderId());
            return;
        }

        List<PaymentProcessedEvent.OrderItemData> items = event.items();
        List<InventoryItem> itemsToUpdate = new ArrayList<>();
        List<Reservation> reservations = new ArrayList<>();

        // Phase 1: validate all items before mutating any state
        for (PaymentProcessedEvent.OrderItemData item : items) {
            Optional<InventoryItem> opt = inventoryItemRepository.findByProductId(item.productId());
            if (opt.isEmpty()) {
                publishInventoryFailed(event, "Product not found: " + item.productId());
                return;
            }
            InventoryItem invItem = opt.get();
            if (invItem.getAvailableQuantity() < item.quantity()) {
                publishInventoryFailed(event,
                        "Insufficient stock for %s: available=%d, requested=%d"
                                .formatted(item.productId(), invItem.getAvailableQuantity(), item.quantity()));
                return;
            }
            itemsToUpdate.add(invItem);
        }

        // Phase 2: atomically reserve all items
        String groupReservationId = UUID.randomUUID().toString();
        List<InventoryReservedEvent.ReservedItem> reservedItems = new ArrayList<>();

        for (int i = 0; i < items.size(); i++) {
            PaymentProcessedEvent.OrderItemData item = items.get(i);
            InventoryItem invItem = itemsToUpdate.get(i);
            invItem.reserve(item.quantity());
            inventoryItemRepository.save(invItem);

            reservations.add(Reservation.builder()
                    .orderId(orderId)
                    .productId(item.productId())
                    .quantity(item.quantity())
                    .status(ReservationStatus.RESERVED)
                    .build());

            reservedItems.add(new InventoryReservedEvent.ReservedItem(item.productId(), item.quantity()));
        }
        reservationRepository.saveAll(reservations);

        log.info("[INVENTORY] Reserved {} item(s) for order {}", items.size(), event.orderId());

        InventoryReservedEvent outEvent = InventoryReservedEvent.of(
                event.orderId(), event.customerId(), groupReservationId, reservedItems);
        kafkaTemplate.send(KafkaConfig.INVENTORY_RESERVED, event.orderId(), outEvent);
        log.info("[INVENTORY] Published inventory.reserved for order {}", event.orderId());
    }



    // ── Helpers ───────────────────────────────────────────────────────────────

    private void publishInventoryFailed(PaymentProcessedEvent event, String reason) {
        log.warn("[INVENTORY] Reservation failed for order {}: {}", event.orderId(), reason);
        InventoryFailedEvent failEvent = InventoryFailedEvent.of(
                event.orderId(), event.customerId(), event.paymentId(), reason);
        kafkaTemplate.send(KafkaConfig.INVENTORY_FAILED, event.orderId(), failEvent);
        log.info("[INVENTORY] Published inventory.failed for order {}", event.orderId());
    }

    public List<InventoryItem> getAllItems() {
        return inventoryItemRepository.findAll();
    }

    public List<Reservation> getReservationsForOrder(UUID orderId) {
        return reservationRepository.findByOrderIdAndStatus(orderId, ReservationStatus.RESERVED);
    }
}
