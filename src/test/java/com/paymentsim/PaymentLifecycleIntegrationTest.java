package com.paymentsim;

import com.paymentsim.config.SimulatorProperties;
import com.paymentsim.domain.DeadLetterEntry;
import com.paymentsim.domain.DlqStatus;
import com.paymentsim.domain.PaymentStatus;
import com.paymentsim.dto.DeadLetterResponse;
import com.paymentsim.dto.PaymentRequest;
import com.paymentsim.dto.PaymentResponse;
import com.paymentsim.dto.WebhookAckResponse;
import com.paymentsim.repository.DeadLetterRepository;
import com.paymentsim.service.HmacSignatureUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentLifecycleIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private SimulatorProperties properties;

    @Autowired
    private DeadLetterRepository deadLetterRepository;

    @Test
    void validatesMissingIdempotencyKeyAndInvalidPayload() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        PaymentRequest validReq = new PaymentRequest("MERCH-1", "CUST-1", new BigDecimal("10.00"), "USD");
        ResponseEntity<String> missingKey = restTemplate.postForEntity(
                "/api/payments", new HttpEntity<>(validReq, headers), String.class);
        assertThat(missingKey.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        headers.set("Idempotency-Key", "bad-payload-" + UUID.randomUUID());
        PaymentRequest negativeAmount = new PaymentRequest("MERCH-1", "CUST-1", new BigDecimal("-5.00"), "USD");
        ResponseEntity<String> badAmount = restTemplate.postForEntity(
                "/api/payments", new HttpEntity<>(negativeAmount, headers), String.class);
        assertThat(badAmount.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void completesFullPaymentAndRefundLifecycleAndRejectsPostRefundTransitions() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", "lifecycle-" + UUID.randomUUID());

        PaymentRequest req = new PaymentRequest("MERCH-L", "CUST-L", new BigDecimal("300.00"), "USD");
        PaymentResponse created = restTemplate.postForEntity(
                "/api/payments", new HttpEntity<>(req, headers), PaymentResponse.class).getBody();
        assertThat(created).isNotNull();
        assertThat(created.status()).isEqualTo(PaymentStatus.AUTHORIZED);

        String webhookPayload = """
                {"eventId":"evt-lc-%s","eventType":"payment.succeeded","transactionReference":"%s"}
                """.formatted(UUID.randomUUID(), created.referenceId());
        HttpHeaders whHeaders = new HttpHeaders();
        whHeaders.setContentType(MediaType.APPLICATION_JSON);
        whHeaders.set("X-Provider-Signature", HmacSignatureUtil.sign(webhookPayload, properties.getWebhook().getSecret()));
        WebhookAckResponse ack = restTemplate.postForEntity(
                "/api/webhooks/provider", new HttpEntity<>(webhookPayload, whHeaders), WebhookAckResponse.class).getBody();
        assertThat(ack.transactionStatus()).isEqualTo(PaymentStatus.COMPLETED);

        ResponseEntity<PaymentResponse> refunded = restTemplate.postForEntity(
                "/api/payments/{ref}/transition?targetStatus=REFUNDED",
                null, PaymentResponse.class, created.referenceId());
        assertThat(refunded.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(refunded.getBody().status()).isEqualTo(PaymentStatus.REFUNDED);

        ResponseEntity<String> invalidAfterRefund = restTemplate.postForEntity(
                "/api/payments/{ref}/transition?targetStatus=COMPLETED",
                null, String.class, created.referenceId());
        assertThat(invalidAfterRefund.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void dlqEntryCanBeMarkedResolvedAndCannotBeResolvedTwice() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", "dlq-resolve-" + UUID.randomUUID());

        PaymentRequest req = new PaymentRequest("MERCH-R", "CUST-R", new BigDecimal("99.00"), "USD", true);
        PaymentResponse failed = restTemplate.postForEntity(
                "/api/payments", new HttpEntity<>(req, headers), PaymentResponse.class).getBody();
        assertThat(failed).isNotNull();

        DeadLetterEntry entry = deadLetterRepository.findAllByOrderByCreatedAtDesc().stream()
                .filter(e -> e.getTransactionReference().equals(failed.referenceId()))
                .findFirst()
                .orElseThrow();

        ResponseEntity<DeadLetterResponse> resolved = restTemplate.postForEntity(
                "/api/dlq/{id}/resolve", null, DeadLetterResponse.class, entry.getId());
        assertThat(resolved.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resolved.getBody().status()).isEqualTo(DlqStatus.RESOLVED);

        ResponseEntity<String> secondResolve = restTemplate.postForEntity(
                "/api/dlq/{id}/resolve", null, String.class, entry.getId());
        assertThat(secondResolve.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }
}
