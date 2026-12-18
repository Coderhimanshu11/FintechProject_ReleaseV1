# FinTech Platform — High-Level & Low-Level Design

> An event-driven digital banking platform: **7 microservices + an API gateway** (Spring Boot 3.5, Java 21),
> two **Next.js 15** web portals, a shared **double-entry ledger** as the single money authority,
> and a full deployment story (Docker Compose, Kubernetes, Helm, Prometheus/Grafana).
> ~315 tests across the reactor; every service's architecture is enforced by the build.

---

## 1. High-Level Design (HLD)

### 1.1 The one-paragraph pitch

Customers register, pass KYC, hold accounts, move money, take loans, and get notified — while
operations staff review KYC, approve lending, and watch ledger integrity. Money is never a
`double` and never updated in place: every movement is an **immutable double-entry ledger entry**,
and every other service (payments, credit) must go through the ledger to touch money. Services
communicate synchronously where a user is waiting (REST through the gateway) and asynchronously
where they aren't (Kafka events via a transactional outbox), so no service can lose an event and
no two services ever disagree about a balance.

### 1.2 System context

```mermaid
flowchart LR
    subgraph Clients
        CP["customer-portal<br/>Next.js :3001"]
        AP["admin-portal<br/>Next.js :3002"]
    end
    GW["api-gateway :8080<br/>Spring Cloud Gateway"]
    subgraph Services
        ID["identity :8083"]
        CU["customer :8084"]
        PA["payment :8082"]
        LE["ledger :8081"]
        CR["credit :8085"]
        IN["intelligence :8086"]
        NO["notification :8087"]
    end
    subgraph Infra
        PG[(Postgres 16<br/>schema per service)]
        KA[[Kafka]]
        RD[(Redis)]
        MI[(MinIO)]
    end
    CP -->|BFF proxy| GW
    AP -->|BFF proxy| GW
    GW --> ID & CU & PA & CR & IN & NO
    PA -->|REST + idempotency| LE
    CR -->|REST + idempotency| LE
    PA -->|sync risk check| IN
    Services --> PG
    Services -->|outbox relay| KA
    KA -->|consume| NO & CR & IN
    CU --> MI
    ID & PA & CR --> RD
```

### 1.3 Service catalog

| Service | Port | Owns | Key responsibility |
|---|---|---|---|
| **ledger-service** | 8081 | Accounts, entries, postings | The money authority: immutable double-entry books, balances, statements, reconciliation |
| **payment-service** | 8082 | Payments | Orchestrated saga: risk check → ledger posting → completion; limits policy |
| **identity-service** | 8083 | Users, tokens, MFA | OAuth2/JWT issuing, refresh-token rotation with family revocation, TOTP MFA |
| **customer-service** | 8084 | Profiles, KYC, documents | Registration projection, KYC state machine, document upload to MinIO |
| **credit-service** | 8085 | Applications, loans, cards | Eligibility, EMI amortisation, disbursement saga, daily interest accrual batch |
| **intelligence-service** | 8086 | Risk decisions, features | Two-speed risk: synchronous rule decision (SLO 50ms) + async feature store from events |
| **notification-service** | 8087 | Notifications, templates | Consumes every domain topic; preferences, quiet hours, dedup, multi-channel delivery |
| **api-gateway** | 8080 | Routing, edge auth | Single entry point: JWT validation, rate limiting, problem+json error contract |

Two shared library modules (not services):

- **platform-commons** — `Money` (minor units + currency), `EventEnvelope` (versioned event wrapper), UUIDv7 generation.
- **platform-outbox** — the transactional outbox: appender (same TX as the business write), polling relay to Kafka, retry counters, dead-lettering. Extracted after the third service needed it (*rule of three*).

### 1.4 Communication styles — and when each is used

| Style | Used when | Example |
|---|---|---|
| **Sync REST (via gateway)** | A user is waiting for the answer | portal → payment: "make this transfer" |
| **Sync REST (service-to-service)** | The caller cannot proceed without the answer | payment → ledger: "post this entry"; payment → intelligence: "is this risky?" |
| **Async events (outbox → Kafka)** | Others need to know, but the writer must not wait | `PaymentCompleted` → notification-service sends an email; → intelligence updates features |

**Why the outbox and not "save then publish"?** A service that writes to its DB and then publishes
to Kafka can crash between the two, silently losing the event. The outbox writes the event **in the
same database transaction** as the business change; a relay publishes it afterwards with at-least-once
delivery, and consumers deduplicate (`processed_event` table keyed by event id).

