# AGENTS.md: Wallet API

Instructions for AI coding agents and contributors working in this repository.

## 1. Project Overview

Local wallet demo for account creation, simulated deposits, balance lookups, and transfers.

- **Stack:** Java 21, Spring Boot 4.2, Maven (wrapper), Spring Web MVC, Spring Data JPA, Hibernate, Bean Validation, SQLite, Lombok.
- **Priorities, in order:** correctness → auditability → concurrency safety → explicit domain behavior → speed of delivery.
- **Core rule:** Never guess product rules. If a money, account, authorization, or transaction behavior is ambiguous and could change correctness, **stop and ask**. State the question and the options you see.

The current demo binds to `127.0.0.1` and uses a single connection to the local `wallet.db` SQLite file. Its documented money contract is INR in whole paise, represented by Java `long` and SQLite `INTEGER`. Keep this representation unless the product contract changes. Spring initializes the schema with `schema.sql` and Hibernate validates the mapping. The API contract is in [README.md](README.md).

The take-home scope defers Flyway, OpenAPI, authentication and ownership, a ledger, and idempotency. Apply the rules for each deferred capability when adding it. The remaining rules apply to changes within the current demo scope.

### Ask before deciding (open product rules)

Do not assume answers to any of these. If the task depends on one and it is not documented in the repo, ask.

- Supported currencies and the scale (decimal places) per currency
- Whether overdrafts or credit are allowed (default: **not allowed**)
- Rounding mode and where rounding occurs
- Authentication mechanism and how wallet ownership maps to a principal
- Idempotency key format, scope (per user / per wallet), and retention period
- Fees, limits, holds/reservations, reversals, and refunds
- Multi-currency transfers and FX behavior

## 2. Commands

| Purpose | Unix/macOS | Windows |
|---|---|---|
| Run tests during development | `./mvnw test` | `.\mvnw.cmd test` |
| Full verification before completion | `./mvnw verify` | `.\mvnw.cmd verify` |
| Run the app locally | `./mvnw spring-boot:run` | `.\mvnw.cmd spring-boot:run` |

Do not mark work complete until `verify` passes.

## 3. Architecture

Layered Spring Boot structure. Move to **package-by-feature** (`account`, `transaction`, `ledger`) as the project grows; keep `common/` for genuinely shared code only.

| Layer | Package | Responsibility | Must not |
|---|---|---|---|
| Controller | `controller/` | HTTP transport: bind, validate, delegate, map status | Access repositories or hold domain rules |
| DTOs | `dto/request/`, `dto/response/` | API contracts | Expose entities |
| Service | `service/` | Use cases, domain rules, transactions | Depend on HTTP types |
| Repository | `repository/` | Persistence only | Contain business logic |
| Entity | `entity/` | JPA mappings | Use Lombok `@Data`; leak into API responses |
| Mapper | `mapper/` | Entity ↔ DTO conversion | Contain business logic |
| Exception | `exception/` | Domain exceptions + global handler | Leak internals |

Call direction: **controller → service → repository / other services.**

Conventions:

- Constructor injection via Lombok `@RequiredArgsConstructor`.
- Use MapStruct only when mapping becomes repetitive; hand-write mappers for small DTOs.
- Put clock, ID generation, messaging, and external providers behind interfaces **when a test seam or replacement is needed**. Do not add abstractions without one.

## 4. API Contract

- Base path `/api/v1` (unless a written contract says otherwise). Plural lowercase nouns, camelCase JSON.
- Prefer resource CRUD. Use named operations (for example `POST /transfers`) only when CRUD cannot express the action.
- DTOs are Java **records** (immutable).
- Add `@Valid` on every request body and on parameters that need validation.
- **Reject unknown JSON fields** (`spring.jackson.deserialization.fail-on-unknown-properties=true`).
- Validate **shape** in DTOs; validate **business rules** in services.
- **Never trust client-supplied:** IDs, balances, computed amounts, statuses, timestamps, or account ownership.
- Document every endpoint, request, and response in SpringDoc/OpenAPI, including error responses.

