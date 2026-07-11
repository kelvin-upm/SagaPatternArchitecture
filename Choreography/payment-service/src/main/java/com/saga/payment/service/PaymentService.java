package com.saga.payment.service;

import com.saga.payment.config.KafkaConfig;
import com.saga.payment.domain.Payment;
import com.saga.payment.domain.PaymentStatus;
import com.saga.payment.event.inbound.InventoryFailedEvent;
import com.saga.payment.event.inbound.OrderCreatedEvent;
import com.saga.payment.event.outbound.PaymentFailedEvent;
import com.saga.payment.event.outbound.PaymentProcessedEvent;
import com.saga.payment.event.outbound.PaymentRefundedEvent;
import com.saga.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Business logic for payment processing and compensation.
 *
 * <p><b>Payment Decision Rule:</b> Orders with {@code totalAmount} exceeding
 * {@code payment.max-allowed-amount} (configurable) are declined, enabling
 * controlled compensation testing without external dependencies.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    @Value("${payment.max-allowed-amount:9999.99}")
    private BigDecimal maxAllowedAmount;

    // ── Saga Step: Process Payment ────────────────────────────────────────────

    @Transactional
    public void processPayment(OrderCreatedEvent event) {
        // Idempotency: skip if payment already created for this order
        if (paymentRepository.findByOrderId(UUID.fromString(event.orderId())).isPresent()) {
            log.warn("[PAYMENT] Duplicate order.created received for order {}, skipping.", event.orderId());
            return;
        }

        boolean approved = event.totalAmount().compareTo(maxAllowedAmount) <= 0;

        if (approved) {
            Payment payment = Payment.builder()
                    .orderId(UUID.fromString(event.orderId()))
                    .customerId(event.customerId())
                    .amount(event.totalAmount())
                    .status(PaymentStatus.COMPLETED)
                    .build();
            payment = paymentRepository.save(payment);

            log.info("[PAYMENT] Approved payment {} for order {}, amount={}",
                    payment.getId(), event.orderId(), event.totalAmount());

            // Forward items so Inventory Service can reserve stock
            List<PaymentProcessedEvent.OrderItemData> items = event.items().stream()
                    .map(i -> new PaymentProcessedEvent.OrderItemData(
                            i.productId(), i.productName(), i.quantity(), i.price()))
                    .toList();

            PaymentProcessedEvent outEvent = PaymentProcessedEvent.of(
                    event.orderId(), event.customerId(),
                    payment.getId().toString(), event.totalAmount(), items
            );
            kafkaTemplate.send(KafkaConfig.PAYMENT_PROCESSED, event.orderId(), outEvent);
            log.info("[PAYMENT] Published payment.processed for order {}", event.orderId());

        } else {
            String reason = "Amount %.2f exceeds maximum allowed %.2f"
                    .formatted(event.totalAmount(), maxAllowedAmount);

            Payment payment = Payment.builder()
                    .orderId(UUID.fromString(event.orderId()))
                    .customerId(event.customerId())
                    .amount(event.totalAmount())
                    .status(PaymentStatus.FAILED)
                    .failureReason(reason)
                    .build();
            paymentRepository.save(payment);

            log.warn("[PAYMENT] Declined payment for order {}: {}", event.orderId(), reason);

            PaymentFailedEvent outEvent = PaymentFailedEvent.of(
                    event.orderId(), event.customerId(), reason);
            kafkaTemplate.send(KafkaConfig.PAYMENT_FAILED, event.orderId(), outEvent);
            log.info("[PAYMENT] Published payment.failed for order {}", event.orderId());
        }
    }

    // ── Saga Compensation: Refund ─────────────────────────────────────────────

    @Transactional
    public void processRefund(String orderId, String compensationReason) {
        Optional<Payment> opt = paymentRepository.findByOrderId(UUID.fromString(orderId));
        if (opt.isEmpty()) {
            log.warn("[PAYMENT] No payment found for order {} — cannot refund.", orderId);
            return;
        }

        Payment payment = opt.get();
        if (payment.getStatus() == PaymentStatus.REFUNDED) {
            log.warn("[PAYMENT] Payment {} already refunded, skipping.", payment.getId());
            return;
        }

        payment.setStatus(PaymentStatus.REFUNDED);
        paymentRepository.save(payment);
        log.info("[PAYMENT] Refunded payment {} for order {}: {}", payment.getId(), orderId, compensationReason);

        PaymentRefundedEvent outEvent = PaymentRefundedEvent.of(
                orderId, payment.getCustomerId(),
                payment.getId().toString(), payment.getAmount(), compensationReason
        );
        kafkaTemplate.send(KafkaConfig.PAYMENT_REFUNDED, orderId, outEvent);
        log.info("[PAYMENT] Published payment.refunded for order {}", orderId);
    }

    // ── Query ─────────────────────────────────────────────────────────────────

    public Optional<Payment> getPaymentByOrderId(UUID orderId) {
        return paymentRepository.findByOrderId(orderId);
    }

    // ── Compensation Trigger Handlers ─────────────────────────────────────────

    @Transactional
    public void handleInventoryFailed(InventoryFailedEvent event) {
        log.info("[PAYMENT] inventory.failed received for order {} — initiating refund.", event.orderId());
        processRefund(event.orderId(), "Inventory reservation failed: " + event.reason());
    }
}
