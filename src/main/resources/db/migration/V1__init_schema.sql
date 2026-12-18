-- InnoDB is required across all tables for ACID transactions, row-level locking,
-- and reliable foreign key / unique constraint enforcement under concurrency.

CREATE TABLE transactions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    reference_id VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    merchant_id VARCHAR(64) NOT NULL,
    customer_id VARCHAR(64) NOT NULL,
    amount DECIMAL(19, 4) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(32) NOT NULL,
    provider_reference VARCHAR(128) NULL,
    failure_reason VARCHAR(512) NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uk_transactions_reference UNIQUE (reference_id),
    CONSTRAINT uk_transactions_idempotency UNIQUE (idempotency_key),
    INDEX idx_transactions_status (status),
    INDEX idx_transactions_created_at (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE idempotency_keys (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    http_status INT NULL,
    response_body TEXT NULL,
    transaction_id BIGINT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    -- Enforces concurrency-safe idempotency at the database level rather than
    -- relying on a race-prone SELECT-then-INSERT check in application memory.
    CONSTRAINT uk_idempotency_key UNIQUE (idempotency_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE webhook_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    event_id VARCHAR(128) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    transaction_reference VARCHAR(64) NOT NULL,
    payload TEXT NOT NULL,
    signature VARCHAR(128) NOT NULL,
    processing_status VARCHAR(32) NOT NULL,
    received_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    -- Providers guarantee at-least-once delivery; this unique constraint prevents
    -- duplicate webhook deliveries from applying the same event twice.
    CONSTRAINT uk_webhook_event_id UNIQUE (event_id),
    INDEX idx_webhook_tx_ref (transaction_reference)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE dead_letter_queue (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    transaction_id BIGINT NOT NULL,
    transaction_reference VARCHAR(64) NOT NULL,
    operation VARCHAR(64) NOT NULL,
    attempts INT NOT NULL,
    last_error VARCHAR(1024) NOT NULL,
    status VARCHAR(32) NOT NULL,
    retry_transaction_reference VARCHAR(64) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    resolved_at TIMESTAMP(6) NULL,
    CONSTRAINT fk_dlq_transaction FOREIGN KEY (transaction_id) REFERENCES transactions(id),
    INDEX idx_dlq_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE provider_transactions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    provider_reference VARCHAR(128) NOT NULL,
    transaction_reference VARCHAR(64) NOT NULL,
    amount DECIMAL(19, 4) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    provider_status VARCHAR(32) NOT NULL,
    recorded_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uk_provider_ref UNIQUE (provider_reference),
    CONSTRAINT uk_provider_tx_ref UNIQUE (transaction_reference)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE reconciliation_reports (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    run_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    total_internal INT NOT NULL,
    total_provider INT NOT NULL,
    matched_count INT NOT NULL,
    mismatch_count INT NOT NULL,
    status VARCHAR(32) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE reconciliation_mismatches (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    report_id BIGINT NOT NULL,
    transaction_reference VARCHAR(64) NOT NULL,
    mismatch_type VARCHAR(64) NOT NULL,
    internal_status VARCHAR(32) NULL,
    provider_status VARCHAR(32) NULL,
    internal_amount DECIMAL(19, 4) NULL,
    provider_amount DECIMAL(19, 4) NULL,
    details VARCHAR(512) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_recon_report FOREIGN KEY (report_id) REFERENCES reconciliation_reports(id),
    INDEX idx_recon_report_id (report_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
