package com.paymentsim;

import com.paymentsim.domain.PaymentStatus;
import com.paymentsim.dto.PaymentRequest;
import com.paymentsim.dto.PaymentResponse;
import com.paymentsim.repository.TransactionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class IdempotencyAndPaymentApiTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private TransactionRepository transactionRepository;

    @Test
    void sequentialAndConcurrentDuplicateKeysDoNotDoubleProcess() throws Exception {
        String idempotencyKey = "idem-concurrent-" + UUID.randomUUID();
        PaymentRequest request = new PaymentRequest("MERCH-10", "CUST-20", new BigDecimal("149.99"), "USD");

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);

        List<Callable<ResponseEntity<PaymentResponse>>> tasks = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            tasks.add(() -> {
                ready.countDown();
                start.await();
                HttpHeaders headers = new HttpHeaders();
                headers.setContentType(MediaType.APPLICATION_JSON);
                headers.set("Idempotency-Key", idempotencyKey);
                return restTemplate.postForEntity("/api/payments", new HttpEntity<>(request, headers), PaymentResponse.class);
            });
        }

        List<Future<ResponseEntity<PaymentResponse>>> futures = tasks.stream().map(pool::submit).toList();
        ready.await();
        start.countDown();

        List<ResponseEntity<PaymentResponse>> responses = new ArrayList<>();
        for (Future<ResponseEntity<PaymentResponse>> f : futures) {
            responses.add(f.get());
        }
        pool.shutdown();

        assertThat(responses).allSatisfy(resp -> {
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            assertThat(resp.getBody()).isNotNull();
            assertThat(resp.getBody().status()).isEqualTo(PaymentStatus.AUTHORIZED);
        });

        Set<String> referenceIds = responses.stream()
                .map(r -> r.getBody().referenceId())
                .collect(Collectors.toSet());
        assertThat(referenceIds).hasSize(1);
        assertThat(transactionRepository.findByIdempotencyKey(idempotencyKey)).isPresent();
    }

    @Test
    void rejectsReusedIdempotencyKeyWithDifferentPayload() {
        String key = "idem-mismatch-" + UUID.randomUUID();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);

        PaymentRequest first = new PaymentRequest("MERCH-1", "CUST-1", new BigDecimal("50.00"), "USD");
        ResponseEntity<PaymentResponse> firstResp = restTemplate.postForEntity(
                "/api/payments", new HttpEntity<>(first, headers), PaymentResponse.class);
        assertThat(firstResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        PaymentRequest differentAmount = new PaymentRequest("MERCH-1", "CUST-1", new BigDecimal("75.00"), "USD");
        ResponseEntity<String> conflictResp = restTemplate.postForEntity(
                "/api/payments", new HttpEntity<>(differentAmount, headers), String.class);
        assertThat(conflictResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void rejectsInvalidStateTransitionViaApi() {
        String key = "idem-transition-" + UUID.randomUUID();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);

        PaymentRequest req = new PaymentRequest("MERCH-1", "CUST-1", new BigDecimal("25.00"), "USD");
        PaymentResponse created = restTemplate.postForEntity(
                "/api/payments", new HttpEntity<>(req, headers), PaymentResponse.class).getBody();
        assertThat(created).isNotNull();

        ResponseEntity<PaymentResponse> failed = restTemplate.postForEntity(
                "/api/payments/{ref}/transition?targetStatus=FAILED",
                null, PaymentResponse.class, created.referenceId());
        assertThat(failed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(failed.getBody().status()).isEqualTo(PaymentStatus.FAILED);

        ResponseEntity<String> invalid = restTemplate.postForEntity(
                "/api/payments/{ref}/transition?targetStatus=COMPLETED",
                null, String.class, created.referenceId());
        assertThat(invalid.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }
}
