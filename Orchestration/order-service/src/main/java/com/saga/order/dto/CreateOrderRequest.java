package com.saga.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

public record CreateOrderRequest(
        @NotBlank(message = "Customer ID is required") String customerId,
        @NotEmpty(message = "At least one item is required") @Valid List<OrderItemRequest> items
) {}
