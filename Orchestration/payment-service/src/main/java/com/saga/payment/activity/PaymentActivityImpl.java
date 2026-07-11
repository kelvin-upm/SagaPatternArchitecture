package com.saga.payment.activity;

import com.saga.payment.domain.Payment;
import com.saga.payment.domain.PaymentStatus;
import com.saga.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@Slf4j
@RequiredArgsConstructor
public class PaymentActivityImpl implements PaymentActivity {

    private final PaymentRepository paymentRepository;

    @Value("${payment.max-allowed-amount:9999.99}")
    private BigDecimal maxAllowedAmount;

    @Override
    @Transactional
    public PaymentResult executePayment(
            String orderId,
            String customerId,
            BigDecimal amount,
            List<WorkflowItem> items) {

        UUID oId = UUID.fromString(orderId);

        // Idempotency check
        Optional<Payment> existing = paymentRepository.findByOrderId(oId);
        if (existing.isPresent()) {
            Payment payment = existing.get();
            log.warn("[PAYMENT-ACTIVITY] Duplicate execute command for order {}, returning existing payment {}", orderId, payment.getId());
            if (payment.getStatus() == PaymentStatus.COMPLETED) {
                return new PaymentResult(true, payment.getId().toString(), null);
            } else {
                return new PaymentResult(false, null, payment.getFailureReason());
            }
        }

        boolean approved = amount.compareTo(maxAllowedAmount) <= 0;

        if (approved) {
            Payment payment = Payment.builder()
                    .orderId(oId)
                    .customerId(customerId)
                    .amount(amount)
                    .status(PaymentStatus.COMPLETED)
                    .build();
            payment = paymentRepository.save(payment);
            log.info("[PAYMENT-ACTIVITY] Payment {} approved for order {}, amount={}",
                    payment.getId(), orderId, amount);

            return new PaymentResult(true, payment.getId().toString(), null);

        } else {
            String reason = "Amount %.2f exceeds maximum %.2f"
                    .formatted(amount, maxAllowedAmount);
            Payment payment = Payment.builder()
                    .orderId(oId)
                    .customerId(customerId)
                    .amount(amount)
                    .status(PaymentStatus.FAILED)
                    .failureReason(reason)
                    .build();
            paymentRepository.save(payment);
            log.warn("[PAYMENT-ACTIVITY] Payment declined for order {}: {}", orderId, reason);

            return new PaymentResult(false, null, reason);
        }
    }

    @Override
    @Transactional
    public void compensatePayment(String orderId, String customerId, String paymentId) {
        UUID oId = UUID.fromString(orderId);
        Optional<Payment> opt = paymentRepository.findByOrderId(oId);
        if (opt.isEmpty()) {
            log.warn("[PAYMENT-ACTIVITY] No payment found for order {} to compensate.", orderId);
            return;
        }
        Payment payment = opt.get();
        if (payment.getStatus() == PaymentStatus.REFUNDED) {
            log.warn("[PAYMENT-ACTIVITY] Payment already refunded for order {}", orderId);
            return;
        }
        payment.setStatus(PaymentStatus.REFUNDED);
        paymentRepository.save(payment);
        log.info("[PAYMENT-ACTIVITY] Refunded payment {} for order {}", payment.getId(), orderId);
    }
}
