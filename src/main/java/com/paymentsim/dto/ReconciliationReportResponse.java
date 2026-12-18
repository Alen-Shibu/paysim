package com.paymentsim.dto;

import com.paymentsim.domain.ReconciliationReport;
import com.paymentsim.domain.ReconciliationStatus;

import java.time.Instant;
import java.util.List;

public record ReconciliationReportResponse(
        Long id,
        Instant runAt,
        int totalInternal,
        int totalProvider,
        int matchedCount,
        int mismatchCount,
        ReconciliationStatus status,
        List<ReconciliationMismatchResponse> mismatches
) {
    public static ReconciliationReportResponse from(ReconciliationReport report,
                                                    List<ReconciliationMismatchResponse> mismatches) {
        return new ReconciliationReportResponse(
                report.getId(),
                report.getRunAt(),
                report.getTotalInternal(),
                report.getTotalProvider(),
                report.getMatchedCount(),
                report.getMismatchCount(),
                report.getStatus(),
                mismatches
        );
    }
}
