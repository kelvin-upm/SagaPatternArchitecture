package com.saga.order.activity;

import com.saga.order.domain.*;
import com.saga.order.repository.OrderRepository;
import com.saga.order.repository.SagaExecutionRepository;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Component
@Slf4j
@RequiredArgsConstructor
public class OrderActivityImpl implements OrderActivity {

    private final OrderRepository orderRepository;
    private final SagaExecutionRepository sagaExecutionRepository;
    private final MeterRegistry meterRegistry;

    @PostConstruct
    public void initMetrics() {
        meterRegistry.gauge("saga_zombie_count", this, act -> act.countZombieSagas());
    }

    private double countZombieSagas() {
        LocalDateTime cutoff = LocalDateTime.now().minusSeconds(30);
        return orderRepository.countByStatusNotInAndCreatedAtBefore(
                List.of(OrderStatus.COMPLETED, OrderStatus.CANCELLED), cutoff);
    }

    @Override
    @Transactional
    public void updateSagaState(String orderId, SagaState state) {
        UUID oId = UUID.fromString(orderId);
        SagaExecution saga = sagaExecutionRepository.findByOrderId(oId)
                .orElseGet(() -> SagaExecution.builder().orderId(oId).build());
        saga.setState(state);
        sagaExecutionRepository.save(saga);
        
        if (state == SagaState.STARTED) {
            meterRegistry.counter("saga_started_total").increment();
            log.info("[ORDER-ACTIVITY] Saga started for order {}", orderId);
        }
    }

    @Override
    @Transactional
    public void updateOrderAndSaga(String orderId, OrderStatus orderStatus, SagaState sagaState) {
        UUID oId = UUID.fromString(orderId);
        
        orderRepository.findById(oId).ifPresent(order -> {
            order.setStatus(orderStatus);
            orderRepository.save(order);
            log.debug("[ORDER-ACTIVITY] Order {} status -> {}", orderId, orderStatus);
        });

        SagaExecution saga = sagaExecutionRepository.findByOrderId(oId)
                .orElseGet(() -> SagaExecution.builder().orderId(oId).build());
        saga.setState(sagaState);
        sagaExecutionRepository.save(saga);
        log.debug("[ORDER-ACTIVITY] Saga {} state -> {}", orderId, sagaState);

        if (orderStatus == OrderStatus.COMPLETED) {
            meterRegistry.counter("saga_completed_total").increment();
            orderRepository.findById(oId).ifPresent(order -> {
                if (order.getCreatedAt() != null) {
                    meterRegistry.timer("saga_mttc_timer")
                            .record(Duration.between(order.getCreatedAt(), LocalDateTime.now()));
                }
            });
        } else if (sagaState == SagaState.COMPENSATING_PAYMENT) {
            meterRegistry.counter("saga_compensation_attempted_total").increment();
        }
    }

    @Override
    @Transactional
    public void savePaymentId(String orderId, String paymentId) {
        UUID oId = UUID.fromString(orderId);
        sagaExecutionRepository.findByOrderId(oId).ifPresent(saga -> {
            saga.setPaymentId(paymentId);
            sagaExecutionRepository.save(saga);
            log.info("[ORDER-ACTIVITY] Saved paymentId {} for order {}", paymentId, orderId);
        });
    }

    @Override
    @Transactional
    public void saveReservationId(String orderId, String reservationId) {
        UUID oId = UUID.fromString(orderId);
        sagaExecutionRepository.findByOrderId(oId).ifPresent(saga -> {
            saga.setReservationId(reservationId);
            sagaExecutionRepository.save(saga);
            log.info("[ORDER-ACTIVITY] Saved reservationId {} for order {}", reservationId, orderId);
        });
    }

    @Override
    @Transactional
    public void markSagaFailed(String orderId, String failureReason) {
        UUID oId = UUID.fromString(orderId);
        
        orderRepository.findById(oId).ifPresent(order -> {
            order.setStatus(OrderStatus.CANCELLED);
            orderRepository.save(order);
            log.warn("[ORDER-ACTIVITY] Order {} cancelled due to failure: {}", orderId, failureReason);
            
            if (order.getCreatedAt() != null) {
                meterRegistry.timer("saga_mttc_timer")
                        .record(Duration.between(order.getCreatedAt(), LocalDateTime.now()));
            }
        });

        sagaExecutionRepository.findByOrderId(oId).ifPresent(saga -> {
            saga.setState(SagaState.FAILED);
            saga.setFailureReason(failureReason);
            sagaExecutionRepository.save(saga);
        });

        meterRegistry.counter("saga_compensation_success_total").increment();
    }

    @Override
    @Transactional
    public void startSaga(String orderId) {
        UUID oId = UUID.fromString(orderId);
        SagaExecution saga = sagaExecutionRepository.findByOrderId(oId)
                .orElseGet(() -> SagaExecution.builder().orderId(oId).build());
        saga.setState(SagaState.PAYMENT_PENDING);
        sagaExecutionRepository.save(saga);
        
        meterRegistry.counter("saga_started_total").increment();
        log.info("[ORDER-ACTIVITY] Saga started and state set to PAYMENT_PENDING for order {}", orderId);
    }

    @Override
    @Transactional
    public void savePaymentResult(String orderId, String paymentId) {
        UUID oId = UUID.fromString(orderId);
        
        SagaExecution saga = sagaExecutionRepository.findByOrderId(oId)
                .orElseGet(() -> SagaExecution.builder().orderId(oId).build());
        saga.setPaymentId(paymentId);
        saga.setState(SagaState.INVENTORY_PENDING);
        sagaExecutionRepository.save(saga);
        log.info("[ORDER-ACTIVITY] Saved paymentId {} and set saga state to INVENTORY_PENDING for order {}", paymentId, orderId);

        orderRepository.findById(oId).ifPresent(order -> {
            order.setStatus(OrderStatus.INVENTORY_RESERVING);
            orderRepository.save(order);
            log.debug("[ORDER-ACTIVITY] Order {} status -> INVENTORY_RESERVING", orderId);
        });
    }

    @Override
    @Transactional
    public void saveInventoryResult(String orderId, String reservationId) {
        UUID oId = UUID.fromString(orderId);
        
        SagaExecution saga = sagaExecutionRepository.findByOrderId(oId)
                .orElseGet(() -> SagaExecution.builder().orderId(oId).build());
        saga.setReservationId(reservationId);
        saga.setState(SagaState.COMPLETED);
        sagaExecutionRepository.save(saga);
        log.info("[ORDER-ACTIVITY] Saved reservationId {} and set saga state to COMPLETED for order {}", reservationId, orderId);

        orderRepository.findById(oId).ifPresent(order -> {
            order.setStatus(OrderStatus.COMPLETED);
            orderRepository.save(order);
            log.debug("[ORDER-ACTIVITY] Order {} status -> COMPLETED", orderId);
        });

        meterRegistry.counter("saga_completed_total").increment();
        orderRepository.findById(oId).ifPresent(order -> {
            if (order.getCreatedAt() != null) {
                meterRegistry.timer("saga_mttc_timer")
                        .record(Duration.between(order.getCreatedAt(), java.time.LocalDateTime.now()));
            }
        });
    }
}
