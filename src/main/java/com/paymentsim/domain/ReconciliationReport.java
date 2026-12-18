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

@Entity
@Table(name = "reconciliation_reports")
public class ReconciliationReport {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_at", nullable = false, updatable = false)
    private Instant runAt;

    @Column(name = "total_internal", nullable = false)
    private int totalInternal;

    @Column(name = "total_provider", nullable = false)
    private int totalProvider;

    @Column(name = "matched_count", nullable = false)
    private int matchedCount;

    @Column(name = "mismatch_count", nullable = false)
    private int mismatchCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private ReconciliationStatus status;

    protected ReconciliationReport() {
    }

    public ReconciliationReport(int totalInternal, int totalProvider,
                                int matchedCount, int mismatchCount) {
        this.totalInternal = totalInternal;
        this.totalProvider = totalProvider;
        this.matchedCount = matchedCount;
        this.mismatchCount = mismatchCount;
        this.status = mismatchCount == 0
                ? ReconciliationStatus.CLEAN
                : ReconciliationStatus.MISMATCHES_FOUND;
    }

    @PrePersist
    void onCreate() {
        if (this.runAt == null) {
            this.runAt = Instant.now();
        }
    }

    public Long getId() {
        return id;
    }

    public Instant getRunAt() {
        return runAt;
    }

    public int getTotalInternal() {
        return totalInternal;
    }

    public int getTotalProvider() {
        return totalProvider;
    }

    public int getMatchedCount() {
        return matchedCount;
    }

    public int getMismatchCount() {
        return mismatchCount;
    }

    public ReconciliationStatus getStatus() {
        return status;
    }
}
