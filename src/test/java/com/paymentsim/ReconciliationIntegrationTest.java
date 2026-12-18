package com.paymentsim;

import com.paymentsim.domain.MismatchType;
import com.paymentsim.domain.PaymentStatus;
import com.paymentsim.domain.ProviderTransaction;
import com.paymentsim.domain.ReconciliationStatus;
import com.paymentsim.domain.Transaction;
import com.paymentsim.dto.PaymentRequest;
import com.paymentsim.dto.PaymentResponse;
import com.paymentsim.dto.ReconciliationReportResponse;
import com.paymentsim.repository.ProviderTransactionRepository;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReconciliationIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private ProviderTransactionRepository providerTransactionRepository;

    @Test
    void detectsStatusAmountAndMissingRecordMismatches() {
        // 1. Clean payment matching provider
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", "recon-clean-" + UUID.randomUUID());
        PaymentRequest cleanReq = new PaymentRequest("MERCH-R", "CUST-R", new BigDecimal("50.00"), "USD");
        PaymentResponse clean = restTemplate.postForEntity(
                "/api/payments", new HttpEntity<>(cleanReq, headers), PaymentResponse.class).getBody();
        assertThat(clean).isNotNull();

        // 2. Status mismatch: internal AUTHORIZED, provider COMPLETED (simulates missed webhook)
        headers.set("Idempotency-Key", "recon-status-" + UUID.randomUUID());
        PaymentResponse statusDrift = restTemplate.postForEntity(
                "/api/payments", new HttpEntity<>(cleanReq, headers), PaymentResponse.class).getBody();
        ProviderTransaction statusDriftProvider = providerTransactionRepository
                .findByTransactionReference(statusDrift.referenceId()).orElseThrow();
        statusDriftProvider.setProviderStatus(PaymentStatus.COMPLETED);
        providerTransactionRepository.save(statusDriftProvider);

        // 3. Amount mismatch
        String amountMismatchRef = "PAY-AMT-" + UUID.randomUUID().toString().substring(0, 8);
        Transaction amtInternal = new Transaction(amountMismatchRef, "idem-amt-" + UUID.randomUUID(),
                "MERCH-R", "CUST-R", new BigDecimal("100.00"), "USD");
        amtInternal.transitionTo(PaymentStatus.AUTHORIZED);
        transactionRepository.save(amtInternal);
        providerTransactionRepository.save(new ProviderTransaction(
                "PRV-AMT-" + UUID.randomUUID().toString().substring(0, 8),
                amountMismatchRef,
                new BigDecimal("90.00"),
                "USD",
                PaymentStatus.AUTHORIZED
        ));

        // 4. Missing in provider
        String missingProviderRef = "PAY-NOPRV-" + UUID.randomUUID().toString().substring(0, 8);
        Transaction missingPrv = new Transaction(missingProviderRef, "idem-noprv-" + UUID.randomUUID(),
                "MERCH-R", "CUST-R", new BigDecimal("35.00"), "USD");
        missingPrv.transitionTo(PaymentStatus.AUTHORIZED);
        transactionRepository.save(missingPrv);

        // 5. Missing in internal
        String missingInternalRef = "PAY-ORPHAN-" + UUID.randomUUID().toString().substring(0, 8);
        providerTransactionRepository.save(new ProviderTransaction(
                "PRV-ORPHAN-" + UUID.randomUUID().toString().substring(0, 8),
                missingInternalRef,
                new BigDecimal("42.00"),
                "USD",
                PaymentStatus.COMPLETED
        ));

        ResponseEntity<ReconciliationReportResponse> resp = restTemplate.postForEntity(
                "/api/reconciliation/run", null, ReconciliationReportResponse.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        ReconciliationReportResponse report = resp.getBody();
        assertThat(report).isNotNull();
        assertThat(report.status()).isEqualTo(ReconciliationStatus.MISMATCHES_FOUND);
        assertThat(report.mismatches())
                .anyMatch(m -> m.transactionReference().equals(statusDrift.referenceId())
                        && m.mismatchType() == MismatchType.STATUS_MISMATCH)
                .anyMatch(m -> m.transactionReference().equals(amountMismatchRef)
                        && m.mismatchType() == MismatchType.AMOUNT_MISMATCH)
                .anyMatch(m -> m.transactionReference().equals(missingProviderRef)
                        && m.mismatchType() == MismatchType.MISSING_IN_PROVIDER)
                .anyMatch(m -> m.transactionReference().equals(missingInternalRef)
                        && m.mismatchType() == MismatchType.MISSING_IN_INTERNAL);
    }
}
