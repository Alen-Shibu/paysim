package com.paymentsim.domain;

/**
 * Raised when code attempts a disallowed payment state transition (e.g. FAILED -> COMPLETED).
 */
public class InvalidStateTransitionException extends RuntimeException {

    private final PaymentStatus from;
    private final PaymentStatus to;

    public InvalidStateTransitionException(PaymentStatus from, PaymentStatus to) {
        super("Invalid payment state transition: " + from + " -> " + to);
        this.from = from;
        this.to = to;
    }

    public PaymentStatus getFrom() {
        return from;
    }

    public PaymentStatus getTo() {
        return to;
    }
}
