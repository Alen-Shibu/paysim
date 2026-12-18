package com.paymentsim.domain;

/**
 * Lifecycle states of a simulated payment transaction.
 *
 * Happy path: INITIATED -> AUTHORIZED -> CAPTURED -> SETTLED -> COMPLETED.
 * Terminal states: FAILED and REFUNDED (no further transitions allowed).
 */
public enum PaymentStatus {
    INITIATED,
    AUTHORIZED,
    CAPTURED,
    SETTLED,
    COMPLETED,
    FAILED,
    REFUNDED;

    public boolean isTerminal() {
        return this == FAILED || this == REFUNDED;
    }
}
