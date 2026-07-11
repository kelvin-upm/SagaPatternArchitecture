package com.saga.inventory.domain;

import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Table(name = "inventory_items")
@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class InventoryItem {

    @Id @GeneratedValue(strategy = GenerationType.UUID) private UUID id;
    @Column(nullable = false, unique = true) private String productId;
    @Column(nullable = false) private String productName;
    @Column(nullable = false) private int availableQuantity;
    @Column(nullable = false) private int reservedQuantity;

    public void reserve(int qty) {
        if (availableQuantity < qty)
            throw new IllegalStateException("Insufficient stock for %s: available=%d, requested=%d"
                    .formatted(productId, availableQuantity, qty));
        availableQuantity -= qty;
        reservedQuantity  += qty;
    }

    public void release(int qty) {
        reservedQuantity  -= qty;
        availableQuantity += qty;
    }
}
