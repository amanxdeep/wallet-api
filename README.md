# Wallet API

A local demo wallet API built with Java 21, Spring Boot, and SQLite. It stores balances in whole INR paise as signed 64-bit integers. The API binds to loopback for local use.

## Run locally

Run these commands from the repository root with JDK 21:

| Action | Windows PowerShell | macOS / Linux |
| --- | --- | --- |
| Start the API | `.\mvnw.cmd spring-boot:run` | `./mvnw spring-boot:run` |
| Run tests | `.\mvnw.cmd test` | `./mvnw test` |
| Full verification | `.\mvnw.cmd verify` | `./mvnw verify` |

The application creates `wallet.db` and its schema on startup, preserving account rows across restarts. Stop the server before running the remaining commands if it holds the local database open.

## HTTP API

All routes use `/api/v1`. Amounts are positive integer paise; no floating point or fractional JSON amounts are accepted.

| Method | Route | Request | Success |
| --- | --- | --- | --- |
| `POST` | `/accounts` | Empty body | `201` with `accountId` and `balancePaise: 0` |
| `POST` | `/accounts/{accountId}/deposits` | `{"amountPaise":1000}` | `200` with account ID and resulting balance |
| `POST` | `/transfers` | `{"fromAccountId":"…","toAccountId":"…","amountPaise":300}` | `204`, empty body |
| `GET` | `/accounts/{accountId}/balance` | — | `200` with account ID and current balance |

Example session (replace IDs with IDs returned by account creation):

```sh
curl -i -X POST http://127.0.0.1:8080/api/v1/accounts
curl -i -X POST http://127.0.0.1:8080/api/v1/accounts/ACCOUNT_ID/deposits \
  -H 'Content-Type: application/json' -d '{"amountPaise":1000}'
curl -i -X POST http://127.0.0.1:8080/api/v1/transfers \
  -H 'Content-Type: application/json' \
  -d '{"fromAccountId":"SOURCE_ID","toAccountId":"DESTINATION_ID","amountPaise":300}'
curl -i http://127.0.0.1:8080/api/v1/accounts/ACCOUNT_ID/balance
```

Errors use the same JSON envelope: `timestamp`, `status`, `code`, `message`, `path`, and `requestId`.

| Status | Code / meaning |
| --- | --- |
| `400` | `INVALID_REQUEST` — invalid JSON, malformed ID, unknown field, or invalid/missing request value |
| `404` | `ACCOUNT_NOT_FOUND` — the requested account does not exist |
| `422` | `INSUFFICIENT_FUNDS`, `SAME_ACCOUNT_TRANSFER`, or `BALANCE_OVERFLOW` — request conflicts with a domain rule |
| `500` | `INTERNAL_ERROR` — unexpected server error |

Transfers debit and credit within one database transaction. Insufficient funds, missing destination, or balance overflow leaves the source balance unchanged.

## What I'd do next

There is no authentication, ledger, or idempotency support in this take-home. Anyone who can reach the local app can operate on account IDs. If a deposit or transfer succeeds but its response is lost, repeating the request can apply it a second time. Clients should not blindly retry money-moving requests.

Next I would add an idempotency key persisted with a request fingerprint and original result, plus concurrency tests for duplicate requests; this makes retries safe. I would add an append-only ledger and reconciliation so balances can be audited and rebuilt from transaction facts. I would then add authentication and account ownership checks, ensuring account IDs alone cannot authorize access. These were left out to keep the demo scope focused on transactional balance behavior.
