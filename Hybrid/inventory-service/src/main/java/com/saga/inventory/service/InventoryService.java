package com.saga.inventory.service;

import com.saga.inventory.domain.InventoryItem;
import com.saga.inventory.domain.Reservation;
import com.saga.inventory.domain.ReservationStatus;
import com.saga.inventory.repository.InventoryItemRepository;
import com.saga.inventory.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Inventory Service — query-only facade.
 *
 * <p>In the redesigned Hybrid pattern, all inventory operations (reserve and
 * release) are handled by the Temporal {@code InventoryActivity} worker running
 * on the {@code inventory-task-queue}. This service class retains only the
 * read operations used by the REST controller for observability.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class InventoryService {

    private final InventoryItemRepository inventoryItemRepository;
    private final ReservationRepository reservationRepository;

    public List<InventoryItem> getAll() {
        return inventoryItemRepository.findAll();
    }

    public List<Reservation> getReservations(UUID orderId) {
        return reservationRepository.findByOrderIdAndStatus(orderId, ReservationStatus.RESERVED);
    }
}
