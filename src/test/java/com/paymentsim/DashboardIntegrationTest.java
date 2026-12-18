package com.paymentsim;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DashboardIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void dashboardPagesRenderAndSubmitFormsCleanly() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("merchantId", "MERCH-UI");
        form.add("customerId", "CUST-UI");
        form.add("amount", "45.00");
        form.add("currency", "USD");
        form.add("idempotencyKey", "ui-key-" + UUID.randomUUID());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        ResponseEntity<String> submitResp = restTemplate.postForEntity(
                "/dashboard/payments", new HttpEntity<>(form, headers), String.class);
        assertThat(submitResp.getStatusCode().is3xxRedirection()
                || submitResp.getStatusCode() == HttpStatus.OK).isTrue();

        ResponseEntity<String> txPage = restTemplate.getForEntity("/dashboard", String.class);
        assertThat(txPage.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(txPage.getBody()).contains("Transaction Ledger");
        assertThat(txPage.getBody()).contains("MERCH-UI");

        ResponseEntity<String> dlqPage = restTemplate.getForEntity("/dlq", String.class);
        assertThat(dlqPage.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(dlqPage.getBody()).contains("Dead-Letter Queue");

        ResponseEntity<String> runRecon = restTemplate.postForEntity(
                "/dashboard/reconciliation/run", null, String.class);
        assertThat(runRecon.getStatusCode().is3xxRedirection()
                || runRecon.getStatusCode() == HttpStatus.OK).isTrue();

        ResponseEntity<String> reconPage = restTemplate.getForEntity("/reconciliation", String.class);
        assertThat(reconPage.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(reconPage.getBody()).contains("Reconciliation Report");
    }
}
