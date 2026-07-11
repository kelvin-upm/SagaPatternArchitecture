package com.saga.payment.repository;

import com.saga.payment.domain.Payment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA repository for {@link Payment} entities.
 */
public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    /** Look up a payment by its linked order ID (used during compensation). */
    Optional<Payment> findByOrderId(UUID orderId);
}