### Error envelope

One envelope for every endpoint. Suggested fields: `timestamp` (UTC), `status`, `code` (stable machine-readable), `message` (safe, actionable), `path`, `requestId`, and optional `fieldErrors[]` (`field`, `message`), included only when the exact field is identifiable.

| Status | Use |
|---|---|
| 400 | Malformed or invalid input |
| 401 | Unauthenticated |
| 403 | Authenticated but not permitted |
| 404 | Resource unknown **or inaccessible to the caller** (do not reveal existence) |
| 409 | Duplicate, stale version, or conflicting state |
| 422 | Well-formed input that violates a domain rule (for example insufficient funds) |
| 500 | Unexpected server failure |

Never expose stack traces, SQL, credentials, or provider internals in responses.

## 5. Money and Domain Integrity

**Representation**

- Java `BigDecimal`; SQL `NUMERIC`/`DECIMAL` with an explicit, documented scale per currency.
- Never use `float`/`double`, and never derive cents through floating-point conversion.
- Integer minor units are allowed only if the currency/precision contract explicitly defines them.
- Construct `BigDecimal` from strings or integers, never from `double`.
- Rounding (`HALF_UP` or other documented mode) happens only at explicit, documented boundaries. Never round intermediate results silently.
- Introduce a `Money` value object (amount + currency) when more than one currency or non-trivial arithmetic appears.

**Invariants**

- Balance is **never** a request field.
- Derive and persist transaction facts from validated domain inputs.
- Negative balances are rejected unless the product contract explicitly permits them.
- Enforce invariants in **both** code and the database (CHECK, FK, NOT NULL, unique).

**Transfers are all-or-nothing, in one transaction:**

1. Lock/validate source and destination
2. Debit source
3. Credit destination
4. Append ledger entries (append-only; never update or delete)
5. Commit, or roll back everything

**Design approach**

- Ledger-first or state-machine-first. The ledger is the source of truth; stored balances must be reconcilable against it.
- No read-modify-write races. Use pessimistic row locks or atomic conditional updates (for example `UPDATE ... SET balance = balance - :amt WHERE id = :id AND balance >= :amt`).
- When locking multiple wallets, **acquire locks in a consistent order** (for example by ascending ID) to avoid deadlocks.

## 6. Persistence

- Spring Data JPA for all access.
- The demo uses file-backed SQLite locally and temporary SQLite files in integration tests. Confirm the database choice before adding a deployment configuration.
- **Flyway** migration for every schema change. Never edit an already-applied migration.
- Use `spring.jpa.hibernate.ddl-auto=validate`. Never use `update` or `create` in deployment.
- Database constraints carry the invariants: unique indexes, foreign keys, CHECK, NOT NULL, owner/tenant scoping.
- Timestamps stored in UTC and typed explicitly in the API (for example `Instant`, ISO-8601).
- `@Transactional` at service boundaries; keep transactions as short as correctness allows.
- Locking: **pessimistic** for balances and transitions needing serial execution; **optimistic** (`@Version`) for editable resources needing stale-update protection.
- Paginate and give a stable sort to every unbounded list.
- Add indexes only for a defined query. No speculative indexes.

## 7. Concurrency and Idempotency

- Any retryable endpoint needs an idempotency key or must be inherently idempotent.
- Persist the key with a **unique database constraint**, together with a request fingerprint. Same key + different payload → `409`.
- Concurrent duplicates must never create duplicate ledger entries or double-credit/double-debit.
- A replay of a completed request returns the original result.
- Provider webhooks and callbacks must be retry-safe and deduplicated by external event ID.
- Keep a defined state machine for any multi-step money movement (for example `PENDING → COMPLETED | FAILED`). Reject invalid transitions with `409` or `422` as appropriate.

## 8. Security

