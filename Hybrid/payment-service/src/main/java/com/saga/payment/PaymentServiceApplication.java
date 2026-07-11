package com.saga.payment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Payment Service — Hybrid Saga Pattern
 *
 * <p>Operates in two modes:
 * <ol>
 *   <li><b>Choreography mode</b>: Listens for {@code order.created} domain events and
 *       publishes {@code payment.processed} or {@code payment.failed} events autonomously.</li>
 *   <li><b>Compensation mode</b>: Listens for {@code payment.compensate} commands from
 *       the Saga Coordinator (only issued on failures) and publishes a
 *       {@code payment.compensated} acknowledgement.</li>
 * </ol>
 */
@SpringBootApplication
public class PaymentServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(PaymentServiceApplication.class, args);
    }
}
