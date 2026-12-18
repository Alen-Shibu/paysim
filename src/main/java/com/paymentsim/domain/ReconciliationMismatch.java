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

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "reconciliation_mismatches")
public class ReconciliationMismatch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "report_id", nullable = false)
    private Long reportId;

    @Column(name = "transaction_reference", nullable = false, length = 64)
    private String transactionReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "mismatch_type", nullable = false, length = 64)
    private MismatchType mismatchType;

    @Enumerated(EnumType.STRING)
    @Column(name = "internal_status", length = 32)
    private PaymentStatus internalStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider_status", length = 32)
    private PaymentStatus providerStatus;

    @Column(name = "internal_amount", precision = 19, scale = 4)
    private BigDecimal internalAmount;

    @Column(name = "provider_amount", precision = 19, scale = 4)
    private BigDecimal providerAmount;

    @Column(name = "details", length = 512)
    private String details;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ReconciliationMismatch() {
    }

    public ReconciliationMismatch(Long reportId, String transactionReference, MismatchType mismatchType,
                                  PaymentStatus internalStatus, PaymentStatus providerStatus,
                                  BigDecimal internalAmount, BigDecimal providerAmount, String details) {
        this.reportId = reportId;
        this.transactionReference = transactionReference;
        this.mismatchType = mismatchType;
        this.internalStatus = internalStatus;
        this.providerStatus = providerStatus;
        this.internalAmount = internalAmount;
        this.providerAmount = providerAmount;
        this.details = details;
    }

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public Long getId() {
        return id;
    }

    public Long getReportId() {
        return reportId;
    }

    public String getTransactionReference() {
        return transactionReference;
    }

    public MismatchType getMismatchType() {
        return mismatchType;
    }

    public PaymentStatus getInternalStatus() {
        return internalStatus;
    }

    public PaymentStatus getProviderStatus() {
        return providerStatus;
    }

    public BigDecimal getInternalAmount() {
        return internalAmount;
    }

    public BigDecimal getProviderAmount() {
        return providerAmount;
    }

    public String getDetails() {
        return details;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
