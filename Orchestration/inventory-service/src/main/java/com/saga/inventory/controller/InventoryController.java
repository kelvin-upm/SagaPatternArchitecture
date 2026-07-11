package com.saga.inventory.controller;

import com.saga.inventory.domain.*;
import com.saga.inventory.repository.InventoryItemRepository;
import com.saga.inventory.repository.ReservationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryItemRepository inventoryItemRepository;
    private final ReservationRepository reservationRepository;

    @GetMapping
    public ResponseEntity<List<InventoryItem>> getAll() {
        return ResponseEntity.ok(inventoryItemRepository.findAll());
    }

    @GetMapping("/reservations/{orderId}")
    public ResponseEntity<List<Reservation>> getReservations(@PathVariable UUID orderId) {
        return ResponseEntity.ok(reservationRepository.findByOrderIdAndStatus(orderId, ReservationStatus.RESERVED));
    }
}
