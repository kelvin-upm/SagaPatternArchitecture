package com.saga.inventory.controller;

import com.saga.inventory.domain.InventoryItem;
import com.saga.inventory.domain.Reservation;
import com.saga.inventory.service.InventoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST API for the Inventory Service.
 *
 * <p>Endpoints:
 * <ul>
 *   <li>{@code GET /api/inventory}                       — List all inventory items</li>
 *   <li>{@code GET /api/inventory/reservations/{orderId}} — List reservations for an order</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryService inventoryService;

    @GetMapping
    public ResponseEntity<List<InventoryItem>> getAllItems() {
        return ResponseEntity.ok(inventoryService.getAllItems());
    }

    @GetMapping("/reservations/{orderId}")
    public ResponseEntity<List<Reservation>> getReservations(@PathVariable UUID orderId) {
        return ResponseEntity.ok(inventoryService.getReservationsForOrder(orderId));
    }
}
