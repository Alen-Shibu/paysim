package com.paymentsim.service;

public class RetryExhaustedException extends RuntimeException {

    private final int attempts;
    private final String lastError;

    public RetryExhaustedException(int attempts, Throwable cause) {
        super("Provider call failed after " + attempts + " attempts: " + cause.getMessage(), cause);
        this.attempts = attempts;
        this.lastError = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }
}
