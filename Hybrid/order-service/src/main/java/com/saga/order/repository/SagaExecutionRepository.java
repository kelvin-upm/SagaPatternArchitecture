package com.saga.order.repository;

import com.saga.order.domain.SagaExecution;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface SagaExecutionRepository extends JpaRepository<SagaExecution, UUID> {
    Optional<SagaExecution> findByOrderId(UUID orderId);
}
