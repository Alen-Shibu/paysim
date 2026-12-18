# Payment Processing Simulator

A Spring Boot + MySQL (InnoDB) payment processing simulator built to model real-world fintech backend reliability patterns: explicit state transitions, database-enforced idempotency, HMAC-verified and deduplicated webhooks, exponential-backoff retries with a dead-letter queue, scheduled ledger reconciliation, and a plain Thymeleaf admin dashboard.

---

## Architecture Overview

```text
Client / Admin UI
   │
   ├── POST /api/payments (Idempotency-Key header)
   │      │
   │      ▼
   │   IdempotencyService ──(REQUIRES_NEW INSERT)──▶ MySQL [idempotency_keys (UNIQUE key)]
   │      │ (new key)
   │      ▼
   │   PaymentService ──▶ Transaction (INITIATED)
   │      │
   │      ▼
   │   RetryExecutor (exponential backoff)
   │      │
   │      ├── success ──▶ SimulatedPaymentProvider ──▶ MySQL [provider_transactions]
   │      │               └──▶ Transaction -> AUTHORIZED (HTTP 201)
   │      │
   │      └── retries exhausted ──▶ Transaction -> FAILED + DeadLetterEntry (PENDING) (HTTP 502)
   │
   ├── POST /api/webhooks/provider (X-Provider-Signature header)
   │      │
   │      ▼
   │   WebhookService
   │      ├── 1. Verify HMAC-SHA256 signature (constant-time)
   │      ├── 2. INSERT into webhook_events (UNIQUE event_id) -> deduplicate retries
   │      └── 3. Apply state transition if valid / ignore out-of-order events
   │
   └── Scheduled Job (@Scheduled) / POST /api/reconciliation/run
          │
          ▼
       ReconciliationService
          └── Compares [transactions] vs [provider_transactions]
              and stores ReconciliationReport + ReconciliationMismatch rows
```

### Tech Stack
- **Java 21** & **Spring Boot 3.4.3** (Web, Data JPA, Validation, Thymeleaf)
- **MySQL 8.0 (InnoDB)** with **Flyway** SQL migrations (`src/main/resources/db/migration/V1__init_schema.sql`)
- **JUnit 5 + Testcontainers (`mysql:8.0`)** for concurrency, DB constraint, webhook, DLQ, reconciliation, and UI integration tests

---

## Key Design Decisions

### 1. Explicit Payment State Machine (`PaymentStateMachine`, `PaymentStatus`)
Transactions follow a strict lifecycle:
- `INITIATED` → `AUTHORIZED` → `CAPTURED` → `SETTLED` → `COMPLETED`
- Terminal/alternate states: `FAILED` (reachable from `INITIATED`, `AUTHORIZED`, `CAPTURED`) and `REFUNDED` (reachable from `CAPTURED`, `SETTLED`, `COMPLETED`).

All transitions are validated through `PaymentStateMachine.validateTransition(from, to)` inside `Transaction.transitionTo(...)`. Any invalid transition (for example, `FAILED` → `COMPLETED` or `REFUNDED` → `COMPLETED`) throws `InvalidStateTransitionException` (mapped to HTTP `409 Conflict`).

### 2. Concurrency-Safe Idempotency (`IdempotencyService`, `IdempotencyStore`)
- **Why DB unique constraint instead of `SELECT`-then-`INSERT`?**
  If two concurrent requests arrive with the same `Idempotency-Key`, a `SELECT` check in both threads would see "no row yet" and both would proceed to charge the provider. Instead, `IdempotencyStore.insertInProgress(...)` immediately executes an `INSERT` in a `REQUIRES_NEW` transaction against `idempotency_keys.uk_idempotency_key`.
- InnoDB serializes the concurrent inserts: one request wins and proceeds to process the payment, while duplicates catch `DataIntegrityViolationException`, wait briefly if the winner is still `IN_PROGRESS`, verify that the SHA-256 `request_hash` matches, and return the cached HTTP status and JSON response body (with header `X-Idempotent-Replay: true`).
- Reusing the same `Idempotency-Key` with a different payload returns `409 Conflict`.

### 3. Simulated Provider & Asynchronous Webhooks (`SimulatedPaymentProvider`, `WebhookService`)
- **Simulated provider**: Injects configurable network latency (`40–200 ms`) and random failures (`10%` by default), plus deterministic failures when `"simulateFailure": true` is sent in `PaymentRequest` or when a reference contains `FORCE_FAIL`. Successful authorizations write a provider-side record into `provider_transactions`.
- **HMAC signature verification**: Incoming webhooks at `POST /api/webhooks/provider` must provide `X-Provider-Signature` matching `HMAC-SHA256(rawPayload, webhookSecret)` verified with `MessageDigest.isEqual` (constant-time comparison). Invalid signatures return `401 Unauthorized`.
- **Event deduplication**: `WebhookService` inserts into `webhook_events` (`UNIQUE (event_id)`) before mutating the transaction. Duplicate deliveries hit `DataIntegrityViolationException` and return `DUPLICATE_IGNORED` (`200 OK`) without re-applying state changes.
- **Out-of-order protection**: A late `payment.failed` webhook arriving after `SETTLED`, `COMPLETED`, `FAILED`, or `REFUNDED` (or a `payment.succeeded` arriving after `FAILED` or `REFUNDED`) is recorded as `IGNORED_OUT_OF_ORDER` without corrupting the transaction's state.

