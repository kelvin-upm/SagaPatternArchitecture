package com.saga.inventory.controller;

import com.saga.inventory.domain.*;
import com.saga.inventory.service.InventoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController @RequestMapping("/api/inventory") @RequiredArgsConstructor
public class InventoryController {
    private final InventoryService inventoryService;

    @GetMapping public ResponseEntity<List<InventoryItem>> getAll() { return ResponseEntity.ok(inventoryService.getAll()); }

    @GetMapping("/reservations/{orderId}")
    public ResponseEntity<List<Reservation>> getReservations(@PathVariable UUID orderId) {
        return ResponseEntity.ok(inventoryService.getReservations(orderId));
    }
}
