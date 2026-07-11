package com.saga.order.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

/**
 * A single line item within a create-order request.
 */
public record OrderItemRequest(
        @NotBlank(message = "Product ID is required")
        String productId,

        @NotBlank(message = "Product name is required")
        String productName,

        @Min(value = 1, message = "Quantity must be at least 1")
        int quantity,

        @NotNull(message = "Price is required")
        @DecimalMin(value = "0.01", message = "Price must be greater than 0")
        BigDecimal price
) {}
