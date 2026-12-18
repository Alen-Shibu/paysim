package com.paymentsim.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.paymentsim.config.SimulatorProperties;
import com.paymentsim.domain.PaymentStatus;
import com.paymentsim.domain.Transaction;
import com.paymentsim.domain.WebhookEvent;
import com.paymentsim.domain.WebhookProcessingStatus;
import com.paymentsim.dto.ProviderWebhookPayload;
import com.paymentsim.dto.WebhookAckResponse;
import com.paymentsim.provider.SimulatedPaymentProvider;
import com.paymentsim.repository.TransactionRepository;
import com.paymentsim.repository.WebhookEventRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Handles asynchronous provider settlement webhooks with:
 * 1. HMAC-SHA256 signature verification over raw request body
 * 2. Database-unique-constraint deduplication by event_id
 * 3. Out-of-order protection so late events never corrupt terminal/settled state
 */
@Service
public class WebhookService {

    private final SimulatorProperties properties;
    private final ObjectMapper objectMapper;
    private final WebhookEventRepository webhookEventRepository;
    private final TransactionRepository transactionRepository;
    private final SimulatedPaymentProvider provider;
    private final TransactionTemplate transactionTemplate;

    public WebhookService(SimulatorProperties properties,
                          ObjectMapper objectMapper,
                          WebhookEventRepository webhookEventRepository,
                          TransactionRepository transactionRepository,
                          SimulatedPaymentProvider provider,
                          TransactionTemplate transactionTemplate) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.webhookEventRepository = webhookEventRepository;
        this.transactionRepository = transactionRepository;
        this.provider = provider;
        this.transactionTemplate = transactionTemplate;
    }

    public WebhookAckResponse handleWebhook(String rawPayload, String signature) {
        if (!HmacSignatureUtil.verify(rawPayload, signature, properties.getWebhook().getSecret())) {
            throw new InvalidWebhookSignatureException("Invalid or missing X-Provider-Signature");
        }

        ProviderWebhookPayload payload = parsePayload(rawPayload);

        try {
            return transactionTemplate.execute(status -> processWithinTx(rawPayload, signature, payload));
        } catch (DataIntegrityViolationException duplicateEvent) {
            // The uk_webhook_event_id unique constraint caught an exact duplicate delivery.
            return new WebhookAckResponse(payload.eventId(), WebhookProcessingStatus.DUPLICATE_IGNORED, null);
        }
    }

    private WebhookAckResponse processWithinTx(String rawPayload, String signature,
                                               ProviderWebhookPayload payload) {
        // Insert event record first so InnoDB's unique index serializes concurrent duplicates
        // before any Transaction state mutation happens.
        WebhookEvent event = webhookEventRepository.saveAndFlush(new WebhookEvent(
                payload.eventId(),
                payload.eventType(),
                payload.transactionReference(),
                rawPayload,
                signature,
                WebhookProcessingStatus.PROCESSED
        ));

        Transaction tx = transactionRepository.findByReferenceId(payload.transactionReference()).orElse(null);
        if (tx == null) {
            event.setProcessingStatus(WebhookProcessingStatus.TRANSACTION_NOT_FOUND);
            webhookEventRepository.save(event);
            return new WebhookAckResponse(payload.eventId(), WebhookProcessingStatus.TRANSACTION_NOT_FOUND, null);
        }

        WebhookProcessingStatus outcome = applyEventToTransaction(tx, payload);
        event.setProcessingStatus(outcome);
        webhookEventRepository.save(event);

        if (outcome == WebhookProcessingStatus.PROCESSED) {
            transactionRepository.save(tx);
            provider.recordProviderStatus(
                    tx.getReferenceId(),
                    tx.getProviderReference(),
                    tx.getAmount(),
                    tx.getCurrency(),
                    tx.getStatus()
            );
        }

        return new WebhookAckResponse(payload.eventId(), outcome, tx.getStatus());
    }

    private WebhookProcessingStatus applyEventToTransaction(Transaction tx, ProviderWebhookPayload payload) {
        PaymentStatus current = tx.getStatus();
        String eventType = payload.eventType();

        if ("payment.succeeded".equals(eventType)) {
            if (current == PaymentStatus.COMPLETED || current == PaymentStatus.REFUNDED || current == PaymentStatus.FAILED) {
                return WebhookProcessingStatus.IGNORED_OUT_OF_ORDER;
            }
            if (payload.providerReference() != null && !payload.providerReference().isBlank()) {
                tx.setProviderReference(payload.providerReference());
            }
            advanceToCompleted(tx);
            return WebhookProcessingStatus.PROCESSED;
        }

        if ("payment.failed".equals(eventType)) {
            // Once settled, completed, refunded, or already failed, a late failure event
            // is out-of-order and must not corrupt the final state.
            if (current == PaymentStatus.SETTLED
                    || current == PaymentStatus.COMPLETED
                    || current.isTerminal()) {
                return WebhookProcessingStatus.IGNORED_OUT_OF_ORDER;
            }
            tx.transitionTo(PaymentStatus.FAILED);
            tx.setFailureReason(payload.failureReason() != null ? payload.failureReason() : "Failed via provider webhook");
            return WebhookProcessingStatus.PROCESSED;
        }

        throw new IllegalArgumentException("Unsupported webhook eventType: " + eventType);
    }

    private void advanceToCompleted(Transaction tx) {
        if (tx.getStatus() == PaymentStatus.INITIATED) {
            tx.transitionTo(PaymentStatus.AUTHORIZED);
        }
        if (tx.getStatus() == PaymentStatus.AUTHORIZED) {
            tx.transitionTo(PaymentStatus.CAPTURED);
        }
        if (tx.getStatus() == PaymentStatus.CAPTURED) {
            tx.transitionTo(PaymentStatus.SETTLED);
        }
        if (tx.getStatus() == PaymentStatus.SETTLED) {
            tx.transitionTo(PaymentStatus.COMPLETED);
        }
    }

    private ProviderWebhookPayload parsePayload(String rawPayload) {
        try {
            ProviderWebhookPayload payload = objectMapper.readValue(rawPayload, ProviderWebhookPayload.class);
            if (payload.eventId() == null || payload.eventId().isBlank()
                    || payload.eventType() == null || payload.eventType().isBlank()
                    || payload.transactionReference() == null || payload.transactionReference().isBlank()) {
                throw new IllegalArgumentException("Webhook payload requires eventId, eventType, and transactionReference");
            }
            return payload;
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Malformed webhook JSON payload");
        }
    }
}
