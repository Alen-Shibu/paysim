package com.paymentsim.domain;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Explicit, declarative finite state machine for payment transactions.
 *
 * Keeping the transition table in one place guarantees that API endpoints,
 * retry workers, and asynchronous webhook handlers all obey the exact same rules
 * (for example, a late webhook can never move a FAILED transaction to COMPLETED).
 */
public final class PaymentStateMachine {

    private static final Map<PaymentStatus, Set<PaymentStatus>> ALLOWED_TRANSITIONS = new EnumMap<>(PaymentStatus.class);

    static {
        ALLOWED_TRANSITIONS.put(PaymentStatus.INITIATED,
                EnumSet.of(PaymentStatus.AUTHORIZED, PaymentStatus.FAILED));
        ALLOWED_TRANSITIONS.put(PaymentStatus.AUTHORIZED,
                EnumSet.of(PaymentStatus.CAPTURED, PaymentStatus.FAILED));
        ALLOWED_TRANSITIONS.put(PaymentStatus.CAPTURED,
                EnumSet.of(PaymentStatus.SETTLED, PaymentStatus.FAILED, PaymentStatus.REFUNDED));
        ALLOWED_TRANSITIONS.put(PaymentStatus.SETTLED,
                EnumSet.of(PaymentStatus.COMPLETED, PaymentStatus.REFUNDED));
        ALLOWED_TRANSITIONS.put(PaymentStatus.COMPLETED,
                EnumSet.of(PaymentStatus.REFUNDED));
        // Terminal states: once FAILED or REFUNDED, the record is immutable for audit safety.
        ALLOWED_TRANSITIONS.put(PaymentStatus.FAILED, EnumSet.noneOf(PaymentStatus.class));
        ALLOWED_TRANSITIONS.put(PaymentStatus.REFUNDED, EnumSet.noneOf(PaymentStatus.class));
    }

    private PaymentStateMachine() {
    }

    public static boolean canTransition(PaymentStatus from, PaymentStatus to) {
        if (from == null || to == null) {
            return false;
        }
        return ALLOWED_TRANSITIONS.getOrDefault(from, Set.of()).contains(to);
    }

    public static void validateTransition(PaymentStatus from, PaymentStatus to) {
        if (!canTransition(from, to)) {
            throw new InvalidStateTransitionException(from, to);
        }
    }
}