- No committed secrets: passwords, API keys, JWT secrets, DB credentials, tokens.
- Externalize configuration via environment variables or typed `@ConfigurationProperties`. `${ENV_VAR:default}` is for safe defaults only.
- Authenticate every protected endpoint and **authorize against the specific wallet/account/transaction** addressed.
- Derive owner/account from the authenticated principal; never accept them from the request when derivable.
- Do not log credentials, full wallet payloads, card data, banking secrets, or personal data.
- Least-privilege database user.
- CSRF: configure to match the real architecture; stateless bearer-token APIs may disable it with a documented justification.
- CORS: narrow allow-list; never wildcard origins in production.
- Every authentication or authorization change ships with tests.

## 9. Observability

- SLF4J through Lombok `@Slf4j`.
- Generate or propagate a correlation/request ID at the HTTP boundary; include it in logs and error responses.
- Add MDC fields (wallet ID, account ID, operation, transaction ID) only when safe and non-sensitive.
- Expose only required Actuator endpoints in production.
- Add metrics as needed: request latency, transaction failures, lock conflicts, idempotency hits, external dependency failures.
- Domain exceptions are specific and handled centrally. No broad `catch (Exception)` in services; catch and translate only what you can meaningfully handle.

## 10. Testing

**Tools:** JUnit 5, Mockito, and the Spring test slices already in the project. Keep tests next to the feature they protect.

| Level | Use for |
|---|---|
| Unit | Pure money math, validation, state-transition rules |
| Service (mocked deps) | Orchestration |
| `@WebMvcTest` / MockMvc | HTTP contract, status codes, error bodies, unknown-field rejection |
| `@DataJpaTest` / Testcontainers | Constraints, migrations, locking, concurrency |

**Minimum coverage for any financial feature:**

- Valid credit and debit
- Insufficient funds
- Duplicate / idempotent operations (including concurrent duplicates)
- Concurrent balance mutations (assert final balance and ledger consistency)
- Stale version and invalid state transitions
- Owner/tenant isolation
- Unauthenticated and unauthorized access
- Unknown or inaccessible resources
- Rollback leaves no partial debit, credit, or ledger entry

Happy-path-only tests are not acceptable for financial code. Do not weaken or delete a test to make a build pass; fix the cause or ask.

## 11. Configuration

- Keep `application.yaml` profiles short and environment-specific.
- Never put real secrets or production credentials in YAML.
- Pin dependency versions deliberately; verify compatibility with Spring Boot's managed versions.
- Remove unused starter boilerplate from `pom.xml` only when clearly safe.

## 12. Code Style

- Standard Java naming and package conventions; small, expressive methods.
- Named domain methods over boolean-flag parameters.
- Enums for statuses and types, never free-form strings.
- Prefer immutable DTOs; add value objects (money, identifiers, currency) when complexity warrants.
- Validate at boundaries with Bean Validation or `Objects.requireNonNull`; do not scatter null checks through domain logic.
- No Lombok `@Data` on JPA entities. Use focused annotations or explicit accessors.
- Comments only for non-obvious invariants, concurrency rules, or external protocol constraints.

## 13. Agent Working Rules

**Do**

- Read the surrounding code and existing conventions before editing.
- Make the smallest change that fully solves the task.
- State assumptions explicitly; ask when a rule in section 1 is unresolved.
- Add or update tests, migrations, and OpenAPI docs in the same change.

**Do not**

- Invent product rules, limits, fees, or currencies.
- Change unrelated files, reformat untouched code, or commit generated build output.
- Edit applied Flyway migrations or disable constraints/tests to get green.
- Add dependencies without stating why.
- Add authentication or authorization behavior without tests.

## 14. Definition of Done

A change is complete when:

- [ ] Behavior is implemented and documented (OpenAPI updated).
- [ ] Validation and error responses are explicit and use the standard envelope.
- [ ] Migrations and database constraints match domain invariants.
- [ ] Concurrency and idempotency risks are tested.
- [ ] Security and ownership boundaries are tested.
- [ ] Unit, integration, and HTTP tests pass via `./mvnw verify`.
- [ ] Logs show failures without secrets or sensitive payloads.
- [ ] No unrelated files or build output are changed.
