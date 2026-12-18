package com.paymentsim.service;

import com.paymentsim.domain.IdempotencyRecord;
import com.paymentsim.repository.IdempotencyRecordRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Separate Spring bean for REQUIRES_NEW transactions so idempotency key state
 * commits independently of the outer payment transaction (avoiding Spring AOP self-invocation issues).
 */
@Component
public class IdempotencyStore {

    private final IdempotencyRecordRepository repository;

    public IdempotencyStore(IdempotencyRecordRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public IdempotencyRecord insertInProgress(String key, String requestHash) {
        // Relies on MySQL UNIQUE constraint uk_idempotency_key to fail fast on concurrent duplicates.
        return repository.saveAndFlush(new IdempotencyRecord(key, requestHash));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public Optional<IdempotencyRecord> findByKey(String key) {
        return repository.findByIdempotencyKey(key);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markCompleted(String key, int httpStatus, String responseBody, Long transactionId) {
        IdempotencyRecord record = repository.findByIdempotencyKey(key)
                .orElseThrow(() -> new IllegalStateException("Idempotency record missing for key: " + key));
        record.markCompleted(httpStatus, responseBody, transactionId);
        repository.save(record);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(String key, int httpStatus, String responseBody, Long transactionId) {
        repository.findByIdempotencyKey(key).ifPresent(record -> {
            record.markFailed(httpStatus, responseBody, transactionId);
            repository.save(record);
        });
    }
}
