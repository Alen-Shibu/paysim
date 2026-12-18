package com.paymentsim.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Represents the simulated external payment provider's own ledger record.
 * Used during scheduled reconciliation to detect drift against internal transactions.
 */
@Entity
@Table(name = "provider_transactions")
public class ProviderTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "provider_reference", nullable = false, unique = true, length = 128)
    private String providerReference;

    @Column(name = "transaction_reference", nullable = false, unique = true, length = 64)
    private String transactionReference;

    @Column(name = "amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider_status", nullable = false, length = 32)
    private PaymentStatus providerStatus;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ProviderTransaction() {
    }

    public ProviderTransaction(String providerReference, String transactionReference,
                               BigDecimal amount, String currency, PaymentStatus providerStatus) {
        this.providerReference = providerReference;
        this.transactionReference = transactionReference;
        this.amount = amount;
        this.currency = currency;
        this.providerStatus = providerStatus;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (this.recordedAt == null) {
            this.recordedAt = now;
        }
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getProviderReference() {
        return providerReference;
    }

    public String getTransactionReference() {
        return transactionReference;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentStatus getProviderStatus() {
        return providerStatus;
    }

    public void setProviderStatus(PaymentStatus providerStatus) {
        this.providerStatus = providerStatus;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