### 4. Exponential Backoff Retry & Dead-Letter Queue (`RetryExecutor`, `DeadLetterService`)
- Transient `ProviderCallException` failures are retried by `RetryExecutor` with exponential backoff (`maxAttempts=3`, `initialBackoffMs=150`, `multiplier=2.0` by default).
- Retry loops run **outside** open database transactions so MySQL connections are not held idle during backoff sleeps.
- When retries are exhausted, the transaction transitions to `FAILED`, a `DeadLetterEntry` (`PENDING`) is saved in `dead_letter_queue`, and the API returns `502 Bad Gateway` (and caches that response for idempotent retries).
- Operators can inspect DLQ entries in `/dlq` and either **Retry Payment** (submitting a new payment attempt while keeping the original `FAILED` record intact) or **Mark Resolved**.

### 5. Scheduled Reconciliation Job (`ReconciliationService`)
- Runs periodically via `@Scheduled` (and on demand via `POST /api/reconciliation/run` or the dashboard button).
- Compares `transactions` against `provider_transactions` and flags four mismatch categories in `reconciliation_reports` and `reconciliation_mismatches`:
  - `MISSING_IN_PROVIDER`
  - `MISSING_IN_INTERNAL`
  - `STATUS_MISMATCH`
  - `AMOUNT_MISMATCH`
- Internal `FAILED` or `INITIATED` transactions that never reached the provider are treated as expected and not flagged as missing-in-provider mismatches.

### 6. Plain Server-Rendered Admin Dashboard (Thymeleaf)
Available at `http://localhost:8080/dashboard`:
- **Transactions (`/dashboard`)**: Summary counts, submit-payment form (with optional idempotency key and force-failure toggle), transaction ledger table, and quick buttons to send signed `payment.succeeded` / `payment.failed` webhooks or refund completed transactions.
- **Dead-Letter Queue (`/dlq`)**: Failed provider operations with attempt count, error message, status, and **Retry Payment** / **Mark Resolved** actions.
- **Reconciliation (`/reconciliation`)**: Latest reconciliation report summary, detected mismatches table, run history, and a **Run Reconciliation Now** trigger.

---

## Running Locally

### Prerequisites
- **Java 21**
- **Maven 3.9+**
- **MySQL 8.0** (local instance or `docker compose up -d` using `docker-compose.yml`)
- **Docker** (required for Testcontainers integration tests)

### 1. Start MySQL
Using Docker Compose:
```bash
docker compose up -d
```
Or point to an existing local MySQL 8.0 instance using environment variables (defaults in `src/main/resources/application.yml`):
- `DB_URL` (default: `jdbc:mysql://localhost:3306/payment_simulator?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC`)
- `DB_USER` (default: `root`)
- `DB_PASS` (default: `root`)
- `WEBHOOK_SECRET` (default: `local-dev-webhook-secret-change-in-prod`)

### 2. Run the Application
```bash
mvn spring-boot:run
```
Flyway automatically applies `V1__init_schema.sql` on startup. Open `http://localhost:8080/dashboard` in your browser.

### 3. Example API Calls
Create an idempotent payment:
```bash
curl -i -X POST http://localhost:8080/api/payments \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: order-1001" \
  -d '{"merchantId":"MERCH-1","customerId":"CUST-1","amount":99.50,"currency":"USD"}'
```

List DLQ entries and trigger reconciliation:
```bash
curl http://localhost:8080/api/dlq
curl -X POST http://localhost:8080/api/reconciliation/run
```

---

## Running Tests

All unit and Testcontainers MySQL 8.0 integration tests run with:
```bash
mvn test
```

Test coverage includes:
- `PaymentStateMachineTest`: Valid lifecycle transitions and rejection of invalid/terminal transitions.
- `HmacSignatureUtilTest`: HMAC-SHA256 signing and constant-time verification.
- `SchemaAndContextTest`: Flyway migration verification and InnoDB engine check in MySQL 8.0.
- `IdempotencyAndPaymentApiTest`: Concurrent duplicate `Idempotency-Key` race condition test (8 concurrent threads producing 1 transaction), payload mismatch rejection (`409`), and invalid state transition rejection (`409`).
- `WebhookIntegrationTest`: HMAC signature rejection (`401`), sequential and concurrent duplicate `eventId` deduplication, and out-of-order `payment.failed` / `payment.succeeded` protection.
- `RetryAndDlqTest`: Exponential backoff retry recovery, retry exhaustion enqueueing to `dead_letter_queue`, idempotent replay of failed payments, and DLQ replay.
- `ReconciliationIntegrationTest`: Detection of `STATUS_MISMATCH`, `AMOUNT_MISMATCH`, `MISSING_IN_PROVIDER`, and `MISSING_IN_INTERNAL`.
- `DashboardIntegrationTest`: Thymeleaf dashboard rendering and form submission smoke test.
- `PaymentLifecycleIntegrationTest`: Missing key / validation errors, full `AUTHORIZED -> COMPLETED -> REFUNDED` lifecycle, and DLQ resolve guards.
