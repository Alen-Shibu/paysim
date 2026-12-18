package com.paymentsim;

import com.paymentsim.config.SimulatorProperties;
import com.paymentsim.domain.PaymentStatus;
import com.paymentsim.domain.WebhookProcessingStatus;
import com.paymentsim.dto.PaymentRequest;
import com.paymentsim.dto.PaymentResponse;
import com.paymentsim.dto.WebhookAckResponse;
import com.paymentsim.repository.WebhookEventRepository;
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

class WebhookIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private SimulatorProperties properties;

    @Autowired
    private WebhookEventRepository webhookEventRepository;

    private PaymentResponse createPayment() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", "wh-pay-" + UUID.randomUUID());
        PaymentRequest req = new PaymentRequest("MERCH-WH", "CUST-WH", new BigDecimal("88.50"), "USD");
        return restTemplate.postForEntity("/api/payments", new HttpEntity<>(req, headers), PaymentResponse.class)
                .getBody();
    }

    private ResponseEntity<WebhookAckResponse> sendSignedWebhook(String rawJson) {
        String sig = HmacSignatureUtil.sign(rawJson, properties.getWebhook().getSecret());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Provider-Signature", sig);
        return restTemplate.postForEntity("/api/webhooks/provider", new HttpEntity<>(rawJson, headers), WebhookAckResponse.class);
    }

    @Test
    void rejectsWebhookWithInvalidHmacSignature() {
        PaymentResponse payment = createPayment();
        String payload = """
                {"eventId":"evt-bad-%s","eventType":"payment.succeeded","transactionReference":"%s"}
                """.formatted(UUID.randomUUID(), payment.referenceId());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Provider-Signature", "tampered-signature");

        ResponseEntity<String> resp = restTemplate.postForEntity(
                "/api/webhooks/provider", new HttpEntity<>(payload, headers), String.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void deduplicatesDuplicateWebhookEventIds() {
        PaymentResponse payment = createPayment();
        String eventId = "evt-dup-" + UUID.randomUUID();
        String payload = """
                {"eventId":"%s","eventType":"payment.succeeded","transactionReference":"%s","providerReference":"PRV-123"}
                """.formatted(eventId, payment.referenceId());

        ResponseEntity<WebhookAckResponse> first = sendSignedWebhook(payload);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(first.getBody().processingStatus()).isEqualTo(WebhookProcessingStatus.PROCESSED);
        assertThat(first.getBody().transactionStatus()).isEqualTo(PaymentStatus.COMPLETED);

        ResponseEntity<WebhookAckResponse> second = sendSignedWebhook(payload);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getBody().processingStatus()).isEqualTo(WebhookProcessingStatus.DUPLICATE_IGNORED);

        assertThat(webhookEventRepository.findByEventId(eventId)).isPresent();
    }

    @Test
    void ignoresOutOfOrderFailureAfterSucceededAndSucceededAfterFailed() {
        PaymentResponse completedPayment = createPayment();
        String successPayload = """
                {"eventId":"evt-ok-%s","eventType":"payment.succeeded","transactionReference":"%s"}
                """.formatted(UUID.randomUUID(), completedPayment.referenceId());
        assertThat(sendSignedWebhook(successPayload).getBody().transactionStatus())
                .isEqualTo(PaymentStatus.COMPLETED);

        String lateFailurePayload = """
                {"eventId":"evt-late-fail-%s","eventType":"payment.failed","transactionReference":"%s","failureReason":"Delayed timeout"}
                """.formatted(UUID.randomUUID(), completedPayment.referenceId());
        ResponseEntity<WebhookAckResponse> lateFailAck = sendSignedWebhook(lateFailurePayload);
        assertThat(lateFailAck.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(lateFailAck.getBody().processingStatus()).isEqualTo(WebhookProcessingStatus.IGNORED_OUT_OF_ORDER);
        assertThat(lateFailAck.getBody().transactionStatus()).isEqualTo(PaymentStatus.COMPLETED);

        PaymentResponse failedPayment = createPayment();
        String failurePayload = """
                {"eventId":"evt-fail-%s","eventType":"payment.failed","transactionReference":"%s","failureReason":"Insufficient funds"}
                """.formatted(UUID.randomUUID(), failedPayment.referenceId());
        assertThat(sendSignedWebhook(failurePayload).getBody().transactionStatus())
                .isEqualTo(PaymentStatus.FAILED);

        String lateSuccessPayload = """
                {"eventId":"evt-late-ok-%s","eventType":"payment.succeeded","transactionReference":"%s"}
                """.formatted(UUID.randomUUID(), failedPayment.referenceId());
        ResponseEntity<WebhookAckResponse> lateOkAck = sendSignedWebhook(lateSuccessPayload);
        assertThat(lateOkAck.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(lateOkAck.getBody().processingStatus()).isEqualTo(WebhookProcessingStatus.IGNORED_OUT_OF_ORDER);
        assertThat(lateOkAck.getBody().transactionStatus()).isEqualTo(PaymentStatus.FAILED);
    }
}
