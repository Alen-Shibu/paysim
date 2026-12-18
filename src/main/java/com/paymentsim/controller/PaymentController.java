package com.paymentsim.controller;

import com.paymentsim.domain.PaymentStatus;
import com.paymentsim.dto.PaymentRequest;
import com.paymentsim.dto.PaymentResponse;
import com.paymentsim.service.IdempotencyService.IdempotentResult;
import com.paymentsim.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping
    public ResponseEntity<PaymentResponse> createPayment(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody PaymentRequest request) {
        IdempotentResult result = paymentService.submitPayment(idempotencyKey, request);
        return ResponseEntity.status(result.httpStatus())
                .header("X-Idempotent-Replay", Boolean.toString(result.replayed()))
                .body(result.response());
    }

    @GetMapping
    public List<PaymentResponse> listPayments() {
        return paymentService.listPayments();
    }

    @GetMapping("/{referenceId}")
    public PaymentResponse getPayment(@PathVariable String referenceId) {
        return paymentService.getPayment(referenceId);
    }

    @PostMapping("/{referenceId}/transition")
    public PaymentResponse transitionPayment(
            @PathVariable String referenceId,
            @RequestParam PaymentStatus targetStatus) {
        return paymentService.transitionPayment(referenceId, targetStatus);
    }
}
