package com.paymentsim.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.paymentsim.domain.IdempotencyRecord;
import com.paymentsim.domain.IdempotencyStatus;
import com.paymentsim.dto.PaymentRequest;
import com.paymentsim.dto.PaymentResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Supplier;

/**
 * Enforces request idempotency using MySQL's UNIQUE constraint on idempotency_keys.
 *
 * Why DB unique constraint instead of SELECT-then-INSERT?
 * Under concurrent duplicate requests, two threads running SELECT simultaneously
 * would both observe no row and both proceed to charge the payment. Attempting an
 * INSERT directly lets InnoDB serialize the race and reject all but one caller
 * with a duplicate-key DataIntegrityViolationException.
 */
@Service
public class IdempotencyService {

    private static final int MAX_WAIT_POLLS = 60;
    private static final long POLL_INTERVAL_MS = 50;

    private final IdempotencyStore store;
    private final ObjectMapper objectMapper;

    public IdempotencyService(IdempotencyStore store, ObjectMapper objectMapper) {
        this.store = store;
        this.objectMapper = objectMapper;
    }

    public IdempotentResult execute(String idempotencyKey, PaymentRequest request,
                                    Supplier<PaymentExecutionResult> action) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new MissingIdempotencyKeyException("Idempotency-Key header is required");
        }

        String requestHash = hashRequest(request);

        try {
            store.insertInProgress(idempotencyKey, requestHash);
        } catch (DataIntegrityViolationException duplicateKey) {
            // Another request already inserted this key; replay its stored response.
            return replayExisting(idempotencyKey, requestHash);
        }

        try {
            PaymentExecutionResult result = action.get();
            String json = serialize(result.response());
            if (result.httpStatus() >= 400) {
                store.markFailed(idempotencyKey, result.httpStatus(), json, result.response().id());
            } else {
                store.markCompleted(idempotencyKey, result.httpStatus(), json, result.response().id());
            }
            return new IdempotentResult(result.httpStatus(), result.response(), false);
        } catch (RuntimeException ex) {
            store.markFailed(idempotencyKey, 500, "{\"error\":\"" + sanitize(ex.getMessage()) + "\"}", null);
            throw ex;
        }
    }

    private IdempotentResult replayExisting(String idempotencyKey, String requestHash) {
        for (int attempt = 0; attempt < MAX_WAIT_POLLS; attempt++) {
            IdempotencyRecord existing = store.findByKey(idempotencyKey)
                    .orElseThrow(() -> new IdempotencyConflictException(
                            "Idempotency key disappeared during concurrent lookup: " + idempotencyKey));

            if (!existing.getRequestHash().equals(requestHash)) {
                throw new IdempotencyConflictException(
                        "Idempotency-Key was already used with a different payment payload");
            }

            if (existing.getStatus() != IdempotencyStatus.IN_PROGRESS) {
                PaymentResponse storedResponse = deserialize(existing.getResponseBody());
                int status = existing.getHttpStatus() != null ? existing.getHttpStatus() : 200;
                return new IdempotentResult(status, storedResponse, true);
            }

            try {
                Thread.sleep(POLL_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IdempotencyConflictException("Interrupted while waiting for in-progress request");
            }
        }

        throw new IdempotencyConflictException(
                "A request with this Idempotency-Key is still in progress; please retry shortly");
    }

    public String hashRequest(PaymentRequest request) {
        String canonical = request.merchantId().trim() + "|"
                + request.customerId().trim() + "|"
                + request.amount().stripTrailingZeros().toPlainString() + "|"
                + request.currency().trim().toUpperCase() + "|"
                + request.simulateFailure();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashBytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }

    private String serialize(PaymentResponse response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize idempotent response", e);
        }
    }

    private PaymentResponse deserialize(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, PaymentResponse.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize stored idempotent response", e);
        }
    }

    private String sanitize(String msg) {
        return msg == null ? "Unexpected error" : msg.replace("\"", "'");
    }

    public record PaymentExecutionResult(int httpStatus, PaymentResponse response) {
    }

    public record IdempotentResult(int httpStatus, PaymentResponse response, boolean replayed) {
    }
}
