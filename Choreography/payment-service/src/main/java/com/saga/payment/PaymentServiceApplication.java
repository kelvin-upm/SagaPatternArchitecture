package com.saga.payment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Payment Service — Choreography Saga
 *
 * <p>Responsibilities:
 * <ul>
 *   <li>Listens to {@code order.created} events and processes payments.</li>
 *   <li>Publishes {@code payment.processed} on success or {@code payment.failed} on failure.</li>
 *   <li>Handles compensation by listening to {@code inventory.failed} and {@code shipment.failed}
 *       events, issuing refunds and publishing {@code payment.refunded}.</li>
 * </ul>
 *
 * <p>Payment is declined if the order amount exceeds the configurable threshold
 * ({@code payment.max-allowed-amount}), enabling controlled compensation testing.
 */
@SpringBootApplication
public class PaymentServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(PaymentServiceApplication.class, args);
    }
}
