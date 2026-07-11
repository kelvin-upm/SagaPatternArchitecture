package com.saga.order.domain;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Persists the saga orchestrator's execution state.
 *
 * <p>This record serves as the central state store for the orchestrator.
 * It tracks which step the saga is on and stores identifiers returned by
 * participant services (paymentId, reservationId) so that
 * compensation commands can reference the correct resources.
 *
 * <p>The orchestrator progresses this state in response to command replies,
 * eliminating the need for a distributed workflow engine in this implementation.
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

    /** Current position in the orchestration state machine. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SagaState state;

    /** Returned by Payment Service on success — required for compensation (refund). */
    private String paymentId;

    /** Returned by Inventory Service on success — required for compensation (release). */
    private String reservationId;


    /** Human-readable reason when the saga fails. */
    private String failureReason;

    @CreationTimestamp @Column(updatable = false) private LocalDateTime createdAt;
    @UpdateTimestamp private LocalDateTime updatedAt;
}
