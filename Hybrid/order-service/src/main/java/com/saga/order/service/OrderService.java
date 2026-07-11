package com.saga.order.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.saga.order.config.KafkaConfig;
import com.saga.order.domain.*;
import com.saga.order.dto.*;
import com.saga.order.event.inbound.FulfillmentCompletedEvent;
import com.saga.order.event.inbound.FulfillmentFailedEvent;
import com.saga.order.event.outbound.OrderPlacedEvent;
import com.saga.order.repository.OrderRepository;
import com.saga.order.repository.SagaExecutionRepository;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Order Service — Pure Choreography Ingestor.
 *
 * <p>Under this decoupled hybrid model, the Order Service has <b>zero</b> Temporal SDK
 * dependencies. It behaves as a pure choreographed participant:
 * <ol>
 *   <li>Saves new orders in <code>PENDING</code> status.</li>
 *   <li>Initializes the <code>saga_executions</code> record as <code>STARTED</code>.</li>
 *   <li>Publishes an <code>OrderPlacedEvent</code> to the <code>order.lifecycle</code> Kafka topic.</li>
 *   <li>Returns <code>HTTP 201 Created</code> immediately.</li>
 * </ol>
 *
 * <p>Fulfillment completion and rollback are driven asynchronously by an external
 * Temporal orchestrator. The Order Service simply consumes status events from Kafka
 * to update the local database.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final SagaExecutionRepository sagaExecutionRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;

    @PostConstruct
    public void initMetrics() {
        meterRegistry.gauge("saga_zombie_count", this, service -> service.countZombieSagas());
    }

    private double countZombieSagas() {
        LocalDateTime cutoff = LocalDateTime.now().minusSeconds(30);
        return orderRepository.countByStatusNotInAndCreatedAtBefore(
                List.of(OrderStatus.COMPLETED, OrderStatus.CANCELLED), cutoff);
    }

    @Transactional
    public OrderResponse createOrder(CreateOrderRequest request) {
        BigDecimal total = request.items().stream()
                .map(i -> i.price().multiply(BigDecimal.valueOf(i.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<OrderItem> items = request.items().stream()
                .map(i -> OrderItem.builder()
                        .productId(i.productId()).productName(i.productName())
                        .quantity(i.quantity()).price(i.price()).build())
                .toList();

        // 1. Save order as PENDING
        Order order = orderRepository.save(Order.builder()
                .customerId(request.customerId()).totalAmount(total)
                .status(OrderStatus.PENDING).items(items).build());

        // 2. Initialize SagaExecution as STARTED (in the same transaction)
        sagaExecutionRepository.save(SagaExecution.builder()
                .orderId(order.getId())
                .state(SagaState.STARTED)
                .build());

        // Increment Micrometer counter for starting saga
        meterRegistry.counter("saga_started_total").increment();

        // 3. Publish OrderPlacedEvent to Kafka topic order.lifecycle (choreography edge)
        List<OrderPlacedEvent.ItemData> eventItems = items.stream()
                .map(i -> new OrderPlacedEvent.ItemData(
                        i.getProductId(), i.getProductName(), i.getQuantity(), i.getPrice()))
                .toList();
        OrderPlacedEvent event = OrderPlacedEvent.of(
                order.getId().toString(), order.getCustomerId(), total, eventItems);
        kafkaTemplate.send(KafkaConfig.ORDER_LIFECYCLE, order.getId().toString(), event);
        log.info("[ORDER-SERVICE] Order {} saved as PENDING. Published order.lifecycle event.", order.getId());

        return OrderResponse.from(order, SagaState.STARTED);
    }

    @KafkaListener(topics = "order.fulfillment.completed", groupId = "hybrid-order-group")
    @Transactional
    public void handleFulfillmentCompleted(String payload) {
        try {
            FulfillmentCompletedEvent event = objectMapper.readValue(payload, FulfillmentCompletedEvent.class);
            UUID orderId = UUID.fromString(event.orderId());
            log.info("[ORDER-SERVICE] Received fulfillment.completed for order {}", orderId);

            orderRepository.findById(orderId).ifPresentOrElse(order -> {
                order.setStatus(OrderStatus.COMPLETED);
                orderRepository.save(order);
                log.info("[ORDER-SERVICE] Updated order {} status to COMPLETED", orderId);

                // Increment completed counter and record latency (MTTC)
                meterRegistry.counter("saga_completed_total").increment();
                if (order.getCreatedAt() != null) {
                    meterRegistry.timer("saga_mttc_timer")
                            .record(Duration.between(order.getCreatedAt(), LocalDateTime.now()));
                }
            }, () -> log.warn("[ORDER-SERVICE] Order {} not found on fulfillment completion", orderId));

            sagaExecutionRepository.findByOrderId(orderId).ifPresentOrElse(saga -> {
                saga.setState(SagaState.COMPLETED);
                saga.setPaymentId(event.paymentId());
                saga.setReservationId(event.reservationId());
                sagaExecutionRepository.save(saga);
                log.info("[ORDER-SERVICE] Updated SagaExecution for order {} to COMPLETED", orderId);
            }, () -> log.warn("[ORDER-SERVICE] SagaExecution for order {} not found on fulfillment completion", orderId));

        } catch (Exception e) {
            log.error("[ORDER-SERVICE] Failed to process fulfillment completed event: {}", e.getMessage(), e);
        }
    }

    @KafkaListener(topics = "order.fulfillment.failed", groupId = "hybrid-order-group")
    @Transactional
    public void handleFulfillmentFailed(String payload) {
        try {
            FulfillmentFailedEvent event = objectMapper.readValue(payload, FulfillmentFailedEvent.class);
            UUID orderId = UUID.fromString(event.orderId());
            log.warn("[ORDER-SERVICE] Received fulfillment.failed for order {}: {}", orderId, event.reason());

            orderRepository.findById(orderId).ifPresentOrElse(order -> {
                order.setStatus(OrderStatus.CANCELLED);
                orderRepository.save(order);
                log.info("[ORDER-SERVICE] Updated order {} status to CANCELLED", orderId);

                // Increment compensation attempt and success counters, and record latency (MTTC)
                meterRegistry.counter("saga_compensation_attempted_total").increment();
                meterRegistry.counter("saga_compensation_success_total").increment();
                if (order.getCreatedAt() != null) {
                    meterRegistry.timer("saga_mttc_timer")
                            .record(Duration.between(order.getCreatedAt(), LocalDateTime.now()));
                }
            }, () -> log.warn("[ORDER-SERVICE] Order {} not found on fulfillment failure", orderId));

            sagaExecutionRepository.findByOrderId(orderId).ifPresentOrElse(saga -> {
                saga.setState(SagaState.FAILED);
                saga.setFailureReason(event.reason());
                sagaExecutionRepository.save(saga);
                log.info("[ORDER-SERVICE] Updated SagaExecution for order {} to FAILED", orderId);
            }, () -> log.warn("[ORDER-SERVICE] SagaExecution for order {} not found on fulfillment failure", orderId));

        } catch (Exception e) {
            log.error("[ORDER-SERVICE] Failed to process fulfillment failed event: {}", e.getMessage(), e);
        }
    }

    public OrderResponse getOrder(UUID orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new NoSuchElementException("Order not found: " + orderId));
        SagaState state = sagaExecutionRepository.findByOrderId(orderId)
                .map(SagaExecution::getState)
                .orElse(SagaState.STARTED);
        return OrderResponse.from(order, state);
    }

    public List<OrderResponse> getAllOrders() {
        return orderRepository.findAll().stream()
                .map(order -> {
                    SagaState state = sagaExecutionRepository.findByOrderId(order.getId())
                            .map(SagaExecution::getState)
                            .orElse(SagaState.STARTED);
                    return OrderResponse.from(order, state);
                }).toList();
    }
}
