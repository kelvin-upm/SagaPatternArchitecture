package com.saga.order.domain;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Persists the Temporal FulfillmentWorkflow's saga execution state.
 *
 * <p>Mirrors the Orchestration pattern's {@code SagaExecution} table
 * ({@code saga_executions}). Updated by {@code OrderActivityImpl} as Temporal
 * executes each step of the workflow.
 *
 * <p>Unlike the previous Hybrid design's {@code SagaInstance}, this record is
 * <b>not</b> updated by an in-process SagaCoordinator observing Kafka events.
 * Instead, Temporal's {@code OrderActivity} methods update it transactionally
 * on each workflow step completion.
 */
@Entity
@Table(name = "saga_executions")
@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class SagaExecution {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Links this saga execution to its originating order. */
    @Column(nullable = false, unique = true)
    private UUID orderId;

    /** Current position in the Temporal FulfillmentWorkflow state machine. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SagaState state;

    /** Returned by PaymentActivity on success — required for compensation (refund). */
    private String paymentId;

    /** Returned by InventoryActivity on success — required for compensation (release). */
    private String reservationId;

    /** Human-readable failure reason when the saga ends in FAILED state. */
    private String failureReason;

    @CreationTimestamp @Column(updatable = false) private LocalDateTime createdAt;
    @UpdateTimestamp private LocalDateTime updatedAt;
}
