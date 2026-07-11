package com.saga.payment.controller;

import com.saga.payment.domain.Payment;
import com.saga.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController @RequestMapping("/api/payments") @RequiredArgsConstructor
public class PaymentController {
    private final PaymentService paymentService;

    @GetMapping public ResponseEntity<List<Payment>> getAll() { return ResponseEntity.ok(paymentService.getAll()); }

    @GetMapping("/order/{id}")
    public ResponseEntity<Payment> getByOrder(@PathVariable UUID id) {
        return paymentService.getByOrderId(id).map(ResponseEntity::ok).orElse(ResponseEntity.notFound().build());
    }
}