### 1.5 The money path (payment saga)

```mermaid
sequenceDiagram
    participant P as Portal (BFF)
    participant G as api-gateway
    participant PS as payment-service
    participant IS as intelligence-service
    participant LS as ledger-service
    participant K as Kafka
    participant NS as notification-service
    P->>G: POST /api/v1/payments (Idempotency-Key)
    G->>PS: route + JWT validated
    PS->>PS: limits policy, state=RECEIVED
    PS->>IS: sync risk assessment (timeout + circuit breaker)
    Note over PS,IS: below a configured amount the check fails OPEN —<br/>availability beats a risk score on small payments
    PS->>LS: post double-entry (same Idempotency-Key)
    Note over PS,LS: the ledger posting is the SAGA PIVOT —<br/>before it: abort freely; after it: only compensate
    LS-->>PS: entry id (or dedup replay of the original)
    PS->>PS: state=COMPLETED, outbox(PaymentCompleted)
    PS-->>P: 201 payment
    PS--)K: relay publishes event
    K--)NS: consume → render template → deliver
```

### 1.6 Security model (edge to core)

1. **Browser never holds a refresh token.** The portals are BFFs: the refresh token lives in an
   `httpOnly` cookie scoped to the BFF; only a ~15-minute access token exists in browser memory.
   XSS therefore steals minutes, not a session.
2. **Refresh rotation with family revocation.** Every refresh rotates the token; replaying an old
   one revokes the whole family — a stolen-token alarm, not just an error.
3. **JWT validated twice**: at the gateway (cheap rejection at the edge, internal/batch routes
   blocked from outside) and again at each service (zero-trust inside the network).
4. **Idempotency keys on every write**, generated per user intent, replayed on retry — a retried
   POST can never double-pay.

### 1.7 Observability

- **Metrics**: Prometheus scrapes all 8 services; Micrometer histograms use
  `publishPercentileHistogram()` (summable buckets) rather than client-side percentiles, because
  *per-pod p99s do not average into a fleet p99*. Alert rules cover SLOs (risk decision 50ms,
  payment saga latency, outbox backlog, reconciliation drift).
- **Dashboards**: a provisioned Grafana platform-overview dashboard.
- **Tracing**: Jaeger via OpenTelemetry; `traceparent` is forwarded through the BFF and gateway.
- **Load**: k6 profiles for the payment path.

### 1.8 Deployment topology

- **One parameterised multi-stage Dockerfile** for all services (`--build-arg SERVICE=...`) —
  eight copies of the same Dockerfile is eight chances for drift.
- **docker-compose.full.yml**: the whole platform (services + Postgres, Redis, Kafka, MinIO,
  Jaeger, Prometheus, Grafana) wired by container name. `setup.ps1` = build → start → seed → verify.
- **Kubernetes**: annotated raw manifests in `deploy/k8s/` (reference) and **one parameterised
  Helm chart** with per-service values files in `deploy/helm/` (the real deploy path). Probes hit
  Spring actuator health groups; the credit accrual batch is a CronJob.
- **CI (GitHub Actions)**: full-reactor matrix build with Testcontainers integration tests,
  JaCoCo coverage floors per service, and an image-size gate per service.

---

## 2. Low-Level Design (LLD)

### 2.1 The package layout every service shares (hexagonal / ports & adapters)

```
com.fintech.platform.<service>
├── adapter/
│   ├── in/rest          controllers + DTO records + RFC-7807 exception handler
│   ├── in/messaging     Kafka consumers (idempotent, claim-gated)
│   └── out/persistence  JPA entities + Spring Data repos + adapter implementing ports
│       out/ledger       REST client to ledger (Resilience4j)
│       out/redis        cache adapters (always fail-open)
├── application/
│   ├── port/in          use-case interfaces + read models (Views)
│   ├── port/out         outbound contracts the adapters implement
│   └── service          the use cases (orchestration, transactions)
├── domain/
│   ├── model            entities, value objects, state machines — pure Java
│   └── service          calculators & policies — pure Java, millisecond tests
└── config               Spring wiring, security, properties
```

**Enforced, not encouraged**: each service has a `HexagonalArchitectureTest` (ArchUnit) that fails
the build if the domain imports a framework, the application imports an adapter, or a controller
touches persistence. Rules are written as plain JUnit `rule.check(classes)` calls — the annotation
engine once silently ran zero rules, which a deliberately failing canary exposed.

**Entities never leave the persistence adapter.** Adapters map `XxxEntity` → `XxxView` records at
the boundary, so no controller can mutate persistent state by accident and no consumer is welded
to the storage schema.

