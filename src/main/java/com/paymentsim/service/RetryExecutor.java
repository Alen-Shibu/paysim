package com.paymentsim.service;

import com.paymentsim.config.SimulatorProperties;
import com.paymentsim.provider.ProviderCallException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * Retries transient provider failures with exponential backoff.
 * Kept as a plain loop rather than an annotation proxy so backoff timing and
 * failure handling are completely transparent.
 */
@Component
public class RetryExecutor {

    private static final Logger log = LoggerFactory.getLogger(RetryExecutor.class);

    private final SimulatorProperties properties;

    public RetryExecutor(SimulatorProperties properties) {
        this.properties = properties;
    }

    public <T> T executeWithBackoff(String operationName, Supplier<T> action) {
        int maxAttempts = Math.max(1, properties.getRetry().getMaxAttempts());
        long backoffMs = Math.max(0, properties.getRetry().getInitialBackoffMs());
        double multiplier = Math.max(1.0, properties.getRetry().getMultiplier());

        ProviderCallException lastFailure = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return action.get();
            } catch (ProviderCallException ex) {
                lastFailure = ex;
                log.warn("{} failed on attempt {}/{}: {}", operationName, attempt, maxAttempts, ex.getMessage());

                if (attempt < maxAttempts && backoffMs > 0) {
                    sleepBackoff(backoffMs);
                    backoffMs = Math.round(backoffMs * multiplier);
                }
            }
        }

        throw new RetryExhaustedException(maxAttempts, lastFailure);
    }

    private void sleepBackoff(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderCallException("Retry backoff interrupted");
        }
    }
}
