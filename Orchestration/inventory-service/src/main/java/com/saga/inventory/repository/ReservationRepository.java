package com.saga.inventory.repository;

import com.saga.inventory.domain.Reservation;
import com.saga.inventory.domain.ReservationStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ReservationRepository extends JpaRepository<Reservation, UUID> {
    List<Reservation> findByOrderIdAndStatus(UUID orderId, ReservationStatus status);
    boolean existsByOrderId(UUID orderId);
}
