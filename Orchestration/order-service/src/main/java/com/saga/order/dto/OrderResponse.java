package com.saga.order.dto;

import com.saga.order.domain.Order;
import com.saga.order.domain.OrderStatus;
import com.saga.order.domain.SagaState;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public record OrderResponse(
        UUID orderId,
        String customerId,
        BigDecimal totalAmount,
        OrderStatus orderStatus,
        SagaState sagaState,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static OrderResponse from(Order order, SagaState sagaState) {
        return new OrderResponse(order.getId(), order.getCustomerId(),
                order.getTotalAmount(), order.getStatus(), sagaState,
                order.getCreatedAt(), order.getUpdatedAt());
    }
}
