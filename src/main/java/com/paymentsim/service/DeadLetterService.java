package com.paymentsim.service;

import com.paymentsim.domain.DeadLetterEntry;
import com.paymentsim.domain.DlqStatus;
import com.paymentsim.domain.Transaction;
import com.paymentsim.dto.DeadLetterResponse;
import com.paymentsim.repository.DeadLetterRepository;
import com.paymentsim.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class DeadLetterService {

    private final DeadLetterRepository deadLetterRepository;
    private final TransactionRepository transactionRepository;

    public DeadLetterService(DeadLetterRepository deadLetterRepository,
                             TransactionRepository transactionRepository) {
        this.deadLetterRepository = deadLetterRepository;
        this.transactionRepository = transactionRepository;
    }

    @Transactional
    public DeadLetterEntry enqueue(Transaction tx, String operation, int attempts, String lastError) {
        String truncatedError = lastError != null && lastError.length() > 1000
                ? lastError.substring(0, 1000)
                : (lastError != null ? lastError : "Unknown provider error");
        return deadLetterRepository.save(
                new DeadLetterEntry(tx.getId(), tx.getReferenceId(), operation, attempts, truncatedError));
    }

    @Transactional(readOnly = true)
    public List<DeadLetterResponse> listAll() {
        return deadLetterRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(DeadLetterResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public DeadLetterEntry getEntry(Long id) {
        return deadLetterRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("DLQ entry not found: " + id));
    }

    @Transactional(readOnly = true)
    public Transaction getOriginalTransaction(Long dlqId) {
        DeadLetterEntry entry = getEntry(dlqId);
        return transactionRepository.findById(entry.getTransactionId())
                .orElseThrow(() -> new TransactionNotFoundException(entry.getTransactionReference()));
    }

    @Transactional
    public DeadLetterResponse markRetried(Long id, String retryTransactionReference) {
        DeadLetterEntry entry = getEntry(id);
        if (entry.getStatus() != DlqStatus.PENDING) {
            throw new IllegalStateException("DLQ entry " + id + " is already " + entry.getStatus());
        }
        entry.markRetried(retryTransactionReference);
        return DeadLetterResponse.from(deadLetterRepository.save(entry));
    }

    @Transactional
    public DeadLetterResponse markResolved(Long id) {
        DeadLetterEntry entry = getEntry(id);
        if (entry.getStatus() != DlqStatus.PENDING) {
            throw new IllegalStateException("DLQ entry " + id + " is already " + entry.getStatus());
        }
        entry.markResolved();
        return DeadLetterResponse.from(deadLetterRepository.save(entry));
    }
}
