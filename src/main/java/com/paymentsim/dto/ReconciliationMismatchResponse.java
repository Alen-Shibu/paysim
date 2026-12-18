package com.paymentsim.dto;

import com.paymentsim.domain.MismatchType;
import com.paymentsim.domain.PaymentStatus;
import com.paymentsim.domain.ReconciliationMismatch;

import java.math.BigDecimal;
import java.time.Instant;

public record ReconciliationMismatchResponse(
        Long id,
        String transactionReference,
        MismatchType mismatchType,
        PaymentStatus internalStatus,
        PaymentStatus providerStatus,
        BigDecimal internalAmount,
        BigDecimal providerAmount,
        String details,
        Instant createdAt
) {
    public static ReconciliationMismatchResponse from(ReconciliationMismatch m) {
        return new ReconciliationMismatchResponse(
                m.getId(),
                m.getTransactionReference(),
                m.getMismatchType(),
                m.getInternalStatus(),
                m.getProviderStatus(),
                m.getInternalAmount(),
                m.getProviderAmount(),
                m.getDetails(),
                m.getCreatedAt()
        );
    }
}
