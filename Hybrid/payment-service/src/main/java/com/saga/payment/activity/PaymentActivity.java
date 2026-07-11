package com.saga.payment.activity;

import com.saga.payment.domain.Payment;
import com.saga.payment.domain.PaymentStatus;
import com.saga.payment.repository.PaymentRepository;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Temporal activity interface and implementation for payment operations.
 *
 * <p>Runs on the {@code payment-task-queue} Temporal worker inside the Payment Service.
 * Mirrors the Orchestration pattern's {@code PaymentActivity} + {@code PaymentActivityImpl}.
 *
 * <p><b>Hybrid distinction:</b> In the previous Hybrid design, payment was triggered
 * by a Kafka {@code order.created} event. Now it is called directly by Temporal's
 * {@code FulfillmentWorkflow} — a synchronous, retryable, durable activity invocation.
 */
@ActivityInterface
public interface PaymentActivity {

    @ActivityMethod
    PaymentResult executePayment(
            String orderId,
            String customerId,
            BigDecimal amount,
            List<WorkflowItem> items);

    @ActivityMethod
    void compensatePayment(String orderId, String customerId, String paymentId);

    /** Mirrors {@link com.saga.order.workflow.FulfillmentWorkflow.WorkflowItem}. */
    class WorkflowItem {
        private String productId;
        private String productName;
        private int quantity;
        private BigDecimal price;

        public WorkflowItem() {}
        public WorkflowItem(String productId, String productName, int quantity, BigDecimal price) {
            this.productId = productId; this.productName = productName;
            this.quantity = quantity; this.price = price;
        }
        public String getProductId() { return productId; }
        public void setProductId(String p) { this.productId = p; }
        public String getProductName() { return productName; }
        public void setProductName(String p) { this.productName = p; }
        public int getQuantity() { return quantity; }
        public void setQuantity(int q) { this.quantity = q; }
        public BigDecimal getPrice() { return price; }
        public void setPrice(BigDecimal p) { this.price = p; }
    }

    class PaymentResult {
        private boolean success;
        private String paymentId;
        private String failureReason;

        public PaymentResult() {}
        public PaymentResult(boolean success, String paymentId, String failureReason) {
            this.success = success; this.paymentId = paymentId; this.failureReason = failureReason;
        }
        public boolean isSuccess() { return success; }
        public void setSuccess(boolean s) { this.success = s; }
        public String getPaymentId() { return paymentId; }
        public void setPaymentId(String p) { this.paymentId = p; }
        public String getFailureReason() { return failureReason; }
        public void setFailureReason(String f) { this.failureReason = f; }
    }

    // ─── Implementation ────────────────────────────────────────────────────────

    @Component
    @Slf4j
    @RequiredArgsConstructor
    class PaymentActivityImpl implements PaymentActivity {

        private final PaymentRepository paymentRepository;

        @Value("${payment.max-allowed-amount:9999.99}")
        private BigDecimal maxAllowedAmount;

        @Override
        @Transactional
        public PaymentResult executePayment(String orderId, String customerId,
                                            BigDecimal amount, List<WorkflowItem> items) {
            UUID oId = UUID.fromString(orderId);

            // Idempotency check
            Optional<Payment> existing = paymentRepository.findByOrderId(oId);
            if (existing.isPresent()) {
                Payment p = existing.get();
                log.warn("[PAYMENT-ACTIVITY] Duplicate execute for order {}, returning existing payment {}", orderId, p.getId());
                return p.getStatus() == PaymentStatus.COMPLETED
                        ? new PaymentResult(true, p.getId().toString(), null)
                        : new PaymentResult(false, null, p.getFailureReason());
            }

            boolean approved = amount.compareTo(maxAllowedAmount) <= 0;

            if (approved) {
                Payment payment = paymentRepository.save(Payment.builder()
                        .orderId(oId).customerId(customerId)
                        .amount(amount).status(PaymentStatus.COMPLETED).build());
                log.info("[PAYMENT-ACTIVITY] Payment {} approved for order {}, amount={}", payment.getId(), orderId, amount);
                return new PaymentResult(true, payment.getId().toString(), null);
            } else {
                String reason = "Amount %.2f exceeds maximum %.2f".formatted(amount, maxAllowedAmount);
                paymentRepository.save(Payment.builder()
                        .orderId(oId).customerId(customerId)
                        .amount(amount).status(PaymentStatus.FAILED).failureReason(reason).build());
                log.warn("[PAYMENT-ACTIVITY] Payment declined for order {}: {}", orderId, reason);
                return new PaymentResult(false, null, reason);
            }
        }

        @Override
        @Transactional
        public void compensatePayment(String orderId, String customerId, String paymentId) {
            UUID oId = UUID.fromString(orderId);
            paymentRepository.findByOrderId(oId).ifPresentOrElse(payment -> {
                if (payment.getStatus() == PaymentStatus.REFUNDED) {
                    log.warn("[PAYMENT-ACTIVITY] Already refunded for order {}", orderId);
                    return;
                }
                payment.setStatus(PaymentStatus.REFUNDED);
                paymentRepository.save(payment);
                log.info("[PAYMENT-ACTIVITY] Refunded payment {} for order {}", payment.getId(), orderId);
            }, () -> log.warn("[PAYMENT-ACTIVITY] No payment found to compensate for order {}", orderId));
        }
    }
}
