package com.paymentsim.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Dead-letter queue entry created when provider calls exhaust all retry attempts.
 * Preserves failed transactions for operator inspection, manual resolution, or safe replay.
 */
@Entity
@Table(name = "dead_letter_queue")
public class DeadLetterEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "transaction_id", nullable = false)
    private Long transactionId;

    @Column(name = "transaction_reference", nullable = false, length = 64)
    private String transactionReference;

    @Column(name = "operation", nullable = false, length = 64)
    private String operation;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "last_error", nullable = false, length = 1024)
    private String lastError;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private DlqStatus status;

    @Column(name = "retry_transaction_reference", length = 64)
    private String retryTransactionReference;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    protected DeadLetterEntry() {
    }

    public DeadLetterEntry(Long transactionId, String transactionReference,
                           String operation, int attempts, String lastError) {
        this.transactionId = transactionId;
        this.transactionReference = transactionReference;
        this.operation = operation;
        this.attempts = attempts;
        this.lastError = lastError;
        this.status = DlqStatus.PENDING;
    }

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public void markRetried(String retryTransactionReference) {
        this.status = DlqStatus.RETRIED;
        this.retryTransactionReference = retryTransactionReference;
        this.resolvedAt = Instant.now();
    }

    public void markResolved() {
        this.status = DlqStatus.RESOLVED;
        this.resolvedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Long getTransactionId() {
        return transactionId;
    }

    public String getTransactionReference() {
        return transactionReference;
    }

    public String getOperation() {
        return operation;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }

    public DlqStatus getStatus() {
        return status;
    }

    public String getRetryTransactionReference() {
        return retryTransactionReference;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }
}
