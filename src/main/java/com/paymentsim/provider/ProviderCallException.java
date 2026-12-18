package com.paymentsim.provider;

/**
 * Thrown when the simulated external payment provider experiences a timeout or 5xx error.
 */
public class ProviderCallException extends RuntimeException {
    public ProviderCallException(String message) {
        super(message);
    }
}
