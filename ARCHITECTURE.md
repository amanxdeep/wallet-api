# 🏗️ Wallet API - System Architecture

This document describes the current implementation of the Wallet API. It focuses on the HTTP boundary, service and repository responsibilities, SQLite persistence, and the transactional transfer flow.

## Table of Contents

1. [High-Level Architecture](#1-high-level-architecture)
2. [Project Structure](#2-project-structure)
3. [Request Processing](#3-request-processing)
4. [Transfer Transaction](#4-transfer-transaction)
5. [Database Schema](#5-database-schema)
6. [API and Error Contracts](#6-api-and-error-contracts)
7. [Concurrency and Runtime Boundaries](#7-concurrency-and-runtime-boundaries)
8. [Current Limitations](#8-current-limitations)

## 1. High-Level Architecture

The application is a local, single-process Spring Boot service. It exposes a small REST API and persists account balances to a SQLite file.

```mermaid
graph LR
    Client["HTTP Client"] -->|JSON over loopback| Controller["WalletController"]
    Controller -->|use case calls| Service["WalletService"]
    Service --> Impl["JpaWalletService"]
    Impl -->|persistence operations| Repository["AccountRepository"]
    Repository --> Hibernate["Spring Data JPA / Hibernate"]
    Hibernate --> Pool["HikariCP<br/>max pool size 1"]
    Pool --> DB[("SQLite<br/>wallet.db")]

    Config["WalletWebConfiguration<br/>strict JSON, UUID, request ID"] --> Controller
    Controller --> Advice["WalletExceptionHandler"]
    Service -->|domain exceptions| Advice
    Advice -->|consistent error envelope| Client
```

### Responsibilities

- **`WalletController`** maps HTTP routes to service calls and returns API DTOs.
- **`WalletService`** defines wallet use cases.
- **`JpaWalletService`** validates domain conditions and controls transaction boundaries.
- **`AccountRepository`** extends `JpaRepository<Account, UUID>`, inheriting operations such as `save` for account creation, and adds custom JPQL for balance lookups and guarded updates.
- **`WalletWebConfiguration`** enforces strict JSON parsing, UUID parsing, paise amount parsing, and per-request correlation IDs.
- **`WalletExceptionHandler`** maps domain and framework errors to a stable response envelope.
- **SQLite** persists account identifiers and current balances in `wallet.db`.

## 2. Project Structure

```text
src/
├── main/
│   ├── java/com/wallet/wallet_api/
│   │   ├── WalletApiApplication.java
│   │   ├── controller/
│   │   │   ├── WalletController.java
│   │   │   ├── WalletExceptionHandler.java
│   │   │   └── WalletWebConfiguration.java
│   │   ├── dto/
│   │   │   ├── AccountResponse.java
│   │   │   ├── ApiResponse.java
│   │   │   ├── DepositRequest.java
│   │   │   ├── ErrorResponse.java
│   │   │   └── TransferRequest.java
│   │   ├── entity/
│   │   │   └── Account.java
│   │   ├── exception/
│   │   │   ├── AccountNotFoundException.java
│   │   │   ├── BalanceOverflowException.java
│   │   │   ├── InsufficientFundsException.java
│   │   │   └── SameAccountTransferException.java
│   │   ├── repository/
│   │   │   └── AccountRepository.java
│   │   └── service/
│   │       ├── JpaWalletService.java
│   │       └── WalletService.java
│   └── resources/
│       ├── application.yaml
│       └── schema.sql
└── test/
    └── java/com/wallet/wallet_api/
        ├── ExistingSqliteAccountIntegrationTests.java
        └── TransferHttpIntegrationTests.java
```

The current code is organized primarily by technical layer because the application has only a few use cases. If it grows, the project can move toward feature-oriented packages such as `account`, `transfer`, and `ledger`.

## 3. Request Processing

```mermaid
flowchart TD
    A["HTTP request"] --> B["Request ID filter<br/>generate X-Request-Id"]
    B --> C["Strict parse<br/>JSON fields, UUIDs, integer paise"]
    C -->|Malformed input| E["400 INVALID_REQUEST"]
    C -->|Parsed request| F["Spring MVC Bean Validation<br/>required fields and positive amount"]
    F -->|Invalid| E
    F -->|Valid| D["WalletController"]
    D --> G["WalletService"]
    G --> H["JpaWalletService"]
    H --> I["AccountRepository / Spring Data JPA"]
    I --> J[("SQLite")]
    J --> K["Response DTO"]
    K --> L["HTTP success"]
    H -->|Domain exception| M["WalletExceptionHandler"]
    M --> N["JSON error envelope"]
```

Spring MVC deserializes and validates `@Valid` request bodies before invoking the controller method. The amount parser requires a JSON integer token and checks the value against the positive signed 64-bit range before converting it to `long`. UUIDs must use the canonical hyphenated representation. Unknown properties and trailing JSON tokens are rejected. Account creation and balance lookup require an empty body; the controller explicitly rejects a body on those routes.

## 4. Transfer Transaction

The transfer use case is implemented in `JpaWalletService.transfer`. It validates the amount and rejects identical account IDs before touching the database. It then performs a guarded debit followed by a guarded credit. Both statements run inside the same Spring-managed transaction.

```mermaid
sequenceDiagram
    participant C as WalletController
    participant S as JpaWalletService
    participant R as AccountRepository
    participant DB as SQLite

    C->>S: transfer(fromId, toId, amountPaise)
    S->>S: Validate positive amount and distinct IDs
    S->>R: debitIfFunded(fromId, amount)
    R->>DB: UPDATE balance -= amount<br/>WHERE balance >= amount
    DB-->>R: 1 row or 0 rows
    alt Source missing
        S->>R: findBalance(fromId)
        R->>DB: SELECT balance
        DB-->>S: no row
        S-->>C: AccountNotFoundException
    else Source exists but insufficient funds
        S->>R: findBalance(fromId)
        R->>DB: SELECT balance
        DB-->>S: current balance
        S-->>C: InsufficientFundsException
    else Debit succeeded
        S->>R: creditIfWithinRange(toId, amount)
        R->>DB: UPDATE balance += amount<br/>WHERE balance <= MAX - amount
        DB-->>R: 1 row or 0 rows
        alt Destination missing
            S->>R: findBalance(toId)
            R->>DB: SELECT balance
            DB-->>S: no row
            S-->>C: AccountNotFoundException
        else Destination would overflow
            S->>R: findBalance(toId)
            R->>DB: SELECT balance
            DB-->>S: current balance
            S-->>C: BalanceOverflowException
        else Credit succeeded
            S-->>C: success
        end
    end
    Note over S,DB: Any unchecked domain exception rolls back the transaction
```

### Guarded SQL

Hibernate translates the guarded JPQL queries into SQL. Debit succeeds only when the account exists and has enough funds.

```sql
UPDATE accounts
SET balance_paise = balance_paise - ?
WHERE id = ? AND balance_paise >= ?
```

Credit succeeds only when the account exists and the resulting value remains within the supported range:

```sql
UPDATE accounts
SET balance_paise = balance_paise + ?
WHERE id = ? AND balance_paise <= ?
```

The final credit parameter is `Long.MAX_VALUE - amountPaise`. Zero changed rows are disambiguated by checking whether the account exists. The primary key limits each update to one row.

Deposits use the same guarded credit and read the resulting balance before returning. Account creation is also transactional.

## 5. Database Schema

`schema.sql` creates the account table if it does not already exist. Existing rows are preserved on application restart.

```mermaid
erDiagram
    ACCOUNT {
        TEXT id PK "Canonical UUID"
        INTEGER balance_paise "Non-null, default 0, nonnegative"
    }
```

```sql
CREATE TABLE IF NOT EXISTS accounts (
    id TEXT PRIMARY KEY NOT NULL,
    balance_paise INTEGER NOT NULL DEFAULT 0 CHECK (balance_paise >= 0)
) STRICT;
```

- One INR rupee equals 100 paise.
- Values are stored as SQLite integers and mapped to Java `long`.
- There are no foreign keys because the current schema has only one table.
- Spring SQL initialization creates the local schema and Hibernate validates it at startup. Flyway is deferred for this demo.

## 6. API and Error Contracts

All routes use `/api/v1`:

| Method | Route | Success |
|---|---|---|
| `POST` | `/accounts` | `201 Created` with generated ID and zero balance |
| `POST` | `/accounts/{accountId}/deposits` | `200 OK` with resulting balance |
| `POST` | `/transfers` | `204 No Content` |
| `GET` | `/accounts/{accountId}/balance` | `200 OK` with current balance |

The controller wraps each account response in `ApiResponse<AccountResponse>`. The JSON body contains `data.accountId` and `data.balancePaise`.

Errors use the same shape:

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

Supported documented outcomes are:

- `400 INVALID_REQUEST`: invalid JSON, malformed UUID, unknown property, or invalid amount.
- `404 ACCOUNT_NOT_FOUND`: account lookup or account mutation targets a missing account.
- `422 INSUFFICIENT_FUNDS`: source does not have enough paise.
- `422 SAME_ACCOUNT_TRANSFER`: source and destination are the same.
- `422 BALANCE_OVERFLOW`: a credit would exceed `Long.MAX_VALUE`.
- `500 INTERNAL_ERROR`: unexpected application failure.

The detailed examples and run instructions are in [README.md](README.md).

## 7. Concurrency and Runtime Boundaries

- Conditional updates prevent a stale application-side balance read from authorizing an invalid debit or overflow.
- The configured Hikari pool has a maximum size of one, so this local process uses a single JDBC connection and serializes database work through it.
- The transaction guarantees atomicity for debit-plus-credit failures within the same process/database transaction.
- This configuration does not provide idempotency, multi-instance coordination, request replay protection, or an append-only transaction history.
- SQLite's behavior with independent connections or multiple application processes is not established by the current integration tests.

## 8. Current Limitations

- No authentication, authorization, or account ownership model.
- No ledger, audit trail, or balance reconciliation.
- No idempotency key; clients must not blindly retry money-moving requests after an uncertain response.
- Deposits are simulated, not backed by a payment provider.
- Single-process, loopback-only demo configuration.
