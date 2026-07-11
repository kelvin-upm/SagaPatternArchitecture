package com.saga.inventory.init;

import com.saga.inventory.domain.InventoryItem;
import com.saga.inventory.repository.InventoryItemRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Seeds the inventory database with sample products on application startup.
 *
 * <p>Runs only if the {@code inventory_items} table is empty, making it idempotent
 * across container restarts. In a production system, Flyway migrations would be used instead.
 *
 * <p>Seeded products use realistic identifiers (e.g., {@code product-001}) that match
 * the {@code productId} values expected in order requests during chaos experiments.
 */
@Component
@Order(1)
@Slf4j
@RequiredArgsConstructor
public class DataInitializer implements ApplicationRunner {

    private final InventoryItemRepository inventoryItemRepository;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (inventoryItemRepository.count() > 0) {
            log.info("[INVENTORY] Inventory already seeded ({} items). Skipping.",
                    inventoryItemRepository.count());
            return;
        }

        List<InventoryItem> items = List.of(
                item("product-001", "MacBook Pro 16-inch",  50),
                item("product-002", "iPhone 15 Pro",        100),
                item("product-003", "iPad Air 5th Gen",     75),
                item("product-004", "AirPods Pro (2nd Gen)", 200),
                item("product-005", "Apple Watch Series 9", 150),
                item("product-006", "Samsung Galaxy S24",   80),
                item("product-007", "Sony WH-1000XM5",      120),
                item("product-008", "Dell XPS 15",          40)
        );

        inventoryItemRepository.saveAll(items);
        log.info("[INVENTORY] Seeded {} inventory items.", items.size());
    }

    private static InventoryItem item(String productId, String name, int qty) {
        return InventoryItem.builder()
                .productId(productId)
                .productName(name)
                .availableQuantity(qty)
                .reservedQuantity(0)
                .build();
    }
}
