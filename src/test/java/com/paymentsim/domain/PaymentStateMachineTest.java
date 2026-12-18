package com.paymentsim.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentStateMachineTest {

    private Transaction newInitiatedTx() {
        return new Transaction("TX-1", "KEY-1", "MERCH-1", "CUST-1", new BigDecimal("100.00"), "USD");
    }

    @Test
    void allowsHappyPathThroughCompletionAndRefund() {
        Transaction tx = newInitiatedTx();
        assertThat(tx.getStatus()).isEqualTo(PaymentStatus.INITIATED);

        tx.transitionTo(PaymentStatus.AUTHORIZED);
        tx.transitionTo(PaymentStatus.CAPTURED);
        tx.transitionTo(PaymentStatus.SETTLED);
        tx.transitionTo(PaymentStatus.COMPLETED);
        assertThat(tx.getStatus()).isEqualTo(PaymentStatus.COMPLETED);

        tx.transitionTo(PaymentStatus.REFUNDED);
        assertThat(tx.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(tx.getStatus().isTerminal()).isTrue();
    }

    @Test
    void allowsFailureFromPreSettlementStates() {
        Transaction tx1 = newInitiatedTx();
        tx1.transitionTo(PaymentStatus.FAILED);
        assertThat(tx1.getStatus()).isEqualTo(PaymentStatus.FAILED);

        Transaction tx2 = newInitiatedTx();
        tx2.transitionTo(PaymentStatus.AUTHORIZED);
        tx2.transitionTo(PaymentStatus.FAILED);
        assertThat(tx2.getStatus()).isEqualTo(PaymentStatus.FAILED);

        Transaction tx3 = newInitiatedTx();
        tx3.transitionTo(PaymentStatus.AUTHORIZED);
        tx3.transitionTo(PaymentStatus.CAPTURED);
        tx3.transitionTo(PaymentStatus.FAILED);
        assertThat(tx3.getStatus()).isEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void rejectsTransitionsOutOfTerminalFailedState() {
        Transaction tx = newInitiatedTx();
        tx.transitionTo(PaymentStatus.FAILED);

        assertThatThrownBy(() -> tx.transitionTo(PaymentStatus.COMPLETED))
                .isInstanceOf(InvalidStateTransitionException.class)
                .hasMessageContaining("FAILED -> COMPLETED");

        assertThatThrownBy(() -> tx.transitionTo(PaymentStatus.AUTHORIZED))
                .isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void rejectsSkippingLifecycleStagesOrMovingBackward() {
        Transaction tx = newInitiatedTx();
        assertThatThrownBy(() -> tx.transitionTo(PaymentStatus.COMPLETED))
                .isInstanceOf(InvalidStateTransitionException.class);

        tx.transitionTo(PaymentStatus.AUTHORIZED);
        assertThatThrownBy(() -> tx.transitionTo(PaymentStatus.SETTLED))
                .isInstanceOf(InvalidStateTransitionException.class);

        assertThatThrownBy(() -> tx.transitionTo(PaymentStatus.INITIATED))
                .isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void rejectsTransitionsOutOfRefundedState() {
        Transaction tx = newInitiatedTx();
        tx.transitionTo(PaymentStatus.AUTHORIZED);
        tx.transitionTo(PaymentStatus.CAPTURED);
        tx.transitionTo(PaymentStatus.SETTLED);
        tx.transitionTo(PaymentStatus.COMPLETED);
        tx.transitionTo(PaymentStatus.REFUNDED);

        assertThatThrownBy(() -> tx.transitionTo(PaymentStatus.COMPLETED))
                .isInstanceOf(InvalidStateTransitionException.class);
    }
}
