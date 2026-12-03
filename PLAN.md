# Wallet API take-home implementation plan

Build four endpoints in the existing Java 21 and Spring Boot 4.2.0 scaffold. The demo runs locally with simulated deposits. Anyone with access to the app can create an account, read a balance, deposit funds, or transfer funds using account IDs. Bind the demo to loopback.

## Scope and storage

- Use Spring MVC and Spring Data JPA with Hibernate’s SQLite dialect. Configure `jdbc:sqlite:wallet.db` for local runs. Run `schema.sql` on startup and configure Hibernate to validate the schema. Use temporary SQLite files for integration tests.
- Map `Account` to one `STRICT` SQLite `accounts` table. Store a server-generated UUID as a canonical string in the `TEXT` primary key and `balance_paise` as a non-null signed 64-bit `INTEGER` with default zero and a nonnegative check. Use `CREATE TABLE IF NOT EXISTS` to preserve existing rows on restart.
- All money is INR in whole paise. Accept amounts from 1 through `Long.MAX_VALUE`. Keep arithmetic integral from JSON parsing through SQL binding and response serialization.
- Authentication, a ledger, idempotency, Flyway, and OpenAPI are deferred for this take-home. Document that repeating a deposit or transfer after a lost response can apply it twice.

## HTTP contract

All routes use the `/api/v1` prefix. Account IDs in paths and bodies identify existing accounts. The server assigns the ID and opening balance on creation.

| Method and route | Request | Success |
|---|---|---|
| `POST /accounts` | Empty body | `201` with `accountId` and `balancePaise: 0` |
| `POST /accounts/{accountId}/deposits` | JSON object with `amountPaise` | `200` with `accountId` and the resulting `balancePaise` |
| `POST /transfers` | JSON object with `fromAccountId`, `toAccountId`, and `amountPaise` | `204` with an empty body |
| `GET /accounts/{accountId}/balance` | Empty body | `200` with `accountId` and `balancePaise` |

Successful account responses put `accountId` and `balancePaise` inside `data`.

Reject malformed UUIDs, malformed JSON, unknown fields, and missing or invalid required fields with `400`. Require an integer JSON token for the amount and check its range before converting to `long`. Use a consistent JSON error envelope with a stable code and a safe message.

For transfers, validate request shape first. Compare parsed UUIDs and return `422 SAME_ACCOUNT_TRANSFER` for identical IDs, even when the ID is unknown. For distinct IDs evaluate the source first. Return `404 ACCOUNT_NOT_FOUND` for a missing source or `422 INSUFFICIENT_FUNDS` for inadequate funds. After a successful debit, a missing destination takes `404 ACCOUNT_NOT_FOUND` and an overflowing destination takes `422 BALANCE_OVERFLOW`. Deposits use the same missing-account and overflow errors.

## Transaction implementation

1. Use one Spring-managed JPA transaction per transfer at the service boundary. Start database work with the `AccountRepository` modifying JPQL query `debitIfFunded`, which subtracts the amount only when the source balance covers it. If zero rows change, query the source balance inside the transaction to select the error.
2. Use `creditIfWithinRange`, a modifying JPQL query, to add the amount only when the existing balance is at most `Long.MAX_VALUE - amountPaise`. Use the same guarded credit for deposits and read the resulting deposit balance with the repository’s scalar query inside its write transaction.
3. Each update targets a single primary key. If a credit changes zero rows, check destination existence and throw the appropriate unchecked domain exception. Let domain and database exceptions leave the service so Spring rolls back before the HTTP layer maps the error. Return success after commit.
4. For this single-process SQLite demo, use a one-connection pool. Concurrent HTTP calls queue for that connection. A test through this pool exercises request serialization. A claim about SQLite lock contention would require independent connections.

## 60-minute build order

Use the existing Git repository and commit each working milestone after its checks pass.

| Time | Deliverable and acceptance check |
|---|---|
| 0–10 min | Configure Spring Data JPA, the Hibernate SQLite dialect, and schema startup. Compile and run the first Spring Boot 4 MockMvc test. Start the app against a fresh SQLite file and confirm schema initialization and validation. |
| 10–25 min | Implement account creation, deposits, and balance reads. Check a fresh account starts at zero, a deposit of 1,000 paise returns 1,000, and a subsequent read agrees. |
| 25–40 min | Implement the transactional transfer. Run the successful-transfer, insufficient-funds, and post-debit rollback tests below. |
| 40–50 min | Exercise invalid JSON fields and amounts through MockMvc, including error precedence for identical IDs. Verify denied requests preserve balances. |
| 50–60 min | Write the README with run commands, examples, storage behavior, and the retry limitation. Verify the instructions from a clean checkout, run Maven verification, and check that local database files, SQLite sidecars, credentials, and build output are excluded from the submission. |

## Transaction acceptance tests

Exercise the HTTP endpoints against a temporary SQLite database. Set up accounts through the API. Keep the test methods outside a wrapping test transaction so each follow-up balance read observes committed state. Verify separately that an account already present in a SQLite file remains readable and writable after application startup.

| Case | Action | Expected result |
|---|---|---|
| Successful transfer | Start at 1,000 and 0. Transfer 300. | `204`. Fresh reads return 700 and 300. |
| Insufficient funds | Start at 1,000 and 0. Attempt 1,001. | `422 INSUFFICIENT_FUNDS`. Fresh reads return 1,000 and 0. |
| Failure after debit | Start at 1 and `Long.MAX_VALUE`. Transfer 1 to the full destination. | `422 BALANCE_OVERFLOW`. Fresh reads return 1 and `Long.MAX_VALUE`. This catches a committed debit after a refused credit. |
| Missing destination | Transfer 1 from a funded account to an unused UUID. | `404 ACCOUNT_NOT_FOUND`. The source keeps its original balance. |
| Identical IDs | Send the same well-formed, unused UUID as source and destination. | `422 SAME_ACCOUNT_TRANSFER`. |
| Strict input | Submit raw JSON with `10.5`, `"100"`, `1e0`, zero, a negative amount, an integer above `Long.MAX_VALUE`, a null or missing amount, or an extra field. | Each request returns `400`. Fresh reads show the original balances. |

## README commands

Run from the repository root with JDK 21. Stop the local server before running the remaining checks.

| Action | Windows PowerShell | macOS / Linux |
|---|---|---|
| Start the API | `.\mvnw.cmd spring-boot:run` | `./mvnw spring-boot:run` |
| Run tests | `.\mvnw.cmd test` | `./mvnw test` |
| Full verification | `.\mvnw.cmd verify` | `./mvnw verify` |
