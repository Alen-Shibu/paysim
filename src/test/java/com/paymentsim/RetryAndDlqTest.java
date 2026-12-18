package com.paymentsim;

import com.paymentsim.config.SimulatorProperties;
import com.paymentsim.domain.DeadLetterEntry;
import com.paymentsim.domain.DlqStatus;
import com.paymentsim.domain.PaymentStatus;
import com.paymentsim.dto.PaymentRequest;
import com.paymentsim.dto.PaymentResponse;
import com.paymentsim.provider.ProviderCallException;
import com.paymentsim.repository.DeadLetterRepository;
import com.paymentsim.service.RetryExecutor;
import com.paymentsim.service.RetryExhaustedException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RetryAndDlqTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private DeadLetterRepository deadLetterRepository;

    @Autowired
    private RetryExecutor retryExecutor;

    @Autowired
    private SimulatorProperties properties;

    @Test
    void retryExecutorSucceedsAfterTransientFailures() {
        AtomicInteger attempts = new AtomicInteger(0);

        String result = retryExecutor.executeWithBackoff("TEST_OP", () -> {
            if (attempts.incrementAndGet() < 3) {
                throw new ProviderCallException("Transient error");
            }
            return "OK";
        });

        assertThat(result).isEqualTo("OK");
        assertThat(attempts.get()).isEqualTo(3);
    }

    @Test
    void retryExecutorThrowsAfterMaxAttempts() {
        AtomicInteger attempts = new AtomicInteger(0);

        assertThatThrownBy(() -> retryExecutor.executeWithBackoff("FAIL_OP", () -> {
            attempts.incrementAndGet();
            throw new ProviderCallException("Permanent outage");
        }))
                .isInstanceOf(RetryExhaustedException.class)
                .hasMessageContaining("after " + properties.getRetry().getMaxAttempts() + " attempts");

        assertThat(attempts.get()).isEqualTo(properties.getRetry().getMaxAttempts());
    }

    @Test
    void exhaustedRetriesMoveTransactionToDeadLetterQueueAndCanBeReplayed() {
        String key = "dlq-key-" + UUID.randomUUID();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);

        PaymentRequest failingReq = new PaymentRequest(
                "MERCH-DLQ", "CUST-DLQ", new BigDecimal("210.00"), "USD", true);

        ResponseEntity<PaymentResponse> failedResp = restTemplate.postForEntity(
                "/api/payments", new HttpEntity<>(failingReq, headers), PaymentResponse.class);
        assertThat(failedResp.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(failedResp.getBody()).isNotNull();
        assertThat(failedResp.getBody().status()).isEqualTo(PaymentStatus.FAILED);

        String failedRef = failedResp.getBody().referenceId();

        // Duplicate request with the same Idempotency-Key must replay cached 502 without creating a second DLQ entry.
        ResponseEntity<PaymentResponse> replayed = restTemplate.postForEntity(
                "/api/payments", new HttpEntity<>(failingReq, headers), PaymentResponse.class);
        assertThat(replayed.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(replayed.getBody().referenceId()).isEqualTo(failedRef);

        List<DeadLetterEntry> entries = deadLetterRepository.findAllByOrderByCreatedAtDesc().stream()
                .filter(e -> e.getTransactionReference().equals(failedRef))
                .toList();
        assertThat(entries).hasSize(1);
        DeadLetterEntry dlqEntry = entries.get(0);
        assertThat(dlqEntry.getStatus()).isEqualTo(DlqStatus.PENDING);
        assertThat(dlqEntry.getAttempts()).isEqualTo(properties.getRetry().getMaxAttempts());

        // Replay via DLQ endpoint creates a new AUTHORIZED payment and marks DLQ entry RETRIED.
        ResponseEntity<PaymentResponse> retryResp = restTemplate.postForEntity(
                "/api/dlq/{id}/retry", null, PaymentResponse.class, dlqEntry.getId());
        assertThat(retryResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(retryResp.getBody().status()).isEqualTo(PaymentStatus.AUTHORIZED);
        assertThat(retryResp.getBody().referenceId()).isNotEqualTo(failedRef);

        DeadLetterEntry updated = deadLetterRepository.findById(dlqEntry.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(DlqStatus.RETRIED);
        assertThat(updated.getRetryTransactionReference()).isEqualTo(retryResp.getBody().referenceId());
    }
}
