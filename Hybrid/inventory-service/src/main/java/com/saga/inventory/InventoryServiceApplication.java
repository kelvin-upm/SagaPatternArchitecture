package com.saga.inventory;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Inventory Service — Hybrid Saga Pattern
 * Forward: reacts to payment.processed via choreography.
 * Compensation: responds to inventory.compensate command from the Saga Coordinator.
 */
@SpringBootApplication
public class InventoryServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(InventoryServiceApplication.class, args);
    }
}
