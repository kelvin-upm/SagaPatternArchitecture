package com.saga.payment.service;

import com.saga.payment.domain.Payment;
import com.saga.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Payment Service — query-only facade.
 *
 * <p>In the redesigned Hybrid pattern, all payment processing (charge and
 * refund) is handled by the Temporal {@code PaymentActivity} worker running
 * on the {@code payment-task-queue}. This service class retains only the
 * read operations used by the REST controller for observability.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository paymentRepository;

    public List<Payment> getAll() {
        return paymentRepository.findAll();
    }

    public Optional<Payment> getByOrderId(UUID orderId) {
        return paymentRepository.findByOrderId(orderId);
    }
}
