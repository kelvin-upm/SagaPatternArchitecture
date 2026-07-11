package com.saga.order.controller;

import com.saga.order.dto.CreateOrderRequest;
import com.saga.order.dto.OrderResponse;
import com.saga.order.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST API for the Order Service.
 *
 * <p>Endpoints:
 * <ul>
 *   <li>{@code POST /api/orders}     — Create a new order (initiates the saga)</li>
 *   <li>{@code GET  /api/orders/{id}} — Retrieve order status by ID</li>
 *   <li>{@code GET  /api/orders}      — List all orders</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(
            @Valid @RequestBody CreateOrderRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(orderService.createOrder(request));
    }

    @GetMapping("/{id}")
    public ResponseEntity<OrderResponse> getOrder(@PathVariable UUID id) {
        return ResponseEntity.ok(orderService.getOrder(id));
    }

    @GetMapping
    public ResponseEntity<List<OrderResponse>> getAllOrders() {
        return ResponseEntity.ok(orderService.getAllOrders());
    }
}
