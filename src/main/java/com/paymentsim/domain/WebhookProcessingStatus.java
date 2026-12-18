package com.paymentsim.domain;

public enum WebhookProcessingStatus {
    PROCESSED,
    DUPLICATE_IGNORED,
    IGNORED_OUT_OF_ORDER,
    TRANSACTION_NOT_FOUND
}
