package com.paymentsim.provider;

import com.paymentsim.config.SimulatorProperties;
import com.paymentsim.domain.PaymentStatus;
import com.paymentsim.domain.ProviderTransaction;
import com.paymentsim.repository.ProviderTransactionRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Simulates an external payment gateway (e.g. Stripe/Adyen) with configurable
 * network latency and transient failure injection (~10% by default).
 *
 * Also persists a provider-side ledger entry in {@code provider_transactions}
 * so the reconciliation job has an independent source of truth to compare against.
 */
@Component
public class SimulatedPaymentProvider {

    private final SimulatorProperties properties;
    private final ProviderTransactionRepository providerRepository;

    public SimulatedPaymentProvider(SimulatorProperties properties,
                                    ProviderTransactionRepository providerRepository) {
        this.properties = properties;
        this.providerRepository = providerRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ProviderChargeResult authorize(String transactionReference, BigDecimal amount, String currency) {
        return authorize(transactionReference, amount, currency, false);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ProviderChargeResult authorize(String transactionReference, BigDecimal amount,
                                          String currency, boolean forceFailure) {
        simulateNetworkDelay();

        if (forceFailure || shouldFail(transactionReference)) {
            throw new ProviderCallException(
                    "Simulated provider timeout/503 while authorizing " + transactionReference);
        }

        // If a previous retry partially succeeded on provider side, return the existing provider ref.
        ProviderTransaction record = providerRepository.findByTransactionReference(transactionReference)
                .orElseGet(() -> {
                    String providerRef = "PRV-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(Locale.ROOT);
                    return providerRepository.save(new ProviderTransaction(
                            providerRef,
                            transactionReference,
                            amount,
                            currency,
                            PaymentStatus.AUTHORIZED
                    ));
                });

        return new ProviderChargeResult(record.getProviderReference(), record.getProviderStatus());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordProviderStatus(String transactionReference, String providerReference,
                                     BigDecimal amount, String currency, PaymentStatus status) {
        ProviderTransaction record = providerRepository.findByTransactionReference(transactionReference)
                .orElseGet(() -> new ProviderTransaction(
                        providerReference != null ? providerReference
                                : "PRV-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(Locale.ROOT),
                        transactionReference,
                        amount,
                        currency,
                        status
                ));
        record.setProviderStatus(status);
        providerRepository.save(record);
    }

    private boolean shouldFail(String transactionReference) {
        // Explicit prefix hook makes deterministic demos and tests easy without mocks.
        if (transactionReference != null && transactionReference.contains("FORCE_FAIL")) {
            return true;
        }
        double failureRate = properties.getProvider().getFailureRate();
        return failureRate > 0.0 && ThreadLocalRandom.current().nextDouble() < failureRate;
    }

    private void simulateNetworkDelay() {
        long min = properties.getProvider().getMinDelayMs();
        long max = properties.getProvider().getMaxDelayMs();
        if (max <= 0 || max < min) {
            return;
        }
        long delay = (min == max) ? min : ThreadLocalRandom.current().nextLong(min, max + 1);
        if (delay > 0) {
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ProviderCallException("Interrupted during simulated provider call");
            }
        }
    }

    public record ProviderChargeResult(String providerReference, PaymentStatus providerStatus) {
    }
}
