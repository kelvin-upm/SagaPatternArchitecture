package com.saga.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.*;

import java.math.BigDecimal;

/** Line item stored within an order. */
@Embeddable
@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class OrderItem {
    @Column(name = "product_id",   nullable = false) private String productId;
    @Column(name = "product_name", nullable = false) private String productName;
    @Column(name = "quantity",     nullable = false) private int quantity;
    @Column(name = "price",        nullable = false, precision = 10, scale = 2) private BigDecimal price;
}
