package com.saga.inventory;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Inventory Service — Choreography Saga
 *
 * <p>Responsibilities:
 * <ul>
 *   <li>Listens to {@code payment.processed} events and reserves inventory for order items.</li>
 *   <li>Publishes {@code inventory.reserved} on success or {@code inventory.failed} on failure.</li>
 *   <li>Handles compensation by listening to {@code shipment.failed}, releasing reservations,
 *       and publishing {@code inventory.released}.</li>
 * </ul>
 *
 * <p>Seeded inventory is initialised on startup via {@link com.saga.inventory.init.DataInitializer}.
 */
@SpringBootApplication
public class InventoryServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(InventoryServiceApplication.class, args);
    }
}
