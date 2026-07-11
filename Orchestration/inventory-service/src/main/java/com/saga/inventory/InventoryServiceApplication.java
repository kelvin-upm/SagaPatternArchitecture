package com.saga.inventory;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Inventory Service — Orchestration Saga (Participant / Worker)
 *
 * <p>Command-driven worker. Receives {@code inventory.command} from the Orchestrator,
 * reserves or releases stock, then replies via {@code inventory.reply}.
 * Has no knowledge of payment, shipping, or the overall saga flow.
 */
@SpringBootApplication
public class InventoryServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(InventoryServiceApplication.class, args);
    }
}
