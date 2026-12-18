package com.paymentsim.service;

import com.paymentsim.domain.PaymentStatus;
import com.paymentsim.domain.Transaction;
import com.paymentsim.dto.PaymentRequest;
import com.paymentsim.dto.PaymentResponse;
import com.paymentsim.provider.SimulatedPaymentProvider;
import com.paymentsim.provider.SimulatedPaymentProvider.ProviderChargeResult;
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
    private final SimulatedPaymentProvider provider;
    private final RetryExecutor retryExecutor;
    private final DeadLetterService deadLetterService;
    private final TransactionTemplate transactionTemplate;

    public PaymentService(TransactionRepository transactionRepository,
                          IdempotencyService idempotencyService,
                          SimulatedPaymentProvider provider,
                          RetryExecutor retryExecutor,
                          DeadLetterService deadLetterService,
                          TransactionTemplate transactionTemplate) {
        this.transactionRepository = transactionRepository;
        this.idempotencyService = idempotencyService;
        this.provider = provider;
        this.retryExecutor = retryExecutor;
        this.deadLetterService = deadLetterService;
        this.transactionTemplate = transactionTemplate;
    }

    public IdempotentResult submitPayment(String idempotencyKey, PaymentRequest request) {
        return idempotencyService.execute(idempotencyKey, request,
                () -> processPayment(idempotencyKey, request));
    }

    private PaymentExecutionResult processPayment(String idempotencyKey, PaymentRequest request) {
        // 1. Persist INITIATED transaction first so any downstream retry exhaustion
        //    can attach a DeadLetterEntry referencing a real persisted transaction.
        Transaction initiated = transactionTemplate.execute(status -> {
            String referenceId = "PAY-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(Locale.ROOT);
            Transaction tx = new Transaction(
                    referenceId,
                    idempotencyKey,
                    request.merchantId().trim(),
                    request.customerId().trim(),
                    request.amount(),
                    request.currency().trim().toUpperCase(Locale.ROOT)
            );
            return transactionRepository.save(tx);
        });

        try {
            // 2. Call the simulated provider with exponential backoff retries outside any
            //    open DB transaction so we don't hold MySQL connections idle during backoff sleeps.
            ProviderChargeResult chargeResult = retryExecutor.executeWithBackoff(
                    "PROVIDER_AUTHORIZE:" + initiated.getReferenceId(),
                    () -> provider.authorize(
                            initiated.getReferenceId(),
                            initiated.getAmount(),
                            initiated.getCurrency(),
                            request.simulateFailure()
                    )
            );

            Transaction authorized = transactionTemplate.execute(status -> {
                Transaction tx = transactionRepository.findById(initiated.getId()).orElseThrow();
                tx.setProviderReference(chargeResult.providerReference());
                tx.transitionTo(PaymentStatus.AUTHORIZED);
                return transactionRepository.save(tx);
            });
            return new PaymentExecutionResult(201, PaymentResponse.from(authorized));

        } catch (RetryExhaustedException exhausted) {
            Transaction failed = transactionTemplate.execute(status -> {
                Transaction tx = transactionRepository.findById(initiated.getId()).orElseThrow();
                tx.transitionTo(PaymentStatus.FAILED);
                tx.setFailureReason(exhausted.getMessage());
                Transaction saved = transactionRepository.save(tx);
                deadLetterService.enqueue(saved, "PROVIDER_AUTHORIZE",
                        exhausted.getAttempts(), exhausted.getLastError());
                return saved;
            });
            return new PaymentExecutionResult(502, PaymentResponse.from(failed));
        }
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
