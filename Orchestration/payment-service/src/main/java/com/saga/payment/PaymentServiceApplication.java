package com.saga.payment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Payment Service — Orchestration Saga (Participant / Worker)
 *
 * <p>In the Orchestration pattern, this service is a simple command-driven worker.
 * It has <b>no knowledge</b> of the overall saga or of any other service.
 * It only:
 * <ol>
 *   <li>Receives {@code payment.command} messages from the Orchestrator.</li>
 *   <li>Executes the requested action (process payment or refund).</li>
 *   <li>Sends back a {@code payment.reply} with SUCCESS or FAILURE.</li>
 * </ol>
 */
@SpringBootApplication
public class PaymentServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(PaymentServiceApplication.class, args);
    }
}
