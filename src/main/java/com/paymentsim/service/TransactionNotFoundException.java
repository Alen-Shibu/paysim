package com.paymentsim.service;

public class TransactionNotFoundException extends RuntimeException {
    public TransactionNotFoundException(String referenceId) {
        super("Transaction not found: " + referenceId);
    }
}