### 2.2 ledger-service — the exemplar

- **Double-entry, immutable.** An `Entry` has ≥2 `Posting`s whose debits and credits must balance
  per currency; validation is a pure domain service. There is no UPDATE on money — corrections are
  new reversing entries.
- **Balance updates use CAS** (compare-and-swap on a version column) so two concurrent postings to
  one account cannot lose an update; the loser retries.
- **Idempotency**: `entryRef`/`Idempotency-Key` is unique — a replayed request returns the original
  entry instead of posting twice.
- **Reconciliation**: a scheduled job re-derives balances from postings and compares to the stored
  balance; drift is exposed as a Prometheus gauge (`ReconciliationMetrics`) and alerted on.
- **Statements** are paged projections over postings with the running balance stored per line.

### 2.3 payment-service — orchestrated saga

- **Orchestration over choreography**: one class (`PaymentSaga`) owns the sequence
  `RECEIVED → RISK_APPROVED → LEDGER_PENDING → POSTED → COMPLETED | FAILED`, so the failure
  handling for a money movement is readable in one place instead of scattered across consumers.
- **The ledger posting is the pivot**: before it, any failure aborts the payment cleanly; after
  it, the money has moved and the saga must roll **forward** (retry state persistence,
  recovery job re-derives state from the ledger by idempotency key).
- **Risk fail-open threshold**: below a configured amount, an unreachable intelligence-service
  approves the payment (availability wins for small amounts); above it, the payment fails closed.
  A circuit breaker + tight timeout keeps the p99 bounded either way.
- **Metrics**: `payment_saga_duration` timer (histogram buckets, SLO-ready).

### 2.4 identity-service — sessions that can detect theft

- Login issues an access JWT (short TTL) + refresh token; **every refresh rotates** the token and
  stores the new one in the same *family*.
- **Reuse of a rotated token revokes the entire family** — the legitimate user is logged out and
  the thief is locked out, which is the correct trade.
- TOTP MFA: enrolment returns secret + `otpauth://` URI; login returns `mfaRequired` + a short-lived
  `mfaToken` that the second factor exchanges for real tokens.
- Passwords: BCrypt; JWKS published at `/.well-known/jwks.json` for the gateway and services.

### 2.5 customer-service — KYC as a state machine

- `NOT_STARTED → PENDING_REVIEW → VERIFIED | REJECTED` with transitions validated in the domain.
- Document upload is a **two-step ticket**: service issues a presigned MinIO URL, the browser
  uploads directly, then calls `/complete` — the file bytes never pass through the service.
- Registration is **idempotent on the authenticated user** — the projection is created from the
  identity event or on first authenticated touch, whichever lands first.

### 2.6 credit-service — money math without floats

- **An ArchUnit rule bans `Double`/`Float` in the entire module.** All money is `long` minor units;
  all rate math is `BigDecimal` with explicit rounding modes.
- **Amortisation calculator** is a pure domain service: EMI via the standard annuity formula,
  schedule generated at disbursement and immutable after; the final installment absorbs rounding
  drift so the schedule sums exactly to principal + interest.
- **Disbursement is a saga** mirroring payment's (ledger pivot, recovery job); repayments allocate
  interest-first; **daily accrual** is an idempotent, claim-gated batch (safe to run twice, safe
  to run from a K8s CronJob and a manual trigger).
- Customer KYC state arrives as a **projection via Kafka** — credit never calls customer-service
  synchronously to decide eligibility.

### 2.7 intelligence-service — two-speed risk

- **Fast path** (synchronous, SLO 50ms): rule evaluation over an in-memory/Redis feature snapshot,
  called by payment-service while the user waits.
- **Slow path** (asynchronous): consumers fold payment/customer events into a feature store
  (velocity counters, history) — the fast path only ever reads pre-computed features.
- Latency is measured with an SLO-bucketed histogram (`risk_assessment_latency`) because the SLO
  is a *fleet* statement, not a per-pod one.

### 2.8 notification-service — deliver once, keep no PII

- Consumes every domain topic; **per-event dedup is a unique constraint**, not application logic —
  a redelivered Kafka event cannot become a second email.
- **Quiet hours are DST-safe** (tested across transitions) and category-aware: security
  notifications ignore quiet hours, marketing respects them.
- **Rendered bodies are retained only while delivery is outstanding**, then nulled; the audit trail
  keeps the body hash + pinned template version — "what did we send" is answerable without a
  permanent PII store.
