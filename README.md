# Mini FinTech

A full-stack digital banking demo:

- **Backend** — Spring Boot 3 (Java 21) with a classic layered architecture, JWT auth, a
  **double-entry ledger**, deposits/withdrawals/transfers with **idempotency keys**, loans with
  EMI amortization, virtual cards, beneficiaries, document storage, spending insights,
  Kafka-driven notifications, audit logging, a Redis-backed rate limiter, and a
  **Claude-powered AI assistant** (with a rule-based offline fallback).
- **Frontend** — React 18 + Vite + TypeScript + Tailwind CSS 4 + TanStack Query, with 16 pages:
  Login, Register, Dashboard, Wallet, Transactions, Transfer Money, Loan Apply, Loan EMI,
  Cards, Beneficiaries, Notifications, Profile, Security Settings, AI Spending Insights,
  AI Chat Assistant, and Documents.

## Backend architecture (layered)

```
org.example.fintech
├── config          Spring configuration (security filter chain, CORS, OpenAPI, Kafka topics)
├── controller      Thin REST layer (/api/v1/**): validate → delegate → status code. No business logic.
├── service         Use cases (auth, users, accounts, ledger, transactions, loans, cards, beneficiaries,
│                   notifications, documents, insights, audit, AI)
├── repository      Spring Data JPA interfaces (row locks live here, e.g. findByIdForUpdate)
├── model           JPA entities; AuditableEntity gives mutable aggregates created/updated timestamps
│   └── enums       Every enum in one place: AccountType, AccountStatus, AuditAction, CardStatus, CardType,
│                   DocumentCategory, KycStatus, LoanStatus, NotificationType, PostingDirection, Role,
│                   TransactionStatus, TransactionType
├── dto
│   ├── request     One record per request payload — every POST/PATCH has one (CreateAccountRequest,
│   │               PayEmiRequest, DocumentUploadRequest, …); Bean Validation lives on these
│   └── response    One record per response shape; entities never leave the service layer
├── security        JWT service + filter, UserDetailsService, Redis rate limiter
├── logging         Request correlation: X-Request-Id ↔ MDC ↔ error body ↔ audit row
├── event           Kafka event publisher/consumer (transaction events → notifications)
└── exception       ApiException, global handler, ErrorResponse contract
```

| Concern | Implementation |
|---|---|
| Authentication | JWT (jjwt) + BCrypt; roles USER/ADMIN; registering auto-creates a USD savings account |
| Ledger | Every money movement = one journal entry + balanced DEBIT/CREDIT postings, committed with the balance update in one DB transaction |
| Concurrency | `SELECT … FOR UPDATE` row locks in ascending-id order (deadlock-free); the loan row is locked before an EMI is applied |
| Idempotency | `Idempotency-Key` header; `(key, user)` unique constraint; replay returns the original transaction with 200 |
| Loans | Auto-approved demo product at 12% APR; standard amortization EMI; the final instalment clears the balance exactly; disbursement and EMI repayments post against a `SYS-LOAN-USD` suspense account |
| Cards | Virtual debit cards; Luhn-valid numbers from `SecureRandom`; full number + CVV shown once, only masked number stored |
| AI assistant | Anthropic Java SDK (`claude-opus-5`) with per-user financial context in the system prompt, refusal handling, and server-side fallback opt-in; rule-based assistant when no API key |
| Messaging | Transaction events → Kafka (`fintech.transactions`) → notification consumer; logging publisher when Kafka is disabled |
| Audit | Closed `AuditAction` enum (no free-form strings); every row stores the request id of the call that produced it; admin-only `GET /audit` |
| Logging | `RequestCorrelationFilter` assigns/propagates `X-Request-Id`, puts `requestId` + `user` into the MDC, and writes one access-log line per request (method, path, status, latency). Every log line is `[rid=…] [user=…]`; every error body carries `requestId` + `path`. 4xx → WARN, 5xx → ERROR with stack. Rolling file under `./logs` (`logback-spring.xml`) |
| Errors | One `ErrorResponse` contract; malformed JSON, missing params, type mismatches, oversized uploads and unknown routes map to 400/404/413 instead of 500 |

## Run it

Prerequisites: JDK 21, Maven, Docker, Node 18+.

```bash
# 1. Infrastructure (PostgreSQL 16, Redis 7, Kafka 3.9 KRaft)
docker compose up -d

# 2. Backend (http://localhost:8080, Swagger at /swagger-ui.html)
set ANTHROPIC_API_KEY=your-key-set-locally
mvn spring-boot:run

# 3. Frontend (http://localhost:5173, proxies /api to :8080)
cd frontend
npm install
npm run dev
```

Backend tests need **no infrastructure** (H2 in PostgreSQL mode; Kafka/Redis disabled via the
`test` profile):

```bash
mvn test
```

## API surface

All endpoints under `/api/v1`, JWT-protected except `/auth/**`:

| Area | Endpoints |
|---|---|
| Auth | `POST /auth/register`, `POST /auth/login` |
| Profile | `GET/PATCH /users/me`, `POST /users/me/password` |
| Accounts | `GET /accounts`, `POST /accounts` `{accountType: SAVINGS|CURRENT, currency?, nickname?}`, `GET /accounts/{number}` |
| Transactions | `POST /transactions/{deposit,withdraw,transfer}` (`Idempotency-Key` header), `GET /transactions?accountNumber=` |
| Loans | `POST /loans`, `GET /loans`, `GET /loans/{id}/schedule`, `POST /loans/{id}/pay-emi` `{sourceAccountNumber?}` |
| Cards | `POST /cards`, `GET /cards`, `POST /cards/{id}/{freeze,unfreeze,cancel}` |
| Beneficiaries | `GET/POST /beneficiaries`, `DELETE /beneficiaries/{id}` |
| Notifications | `GET /notifications`, `POST /notifications/{id}/read` |
| Insights | `GET /insights/spending` |
| AI | `POST /ai/chat` |
| Documents | `POST /documents` (multipart `file` + `category` ∈ DocumentCategory), `GET /documents`, `GET /documents/{id}/download`, `DELETE /documents/{id}` |
| Audit (admin) | `GET /audit` |

## Design notes

- **Money** is `NUMERIC(19,4)` / `BigDecimal` everywhere; never floats.
- **System accounts** `SYS-CASH-USD` (external deposits/withdrawals) and `SYS-LOAN-USD`
  (loan disbursements/EMIs) are the double-entry counterparties for money crossing the
  system boundary; their negative balances represent money owed to/from the outside world.
- **EMI formula**: `E = P·r·(1+r)^n / ((1+r)^n − 1)`, r = monthly rate. Verified by test
  (10,000 @ 12% APR × 12 months = 888.49/month).
- **Test coverage**: end-to-end money flow (deposit → transfer → idempotent replay →
  ledger balance invariant) and loan flow (EMI math, disbursement, repayment, schedule).

## Known simplifications (next phases)

1. **Outbox pattern** — Kafka events publish inside the DB transaction; add an outbox table + relay for exactly-once.
2. **Single currency (USD)** — schema is currency-aware; FX not implemented.
3. **MFA / device fingerprinting**, WebSocket push for notifications, report generation.
4. Service extraction (notification, auth), API gateway, Kubernetes/Helm, OpenTelemetry wiring.
