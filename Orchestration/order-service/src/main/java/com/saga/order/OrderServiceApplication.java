package com.saga.order;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Order Service — Orchestration Saga
 *
 * <p>This service serves a dual role:
 * <ol>
 *   <li><b>Order Manager</b>: Accepts client requests, persists {@code Order} entities,
 *       and exposes the query API.</li>
 *   <li><b>Saga Orchestrator</b>: Owns the full saga state machine. Sends explicit
 *       {@code EXECUTE} and {@code COMPENSATE} commands to participant services via Kafka
 *       and handles their replies to progress or roll back the saga.</li>
 * </ol>
 *
 * <p>Participant services (Payment, Inventory) are simple command-driven workers.
 * They have no knowledge of the overall saga — they only respond to commands.
 */
@SpringBootApplication
public class OrderServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(OrderServiceApplication.class, args);
    }
}
