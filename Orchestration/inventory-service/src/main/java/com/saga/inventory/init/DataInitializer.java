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

/** Seeds sample inventory on first startup — identical to Choreography for fair comparison. */
@Component @Order(1) @Slf4j @RequiredArgsConstructor
public class DataInitializer implements ApplicationRunner {

    private final InventoryItemRepository repo;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (repo.count() > 0) {
            log.info("[INVENTORY] Already seeded ({} items). Skipping.", repo.count());
            return;
        }
        List<InventoryItem> items = List.of(
                item("product-001", "MacBook Pro 16-inch",   50),
                item("product-002", "iPhone 15 Pro",         100),
                item("product-003", "iPad Air 5th Gen",      75),
                item("product-004", "AirPods Pro (2nd Gen)", 200),
                item("product-005", "Apple Watch Series 9",  150),
                item("product-006", "Samsung Galaxy S24",    80),
                item("product-007", "Sony WH-1000XM5",       120),
                item("product-008", "Dell XPS 15",           40)
        );
        repo.saveAll(items);
        log.info("[INVENTORY] Seeded {} items.", items.size());
    }

    private static InventoryItem item(String id, String name, int qty) {
        return InventoryItem.builder().productId(id).productName(name)
                .availableQuantity(qty).reservedQuantity(0).build();
    }
}
