package com.paymentsim.dto;

import com.paymentsim.domain.PaymentStatus;
import com.paymentsim.domain.WebhookProcessingStatus;

public record WebhookAckResponse(
        String eventId,
        WebhookProcessingStatus processingStatus,
        PaymentStatus transactionStatus
) {
}
