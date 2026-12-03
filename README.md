# 💸 Wallet API

A small, local wallet API built with Java 21 and Spring Boot. It creates accounts, simulates deposits, reads balances, and transfers funds using SQLite. Balances are represented as whole INR paise, and the server binds to loopback for local use.

> **Scope:** This is a take-home/demo service, not a production wallet. It has no authentication, account ownership, ledger, or idempotency support. See [Limitations](#-limitations).

## 🎯 Overview

**Project metadata:**

- **Group ID:** `com.wallet`
- **Artifact ID:** `wallet-api`
- **Java:** 21
- **Spring Boot:** 4.2.0
- **Database:** SQLite file (`wallet.db`)
- **API base path:** `/api/v1`

## ✨ Features

### 💳 Wallet operations

- **Account creation:** Create an account with a server-generated UUID and zero starting balance.
- **Simulated deposits:** Credit a positive amount in paise.
- **Balance lookup:** Read the current balance for an account.
- **Transfers:** Debit one account and credit another in a single database transaction.

### 🛡️ Input and data integrity

- **Integer money representation:** Use signed 64-bit integer paise; floating-point and fractional JSON amounts are rejected.
- **Strict request parsing:** Reject unknown JSON fields, trailing tokens, malformed UUIDs, non-integer amounts, and amounts outside the supported range.
- **Guarded balance updates:** Debit only when funds are sufficient and credit only when the resulting balance fits in a signed 64-bit integer.
- **Atomic transfers:** A failed credit or missing destination rolls back the debit.
- **Consistent errors:** Return a JSON error envelope with a stable code, request ID, and request path.
- **Loopback binding:** Listen on `127.0.0.1` for the local demo.

## 🏗️ Architecture & Design

- **Layered design:** `WalletController` handles HTTP; `WalletService` defines use cases; `JpaWalletService` owns wallet behavior and transaction boundaries; `AccountRepository` owns persistence through Spring Data JPA.
- **JPA persistence:** Hibernate maps accounts to the existing SQLite table. The repository uses inherited `JpaRepository.save` for account creation and conditional JPQL updates for debits and credits.
- **Transaction boundary:** `@Transactional` wraps deposits and transfers so domain failures roll back changes.
- **DTO contracts:** Java records define request and response shapes without exposing database objects.
- **Centralized exception mapping:** `WalletExceptionHandler` maps domain and framework errors to the documented response envelope.
- **Detailed architecture:** See [ARCHITECTURE.md](ARCHITECTURE.md) for diagrams and transaction flow.

## 💻 Technology Stack

- **Language:** Java 21
- **Framework:** Spring Boot 4.2.0
- **HTTP:** Spring Web MVC
- **Persistence:** Spring Data JPA / Hibernate with the community SQLite dialect
- **Database:** SQLite with the Xerial JDBC driver
- **Validation:** Jakarta Bean Validation
- **Connection pool:** HikariCP, configured with one connection for this local demo
- **Tests:** JUnit 5, Spring Boot test support, MockMvc
- **Build:** Maven Wrapper
- **Boilerplate reduction:** Lombok

## 🛠️ Prerequisites

- JDK 21
- Git (to clone the repository)

The Maven Wrapper is included, so a separate Maven installation is not required.

## 📦 Quick Start

Run commands from the repository root.

### 1. Start the API

**Windows PowerShell**

```powershell
.\mvnw.cmd spring-boot:run
```

**macOS / Linux**

```bash
./mvnw spring-boot:run
```

The service listens at `http://127.0.0.1:8080`. On startup, it initializes the schema in `wallet.db` and preserves account rows across restarts. Integration tests use separate temporary database files.

### 2. Run tests and verification

**Windows PowerShell**

```powershell
.\mvnw.cmd test
.\mvnw.cmd verify
```

**macOS / Linux**

```bash
./mvnw test
./mvnw verify
```

## 📋 REST API

All endpoints are under `/api/v1`. Account identifiers are UUIDs. Deposit and transfer amounts are JSON integers from 1 to 9,223,372,036,854,775,807 paise. Returned balances are whole paise from 0 to 9,223,372,036,854,775,807.

Account creation, deposits, and balance lookups return `accountId` and `balancePaise` inside `data`.

| Method | Endpoint | Purpose | Success |
|---|---|---|---|
| `POST` | `/accounts` | Create an empty account; request body must be empty | `201 Created` |
| `POST` | `/accounts/{accountId}/deposits` | Simulate a deposit | `200 OK` |
| `POST` | `/transfers` | Transfer between two different accounts | `204 No Content` |
| `GET` | `/accounts/{accountId}/balance` | Read an account balance; request body must be empty | `200 OK` |

### Create an account

```http
POST /api/v1/accounts
```

No request body is accepted.

```json
{
  "data": {
    "accountId": "c0a80123-4567-489a-bcde-0123456789ab",
    "balancePaise": 0
  }
}
```

### Deposit funds

```http
POST /api/v1/accounts/c0a80123-4567-489a-bcde-0123456789ab/deposits
Content-Type: application/json
```

```json
{
  "amountPaise": 1000
}
```

The response contains the resulting balance:

```json
{
  "data": {
    "accountId": "c0a80123-4567-489a-bcde-0123456789ab",
    "balancePaise": 1000
  }
}
```

### Transfer funds

```http
POST /api/v1/transfers
Content-Type: application/json
```

```json
{
  "fromAccountId": "c0a80123-4567-489a-bcde-0123456789ab",
  "toAccountId": "d0a80123-4567-489a-bcde-0123456789ab",
  "amountPaise": 300
}
```

On success the response is `204 No Content` with an empty body.

### Read a balance

```http
GET /api/v1/accounts/c0a80123-4567-489a-bcde-0123456789ab/balance
```

```json
{
  "data": {
    "accountId": "c0a80123-4567-489a-bcde-0123456789ab",
    "balancePaise": 700
  }
}
```

### Run the full flow in PowerShell

Start the server, then run these commands in a second terminal. The final balances are 700 and 300 paise.

```powershell
$api = 'http://127.0.0.1:8080/api/v1'
$source = (Invoke-RestMethod -Method Post -Uri "$api/accounts").data
$destination = (Invoke-RestMethod -Method Post -Uri "$api/accounts").data
Invoke-RestMethod -Method Post -Uri "$api/accounts/$($source.accountId)/deposits" `
    -ContentType 'application/json' -Body '{"amountPaise":1000}'
$transfer = @{
    fromAccountId = $source.accountId
    toAccountId = $destination.accountId
    amountPaise = 300
} | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri "$api/transfers" -ContentType 'application/json' -Body $transfer
(Invoke-RestMethod -Uri "$api/accounts/$($source.accountId)/balance").data
(Invoke-RestMethod -Uri "$api/accounts/$($destination.accountId)/balance").data
```

### Example with curl

Replace the example IDs with the `data.accountId` values returned by account creation.

```bash
curl -i -X POST http://127.0.0.1:8080/api/v1/accounts

curl -i -X POST http://127.0.0.1:8080/api/v1/accounts/ACCOUNT_ID/deposits \
  -H "Content-Type: application/json" \
  -d '{"amountPaise":1000}'

curl -i -X POST http://127.0.0.1:8080/api/v1/transfers \
  -H "Content-Type: application/json" \
  -d '{"fromAccountId":"SOURCE_ID","toAccountId":"DESTINATION_ID","amountPaise":300}'

curl -i http://127.0.0.1:8080/api/v1/accounts/ACCOUNT_ID/balance
```

## ⚠️ Errors

Errors use a consistent JSON envelope. `X-Request-Id` is generated for each request and is also included in the error body.

```json
{
  "timestamp": "2026-12-03T10:30:00Z",
  "status": 422,
  "code": "INSUFFICIENT_FUNDS",
  "message": "The source account has insufficient funds.",
  "path": "/api/v1/transfers",
  "requestId": "6e22f51c-7c50-46f2-a9c2-20dc2a38d93b"
}
```

| Status | Error code | Meaning |
|---|---|---|
| `400 Bad Request` | `INVALID_REQUEST` | Invalid JSON, malformed UUID, unknown field, or invalid/missing amount |
| `404 Not Found` | `ACCOUNT_NOT_FOUND` | The referenced account does not exist |
| `422 Unprocessable Content` | `INSUFFICIENT_FUNDS` | Source balance is less than the transfer amount |
| `422 Unprocessable Content` | `SAME_ACCOUNT_TRANSFER` | Source and destination IDs are identical |
| `422 Unprocessable Content` | `BALANCE_OVERFLOW` | The resulting balance would exceed the supported range |
| `500 Internal Server Error` | `INTERNAL_ERROR` | An unexpected server error occurred |

## 💾 Storage and Transaction Semantics

- The database file is `wallet.db` in the working directory.
- The `accounts` table stores a canonical UUID string and a nonnegative `INTEGER` balance in paise.
- SQLite `STRICT` mode and a database `CHECK` constraint protect the stored representation.
- Debits use a conditional SQL update that only succeeds when the source has sufficient funds.
- Credits use a conditional SQL update that prevents signed 64-bit overflow.
- A transfer debits first and credits second in one Spring-managed transaction. Any domain failure after the debit causes the transaction to roll back.
- The Hikari pool is limited to one connection; this serializes database work for the local single-process demo. It is not a multi-instance coordination mechanism.

## ✅ Tests

`TransferHttpIntegrationTests` exercises the HTTP endpoints against temporary SQLite databases. The current cases cover:

- Successful transfer and resulting balances.
- Insufficient funds leaves balances unchanged.
- Missing source leaves the destination unchanged. Missing destination or destination overflow rolls back the source debit.
- Identical account IDs return a domain error even when the account is missing.
- Invalid transfer amounts and unknown JSON fields return `400` and preserve both balances.
- Concurrent transfers through the single-connection pool cannot spend the same funds twice.

`ExistingSqliteAccountIntegrationTests` starts the app with a populated SQLite file and verifies that JPA can read and update an existing 64-bit balance.

## 🧭 Limitations

This project intentionally focuses on atomic balance updates in a small local demo:

- **No authentication or authorization:** Anyone who can reach the API can operate on account IDs.
- **No account ownership model:** Account IDs are identifiers, not access controls.
- **No idempotency keys:** If a deposit or transfer succeeds but its response is lost, retrying can apply it again. Clients must not blindly retry money-moving requests.
- **No ledger or audit history:** Only the current balance is stored; past operations cannot be independently audited or replayed.
- **No provider-backed funding:** Deposits are simulated by the API.
- **Single-process local storage:** SQLite and the one-connection pool are intended for local use, not horizontally scaled production traffic.
- **Schema and API documentation:** Spring initializes the SQLite schema at startup and Hibernate validates the entity mapping. The HTTP contract is documented above. Flyway and OpenAPI are deferred in the [take-home plan](PLAN.md).

## 🚀 Future Improvements

1. Add idempotency keys with persisted request fingerprints and stored original responses.
2. Introduce an append-only ledger and reconciliation so balances can be audited and rebuilt.
3. Add authentication, account ownership, and authorization checks.
4. Test duplicate requests after adding idempotency and test concurrent transfers across independent database connections if the app moves beyond a single connection.
5. Evaluate a production database and migration strategy if deployment or multiple application instances become requirements.
