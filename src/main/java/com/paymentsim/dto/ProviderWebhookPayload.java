package com.paymentsim.dto;

import jakarta.validation.constraints.NotBlank;

public record ProviderWebhookPayload(
        @NotBlank String eventId,
        @NotBlank String eventType,
        @NotBlank String transactionReference,
        String providerReference,
        String failureReason
) {
}
