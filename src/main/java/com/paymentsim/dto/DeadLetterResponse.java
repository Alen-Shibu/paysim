package com.paymentsim.dto;

import com.paymentsim.domain.DeadLetterEntry;
import com.paymentsim.domain.DlqStatus;

import java.time.Instant;

public record DeadLetterResponse(
        Long id,
        Long transactionId,
        String transactionReference,
        String operation,
        int attempts,
        String lastError,
        DlqStatus status,
        String retryTransactionReference,
        Instant createdAt,
        Instant resolvedAt
) {
    public static DeadLetterResponse from(DeadLetterEntry entry) {
        return new DeadLetterResponse(
                entry.getId(),
                entry.getTransactionId(),
                entry.getTransactionReference(),
                entry.getOperation(),
                entry.getAttempts(),
                entry.getLastError(),
                entry.getStatus(),
                entry.getRetryTransactionReference(),
                entry.getCreatedAt(),
                entry.getResolvedAt()
        );
    }
}
