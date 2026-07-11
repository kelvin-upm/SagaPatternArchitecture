package com.saga.order.dto;

import com.saga.order.domain.Order;
import com.saga.order.domain.OrderStatus;
import com.saga.order.domain.SagaState;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Order response DTO — follows the Orchestration pattern by including
 * {@code sagaState} (from {@code saga_executions} table) instead of the
 * previous {@code sagaPhase} (from the removed {@code saga_instances} table).
 *
 * <p>The {@code orderStatus} progresses async after HTTP 201 is returned:
 * {@code PENDING → PAYMENT_PROCESSING → INVENTORY_RESERVING → COMPLETED}
 * or {@code CANCELLING → CANCELLED} on failure.
 */
public record OrderResponse(
        UUID orderId, String customerId, BigDecimal totalAmount,
        OrderStatus orderStatus, SagaState sagaState,
        LocalDateTime createdAt, LocalDateTime updatedAt) {

    public static OrderResponse from(Order order, SagaState sagaState) {
        return new OrderResponse(order.getId(), order.getCustomerId(),
                order.getTotalAmount(), order.getStatus(), sagaState,
                order.getCreatedAt(), order.getUpdatedAt());
    }
}