- Failures split into **retry-with-backoff** (provider 5xx) vs **terminal reject** (bad address).

### 2.9 api-gateway — the edge is part of the contract

- Spring Cloud Gateway (reactive); routes to all seven services.
- JWT validated at the edge; `/internal/**` and batch endpoints are unroutable from outside.
- **Errors stay problem+json** even for gateway-generated failures (401 without a token returns
  the same RFC-7807 shape the services use) — clients never see two error dialects.
- Rate limiting per client; Prometheus metrics like every other service.

### 2.10 Web portals — the BFF pattern

- Two Next.js 15 App Router apps (TypeScript strict): **customer-portal :3001**, **admin-portal :3002**.
- Every browser call goes to the app's own `/api/*` route handlers, which proxy to the gateway —
  that keeps the refresh token `httpOnly` and first-party.
- Client API layer: access token in memory only; **single-flight refresh** (one rotation shared by
  all concurrent 401s — N parallel refreshes would trip the reuse alarm); **writes are never
  auto-retried** except the one provably-unsent retry after refresh, always with the same
  idempotency key.
- Amounts are minor-unit integers end-to-end; formatting is presentation-only (`lib/money.ts`).

### 2.11 Data design highlights

| Decision | Why |
|---|---|
| Schema-per-service on one Postgres | Service isolation without operating 7 database clusters; migrations (Flyway) are per-service |
| Outbox table shape shared exactly across services | Hibernate validates it at startup — divergence is a boot failure, not silent event loss |
| UUIDv7 identifiers | Time-ordered → index-friendly inserts, still globally unique |
| `processed_event` table per consumer | At-least-once delivery + dedup = effectively-once processing |
| Partial index on unpublished outbox rows | The relay only ever scans the backlog, so index only the backlog |

### 2.12 Testing strategy

| Layer | Tool | What it proves |
|---|---|---|
| Domain unit tests | JUnit, no Spring | Money math, state machines, policies — milliseconds |
| Architecture tests | ArchUnit | The hexagon is real; no floats in credit |
| Integration tests | Testcontainers (Postgres, Kafka, Redis) | Sagas, outbox relay, dedup, CAS under concurrency |
| Contract edges | WireMock | Ledger client behaviour on 5xx/timeouts |
| E2E smoke | `smoke-test.ps1` | The composed stack actually moves money |
| Load | k6 | Payment path under sustained load vs SLOs |

~315 tests, zero skipped. Coverage floors are enforced per service in CI.

---

## 3. Interview talking points (the "why" questions)

**Why microservices at all?**
The monolith came first (it's still in `src/`). The split follows *change and scale boundaries*:
the ledger must never lose a write, risk wants to iterate weekly, notifications are bursty.
Each service owns its data; nothing shares a table.

**Why an orchestrated saga instead of choreography?**
Money movement needs one readable owner of the failure story. Choreography scatters "what happens
when the ledger times out" across consumers; the orchestrator makes the pivot explicit.

**How do you guarantee a payment is never applied twice?**
Three layers: client generates an idempotency key per *intent* (not per attempt); the ledger
enforces it with a unique constraint and replays the original result; consumers dedup events by id.

**Why is money in minor units / BigDecimal?**
`0.1 + 0.2 != 0.3` in binary floating point. Minor-unit longs make storage exact; BigDecimal with
explicit rounding handles rate math; credit-service *bans* Double/Float via an ArchUnit rule.

**What happens when a downstream service is slow?**
Timeouts + circuit breakers (Resilience4j) everywhere; caches fail open; risk fails open below an
amount threshold and closed above it. The system degrades by feature, not by page.

**Why an outbox instead of publishing directly to Kafka?**
Dual-write problem: DB commit + Kafka publish are two systems, and a crash between them loses the
event. Outbox makes the event part of the business transaction.

**How would you scale it?**
Services are stateless → horizontal replicas behind the gateway (Helm `replicaCount`). Postgres:
read replicas for statements/insights; the ledger's CAS handles per-account contention. Kafka
partitions by aggregate id preserve per-account ordering. Metrics are already fleet-aggregatable
(histogram buckets), so SLOs survive the scale-out.

**What would you do next?**
Push CI to a real cluster; OpenTelemetry trace-based SLOs; ledger account list-by-owner endpoint
(removes the portal's link-account step); a real risk model behind the same fast-path contract.

---

*Design docs per service (23 sections each, written before the code) live in `docs/architecture/`.
The package-layout contract is in `docs/STRUCTURE.md`.*
