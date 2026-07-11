package com.saga.orchestrator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Saga Orchestrator Application.
 *
 * <p>A standalone microservice that acts as the Temporal Workflow worker
 * coordinating the payment and inventory activities for order fulfillment.
 * Communicates with the Order Service purely via Kafka.
 */
@SpringBootApplication
public class SagaOrchestratorApplication {
    public static void main(String[] args) {
        SpringApplication.run(SagaOrchestratorApplication.class, args);
    }
}
