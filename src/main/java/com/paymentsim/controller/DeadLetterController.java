package com.paymentsim.controller;

import com.paymentsim.domain.Transaction;
import com.paymentsim.dto.DeadLetterResponse;
import com.paymentsim.dto.PaymentRequest;
import com.paymentsim.dto.PaymentResponse;
import com.paymentsim.service.DeadLetterService;
import com.paymentsim.service.IdempotencyService.IdempotentResult;
import com.paymentsim.service.PaymentService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/dlq")
public class DeadLetterController {

    private final DeadLetterService deadLetterService;
    private final PaymentService paymentService;

    public DeadLetterController(DeadLetterService deadLetterService, PaymentService paymentService) {
        this.deadLetterService = deadLetterService;
        this.paymentService = paymentService;
    }

    @GetMapping
    public List<DeadLetterResponse> listEntries() {
        return deadLetterService.listAll();
    }

    /**
     * Replays a dead-lettered payment by submitting a new payment attempt while keeping
     * the original FAILED transaction immutable for audit history.
     */
    @PostMapping("/{id}/retry")
    public ResponseEntity<PaymentResponse> retryEntry(@PathVariable Long id) {
        Transaction original = deadLetterService.getOriginalTransaction(id);
        String retryKey = "dlq-retry-" + id + "-" + UUID.randomUUID();
        PaymentRequest retryRequest = new PaymentRequest(
                original.getMerchantId(),
                original.getCustomerId(),
                original.getAmount(),
                original.getCurrency(),
                false
        );
        IdempotentResult result = paymentService.submitPayment(retryKey, retryRequest);
        deadLetterService.markRetried(id, result.response().referenceId());
        return ResponseEntity.status(result.httpStatus()).body(result.response());
    }

    @PostMapping("/{id}/resolve")
    public DeadLetterResponse resolveEntry(@PathVariable Long id) {
        return deadLetterService.markResolved(id);
    }
}
