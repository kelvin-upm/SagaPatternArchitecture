package com.saga.inventory.domain;

import jakarta.persistence.*;
import lombok.*;

/**
 * Represents a product in the inventory catalogue.
 *
 * <p>Quantities are managed as two separate counters:
 * <ul>
 *   <li>{@code availableQuantity} — units ready to be reserved.</li>
 *   <li>{@code reservedQuantity}  — units currently held by active orders.</li>
 * </ul>
 */
@Entity
@Table(name = "inventory_items")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InventoryItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private java.util.UUID id;

    @Column(nullable = false, unique = true)
    private String productId;

    @Column(nullable = false)
    private String productName;

    @Column(nullable = false)
    private int availableQuantity;

    @Column(nullable = false)
    private int reservedQuantity;

    /**
     * Reserves the given quantity.
     * @throws IllegalStateException if insufficient stock is available.
     */
    public void reserve(int quantity) {
        if (availableQuantity < quantity) {
            throw new IllegalStateException(
                    "Insufficient stock for product %s: available=%d, requested=%d"
                            .formatted(productId, availableQuantity, quantity));
        }
        availableQuantity -= quantity;
        reservedQuantity += quantity;
    }

    /**
     * Releases previously reserved quantity back to available stock.
     */
    public void release(int quantity) {
        reservedQuantity -= quantity;
        availableQuantity += quantity;
    }
}
