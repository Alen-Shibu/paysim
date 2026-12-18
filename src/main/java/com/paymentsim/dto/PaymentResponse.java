package com.paymentsim.dto;

import com.paymentsim.domain.PaymentStatus;
import com.paymentsim.domain.Transaction;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentResponse(
        Long id,
        String referenceId,
        String idempotencyKey,
        String merchantId,
        String customerId,
        BigDecimal amount,
        String currency,
        PaymentStatus status,
        String providerReference,
        String failureReason,
        Instant createdAt,
        Instant updatedAt
) {
    public static PaymentResponse from(Transaction tx) {
        return new PaymentResponse(
                tx.getId(),
                tx.getReferenceId(),
                tx.getIdempotencyKey(),
                tx.getMerchantId(),
                tx.getCustomerId(),
                tx.getAmount(),
                tx.getCurrency(),
                tx.getStatus(),
                tx.getProviderReference(),
                tx.getFailureReason(),
                tx.getCreatedAt(),
                tx.getUpdatedAt()
        );
    }
}
