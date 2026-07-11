package com.saga.order.service;

import com.saga.order.config.KafkaConfig;
import com.saga.order.domain.Order;
import com.saga.order.domain.OrderItem;
import com.saga.order.domain.OrderStatus;
import com.saga.order.dto.CreateOrderRequest;
import com.saga.order.dto.OrderResponse;
import com.saga.order.event.inbound.*;
import com.saga.order.event.outbound.OrderCreatedEvent;
import com.saga.order.repository.OrderRepository;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
 * Core business logic for the Order Service.
 *
 * <p>Manages order lifecycle state transitions based on incoming Kafka domain events.
 * All state mutations are transactional to ensure consistency.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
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

    // ── Command Handlers ──────────────────────────────────────────────────────

    @Transactional
    public OrderResponse createOrder(CreateOrderRequest request) {
        // Calculate total amount from line items
        BigDecimal total = request.items().stream()
                .map(i -> i.price().multiply(BigDecimal.valueOf(i.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<OrderItem> items = request.items().stream()
                .map(i -> OrderItem.builder()
                        .productId(i.productId())
                        .productName(i.productName())
                        .quantity(i.quantity())
                        .price(i.price())
                        .build())
                .toList();

        Order order = Order.builder()
                .customerId(request.customerId())
                .totalAmount(total)
                .status(OrderStatus.PAYMENT_PROCESSING)
                .items(items)
                .build();

        order = orderRepository.save(order);
        meterRegistry.counter("saga_started_total").increment();
        log.info("[ORDER] Created order {} for customer '{}', total={}",
                order.getId(), order.getCustomerId(), order.getTotalAmount());

        // Build and publish OrderCreatedEvent to start the saga
        List<OrderCreatedEvent.OrderItemData> eventItems = request.items().stream()
                .map(i -> new OrderCreatedEvent.OrderItemData(
                        i.productId(), i.productName(), i.quantity(), i.price()))
                .toList();

        OrderCreatedEvent event = OrderCreatedEvent.of(
                order.getId().toString(),
                order.getCustomerId(),
                order.getTotalAmount(),
                eventItems
        );

        final String orderIdStr = order.getId().toString();
        final OrderCreatedEvent finalEvent = event;
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        kafkaTemplate.send(KafkaConfig.ORDER_CREATED, orderIdStr, finalEvent);
                        log.info("[ORDER] Published OrderCreatedEvent for order {}", orderIdStr);
                    }
                }
        );

        return OrderResponse.from(order);
    }

    // ── Event Handlers (Saga State Machine) ───────────────────────────────────

    @Transactional
    public void handlePaymentProcessed(PaymentProcessedEvent event) {
        updateStatus(event.orderId(), OrderStatus.PAYMENT_PROCESSED,
                "PAYMENT_PROCESSED via payment " + event.paymentId());
    }

    @Transactional
    public void handlePaymentFailed(PaymentFailedEvent event) {
        meterRegistry.counter("saga_compensation_attempted_total").increment();
        updateStatus(event.orderId(), OrderStatus.CANCELLED,
                "CANCELLED — payment failed: " + event.reason());
    }

    @Transactional
    public void handleInventoryReserved(InventoryReservedEvent event) {
        updateStatus(event.orderId(), OrderStatus.COMPLETED,
                "COMPLETED — inventory reserved (reservation " + event.reservationId() + ")");
    }

    @Transactional
    public void handleInventoryFailed(InventoryFailedEvent event) {
        meterRegistry.counter("saga_compensation_attempted_total").increment();
        updateStatus(event.orderId(), OrderStatus.CANCELLED,
                "CANCELLED — inventory failed: " + event.reason());
    }

    // ── Query Handlers ────────────────────────────────────────────────────────

    public OrderResponse getOrder(UUID id) {
        return orderRepository.findById(id)
                .map(OrderResponse::from)
                .orElseThrow(() -> new NoSuchElementException("Order not found: " + id));
    }

    public List<OrderResponse> getAllOrders() {
        return orderRepository.findAll().stream()
                .map(OrderResponse::from)
                .toList();
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private void updateStatus(String orderId, OrderStatus newStatus, String logMessage) {
        UUID uuid = UUID.fromString(orderId);
        Order order = orderRepository.findById(uuid)
                .orElseThrow(() -> new java.util.NoSuchElementException("Order not found: " + orderId));

        if (order.getStatus() == OrderStatus.COMPLETED || order.getStatus() == OrderStatus.CANCELLED) {
            log.warn("[ORDER] Out-of-order event ignored: cannot transition from terminal state {} to {} for order {}",
                    order.getStatus(), newStatus, orderId);
            return;
        }

        order.setStatus(newStatus);
        orderRepository.save(order);
        log.info("[ORDER] {} — order {}", logMessage, orderId);

        if (newStatus == OrderStatus.COMPLETED) {
            meterRegistry.counter("saga_completed_total").increment();
            if (order.getCreatedAt() != null) {
                meterRegistry.timer("saga_mttc_timer").record(Duration.between(order.getCreatedAt(), LocalDateTime.now()));
            }
        } else if (newStatus == OrderStatus.CANCELLED) {
            meterRegistry.counter("saga_compensation_success_total").increment();
            if (order.getCreatedAt() != null) {
                meterRegistry.timer("saga_mttc_timer").record(Duration.between(order.getCreatedAt(), LocalDateTime.now()));
            }
        }
    }
}
