package com.saga.order;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Order Service — Hybrid Saga Pattern
 *
 * <p>This service serves a dual role:
 * <ol>
 *   <li><b>Order Manager</b>: Accepts order requests and exposes the query API.</li>
 *   <li><b>Saga Coordinator</b>: Passively observes the choreography forward flow,
 *       recording key IDs (paymentId, reservationId) from forward events.
 *       <em>Only activates</em> when a failure is detected, at which point it switches
 *       to orchestration mode and sends explicit compensation commands.</li>
 * </ol>
 *
 * <p>This hybrid design means the Coordinator has <b>zero overhead on the happy path</b> —
 * it is not in the critical messaging chain during forward saga execution.
 */
@SpringBootApplication
public class OrderServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(OrderServiceApplication.class, args);
    }
}
