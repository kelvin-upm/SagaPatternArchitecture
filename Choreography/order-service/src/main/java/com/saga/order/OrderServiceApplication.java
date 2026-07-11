package com.saga.order;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Order Service — Choreography Saga
 *
 * <p>Responsibilities:
 * <ul>
 *   <li>Accepts order creation requests via REST API.</li>
 *   <li>Publishes {@code order.created} events to trigger the saga.</li>
 *   <li>Listens to downstream events (payment, inventory, shipment) to track order state.</li>
 *   <li>Performs no direct calls to other services — fully event-driven (choreography).</li>
 * </ul>
 *
 * <p>JDK 21 virtual threads are enabled via {@code spring.threads.virtual.enabled=true}
 * in {@code application.yml}, enabling high-throughput I/O without reactive boilerplate.
 */
@SpringBootApplication
public class OrderServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderServiceApplication.class, args);
    }
}
