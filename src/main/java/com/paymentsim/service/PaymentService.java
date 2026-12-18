package com.paymentsim.service;

import com.paymentsim.domain.PaymentStatus;
import com.paymentsim.domain.Transaction;
import com.paymentsim.dto.PaymentRequest;
import com.paymentsim.dto.PaymentResponse;
import com.paymentsim.repository.TransactionRepository;
import com.paymentsim.service.IdempotencyService.IdempotentResult;
import com.paymentsim.service.IdempotencyService.PaymentExecutionResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class PaymentService {

    private final TransactionRepository transactionRepository;
    private final IdempotencyService idempotencyService;
    private final TransactionTemplate transactionTemplate;

    public PaymentService(TransactionRepository transactionRepository,
                          IdempotencyService idempotencyService,
                          TransactionTemplate transactionTemplate) {
        this.transactionRepository = transactionRepository;
        this.idempotencyService = idempotencyService;
        this.transactionTemplate = transactionTemplate;
    }

    public IdempotentResult submitPayment(String idempotencyKey, PaymentRequest request) {
        return idempotencyService.execute(idempotencyKey, request,
                () -> transactionTemplate.execute(status -> createAndAuthorize(idempotencyKey, request)));
    }

    private PaymentExecutionResult createAndAuthorize(String idempotencyKey, PaymentRequest request) {
        String referenceId = "PAY-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(Locale.ROOT);
        Transaction tx = new Transaction(
                referenceId,
                idempotencyKey,
                request.merchantId().trim(),
                request.customerId().trim(),
                request.amount(),
                request.currency().trim().toUpperCase(Locale.ROOT)
        );
        tx.transitionTo(PaymentStatus.AUTHORIZED);
        Transaction saved = transactionRepository.save(tx);
        return new PaymentExecutionResult(201, PaymentResponse.from(saved));
    }

    @Transactional(readOnly = true)
    public List<PaymentResponse> listPayments() {
        return transactionRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(PaymentResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPayment(String referenceId) {
        Transaction tx = transactionRepository.findByReferenceId(referenceId)
                .orElseThrow(() -> new TransactionNotFoundException(referenceId));
        return PaymentResponse.from(tx);
    }

    @Transactional
    public PaymentResponse transitionPayment(String referenceId, PaymentStatus targetStatus) {
        Transaction tx = transactionRepository.findByReferenceId(referenceId)
                .orElseThrow(() -> new TransactionNotFoundException(referenceId));
        tx.transitionTo(targetStatus);
        return PaymentResponse.from(transactionRepository.save(tx));
    }
}
