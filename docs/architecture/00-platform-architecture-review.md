# Digital Banking Platform — Staff Engineer Architecture Review

**Status:** REVIEW — no implementation until findings are resolved and scope is signed off.
**Reviewer stance:** This document treats the submitted requirements as a design proposal
and reviews it the way a production design review would: findings first, redesign second,
phased delivery third. Where the proposal itself is the weakness, it is challenged.

---

## 1. Context and constraints (engineering happens under constraints)

| Constraint | Value | Consequence |
|---|---|---|
| Team size | 1 engineer + AI pair | Operational surface must be ruthlessly bounded |
| Runtime environment | Single dev machine + (eventually) a small k8s cluster | HA is *designed for* and *demonstrated*, not permanently run |
| Goal | Flagship interview artifact | Depth per service beats service count; every pattern must be defensible under cross-examination |
| Existing assets | Working modular monolith (ledger, payments, loans, cards, JWT auth, Kafka events, React portal) | Reuse proven domain logic; the monolith stays as the Phase-0 reference implementation |

A real staff review scores a design against its constraints, not against an imaginary
infinite team. "Comparable to Stripe" means *comparable decision quality*, not comparable
headcount output.

---

## 2. Findings — weaknesses in the proposed architecture

Severity: **[BLOCKER]** must change before code · **[MAJOR]** must be designed around ·
**[MINOR]** accept with mitigation.

### F1 [BLOCKER] — 15–20 microservices is the design's biggest defect
Each service costs: a database, a schema migration pipeline, a CI pipeline, a Helm chart,
a contract surface, dashboards, alerts, and a failure mode catalog. At 18 services × 1
engineer, every service gets ~5% of your attention — the definition of a distributed
monolith with none of the benefits. Google/Stripe reviewers reject service splits that
don't map to team boundaries or independent scaling needs (Conway's law is a *tool*, not
an accident). **Redesign: 8 deployable services**, each owning a genuinely distinct
bounded context and each existing to demonstrate a *different* production pattern. In an
interview, "I chose 8 and here's why 18 was wrong" is a stronger senior signal than 18
half-finished pods.

### F2 [BLOCKER] — Noun-based decomposition creates synchronous call chains
The original list (Customer, Account, Wallet, Payment, Transaction, Beneficiary, Limit,
Interest, Settlement, Reconciliation…) splits by noun. A single transfer would touch
6+ services synchronously: latency multiplies, availability multiplies down
(0.999⁶ ≈ 0.994), and deploys couple. **Redesign: split by business capability.**
Beneficiaries, limits, and transaction history live *inside* the payment context;
interest lives inside credit; wallet is an account type, not a service.

### F3 [BLOCKER] — Balance dual-write hazard
Account Service holding balances while Ledger Service holds entries is a classic
dual-write: the two *will* diverge under partial failure. **Redesign: the ledger is the
single source of truth for money.** Balances are a ledger-owned projection (CQRS read
model, updated in the same DB transaction as the journal entry). Other services hold
*cached, eventually-consistent* balance views fed by `ledger.entries.v1` events and must
never treat them as authoritative for authorization of debits — only the ledger's
`postEntries` command (which enforces the overdraft invariant under row locks) does that.

### F4 [MAJOR] — Distributed transactions: saga must be orchestrated, with a pivot
Choreography sagas across 4+ participants become untraceable ("who compensates whom?").
**Redesign:** Payment Service runs an **orchestrated saga** with a persisted state machine
(`payment_saga` table: saga_id, step, state, attempts, last_error). The **ledger posting
is the pivot transaction** — before it, abort by doing nothing; after it, only
compensating entries (never updates — the ledger is immutable). Fraud pre-check is a
read-only step before the pivot; notification/analytics are retriable post-pivot steps.

### F5 [MAJOR] — Reliable eventing: outbox is necessary but not sufficient
Publishing to Kafka inside a DB transaction loses events (commit-then-crash) or invents
them (publish-then-rollback). **Design:** every state-changing service writes domain
events to an `outbox` table in the same transaction; a poller (Spring scheduled, `FOR
UPDATE SKIP LOCKED`) publishes with per-aggregate ordering; Debezium is the documented
production upgrade path. Consumers are **idempotent** (processed-event table keyed by
event_id) because delivery is at-least-once. Every topic gets a `.dlq` twin plus a
redrive runbook. Event envelopes carry `event_id`, `aggregate_id`, `type`, `version`,
`occurred_at`, `trace_context`.

### F6 [MAJOR] — Event ordering
Ordering is only guaranteed per partition. **Rule: partition key = aggregate ID**
(account_id for ledger events, payment_id for saga events). Consumers must tolerate
cross-aggregate reordering. Schema evolution: versioned event types (`…​.v1`), additive
changes only within a version; breaking change = new topic version, dual-publish during
migration.

### F7 [MAJOR] — Idempotency backed by Redis alone loses money
Redis eviction/failover forgets a key → a retried debit executes twice. **Design:** Redis
is the *fast path* (deduplicate hot retries in O(1)); the **source of truth is a DB unique
constraint** `(idempotency_key, actor_id)` in the owning service. Same layering for
distributed locks: Redisson lock for latency, DB row lock (`SELECT … FOR UPDATE`) as the
correctness backstop — a lost Redis lock must never be able to corrupt state.

### F8 [MAJOR] — Security gaps in the proposal
JWT alone is not "OAuth2 security." Required: authorization-server issued access tokens
(short TTL, 10 min) + **refresh token rotation with reuse detection** (rotated family →
revoke all on replay); token revocation via Redis denylist checked at the gateway; MFA
via TOTP (RFC 6238) with recovery codes; RBAC claims minted at token issue; **service-to-
service auth** (client-credentials tokens; mTLS via mesh documented as the production
step); secrets never in git — K8s Secrets + external-secrets pattern; per-route rate
limits at the gateway (Redis token bucket). PII (KYC docs) in object storage with
pre-signed URLs, encrypted at rest, access audited.

### F9 [MAJOR] — SPOF inventory
Dev-compose runs single-node Postgres/Kafka/Redis — acceptable locally, but every Helm
chart must *demonstrate* the HA posture: ≥2 replicas + PodDisruptionBudgets + anti-
affinity for stateless services; Kafka 3-broker/RF=3/min.insync.replicas=2 values file;
Postgres primary+replica via operator (documented); Redis with a stated loss-tolerance
(cache/lock fast-path only — see F7, so Redis loss degrades latency, not correctness).
The gateway is stateless and horizontally scalable; JWT validation is local (JWKS cached)
so identity-service downtime does not take down reads.

### F10 [MAJOR] — CQRS "where appropriate" means *rarely*
CQRS everywhere doubles every service's surface. It earns its cost in exactly two places:
(1) **ledger**: write model = append-only journal; read model = balances + statement
projections; (2) **intelligence**: read-only projections of transaction streams for
fraud/insights. Everywhere else, a well-indexed relational model behind a clean port is
the correct, boring choice — and saying so is the senior answer.

### F11 [MAJOR] — AI in the money path
An LLM call in the synchronous payment path is a latency and availability defect. **
Design:** fraud scoring is a *fast rules+features engine* consulted synchronously with a
strict budget (p99 < 50 ms, circuit-broken, fail-open-with-limits policy documented);
LLM-grade analysis (anomaly narratives, insights, assistant, OCR-KYC) is **asynchronous**,
consuming events and object storage, publishing scores/results back as events. The
assistant (Claude API) is user-facing chat, never transaction authorization.

### F12 [MINOR] — Config server / Eureka are the wrong defaults on Kubernetes
K8s ConfigMaps/Secrets + DNS-based service discovery replace Spring Cloud Config/Eureka.
Carrying both is résumé-driven redundancy; document why they're absent.

### F13 [MINOR] — Quality gates must be tiered or they'll be ignored
A flat "90% coverage + mutation testing on everything" gate for one engineer guarantees
gate-rot. **Tiered gates:** money-path modules (ledger domain, payment saga) — 90% line /
80% mutation (PIT); other services — 75% line; all services — SpotBugs/Checkstyle/PMD
zero-error, OWASP dependency check, Trivy image scan, Testcontainers integration suite,
contract tests on every cross-service interaction (Spring Cloud Contract).

### F14 [MINOR] — Observability needs correlation, SLOs, and dashboards-as-code
OTel SDK in every service exporting traces (Jaeger) and metrics (Prometheus); logs as
JSON with `trace_id`/`span_id` injected; W3C tracecontext propagated over REST *and*
Kafka headers. Defined SLOs: transfer p99 < 500 ms end-to-end, ledger post p99 < 50 ms,
availability 99.9%, event end-to-end lag p95 < 5 s. Grafana dashboards (RED per service +
saga/outbox/consumer-lag panels) committed as JSON. Alert rules committed with runbooks.

---

## 3. Redesigned target architecture (v2)

### 3.1 Services (8) — each exists for a reason no other service can absorb

| # | Service | Bounded context | Flagship patterns it demonstrates | Owns |
|---|---|---|---|---|
| 1 | **api-gateway** | Edge | Spring Cloud Gateway, JWKS-cached JWT validation, Redis token-bucket rate limiting, request logging | (stateless) |
| 2 | **identity-service** | AuthN/AuthZ | OAuth2 authorization server, refresh rotation + reuse detection, TOTP MFA, RBAC | `identity_db` |
| 3 | **customer-service** | Customer & KYC | KYC state machine, document upload to MinIO (pre-signed URLs), PII handling | `customer_db` + object storage |
| 4 | **ledger-service** | Money truth | Immutable double-entry journal, CQRS balance/statement projections, hexagonal exemplar | `ledger_db` |
| 5 | **payment-service** | Money movement | Orchestrated saga, outbox, idempotency (Redis fast-path + DB truth), Resilience4j suite, beneficiaries & limits | `payment_db` |
| 6 | **credit-service** | Credit products | Loans + EMI amortization, virtual cards, interest accrual scheduler | `credit_db` |
| 7 | **intelligence-service** | Risk & AI | Sync fraud rules engine (budgeted), async anomaly detection, insights projections (CQRS read), OCR-KYC worker, Claude assistant | `intel_db` |
| 8 | **notification-service** | Engagement | Kafka consumer groups, template rendering, WebSocket push, delivery retries + DLQ | `notif_db` |

Frontends (Phase 8): **Next.js customer portal** and **admin portal** (ops: KYC review
queue, saga inspector, DLQ redrive, feature flags).

Absorbed contexts (and why): *Account/Wallet* → ledger accounts + customer profile;
*Beneficiary/Limit/Transaction-history* → payment; *Interest* → credit; *Settlement/
Reconciliation* → batch jobs inside ledger (a recon job proving Σdebits=Σcredits and
projection=journal is a **better** interview story than an empty service); *Audit* →
event-sourced from Kafka into the observability stack.

### 3.2 Communication matrix

| Path | Style | Why |
|---|---|---|
| Gateway → services | REST (sync) | User-facing request/response; local JWT validation keeps identity off the hot path |
| payment → ledger `postEntries` | REST (sync) | The pivot must be synchronous and strongly consistent — the user needs a definitive answer |
| payment → intelligence `preScore` | REST (sync, 50 ms budget, circuit breaker, documented fail policy) | Risk decision needed *before* the pivot |
| ledger → world (`ledger.entries.v1`) | Kafka | Facts about money, fan-out to N consumers; async because no consumer may block a posting |
| payment → world (`payments.v1`) | Kafka | Saga lifecycle facts; notification/intelligence must not add latency to payments |
| customer → world (`kyc.v1`) | Kafka | KYC status changes unblock account opening asynchronously |
| intelligence → world (`fraud.scores.v1`) | Kafka | Post-hoc scores; payment consumes to flag/hold |
| notification → browser | WebSocket (STOMP) | Real-time UX; polling wastes connections at 50 M users |
| customer ↔ MinIO/S3 | Pre-signed URLs | Files never transit service heap; services stay stateless |

Kafka topics (all with `.dlq` twins): `fintech.ledger.entries.v1` (key=account_id),
`fintech.payments.v1` (key=payment_id), `fintech.kyc.v1` (key=customer_id),
`fintech.fraud.scores.v1` (key=payment_id), `fintech.credit.v1` (key=loan_id),
`fintech.notifications.v1` (key=user_id).

### 3.3 Cross-cutting standards (apply to every service)

- **Hexagonal layout:** `domain/` (pure, zero Spring), `application/` (use-case services,
  ports), `adapter/in/rest|kafka`, `adapter/out/persistence|kafka|redis|http`. ArchUnit
  tests enforce the dependency rule in CI.
- **Money:** value object over minor units (`long` cents) + currency code; `NUMERIC` in
  DB; no floating point anywhere.
- **Errors:** RFC 7807 `application/problem+json` everywhere; error codes cataloged.
- **Threading:** virtual threads enabled; pinning audited (JFR) around JDBC.
- **Contracts:** OpenAPI committed per service; Spring Cloud Contract between payment↔ledger
  and gateway↔services; event schemas versioned in a `contracts/` module.
- **Testing per service:** domain unit tests (no Spring context), application tests with
  mocks, adapter tests with **Testcontainers** (Postgres, Kafka, Redis), consumer-driven
  contract tests, one k6 load profile with pass/fail thresholds.
- **CI (GitHub Actions monorepo):** path-filtered reusable workflow → build → static
  analysis (SpotBugs/Checkstyle/PMD) → unit+integration (Testcontainers) → coverage gates
  (tiered, F13) → PIT on money-path → OWASP dep check → Docker build → Trivy → Helm lint
  → (main) push chart + manifest.
- **Deploy:** one Helm chart per service from a shared library chart; `kind`-compatible
  umbrella chart for local cluster demos; readiness = dependencies checked, liveness =
  process only (never fail liveness on downstream outage — restart storms).

---

## 4. Phased delivery plan (each phase = designed → built → tested → reviewed)

| Phase | Deliverable | Exit criteria |
|---|---|---|
| 0 | Monorepo scaffold (`platform/`), parent build, shared `platform-commons` (envelope, problem+json, otel config), docker-compose infra (PG/Kafka/Redis/MinIO/Jaeger/Prometheus/Grafana), CI skeleton | `./mvnw verify` green; compose up; hello-trace visible in Jaeger |
| 1 | **ledger-service** — the hexagonal/DDD exemplar: journal, postings, projections, outbox, recon job | Invariant tests (Σd=Σc), Testcontainers suite, 90%/80% PIT on domain, load test ≥ 1 k postings/s locally |
| 2 | **payment-service** — saga orchestrator, idempotency, Resilience4j, beneficiaries/limits | Kill-tests: crash at every saga step recovers correctly; duplicate-request test; contract tests vs ledger |
| 3 | **identity-service** + gateway hardening — OAuth2 AS, refresh rotation, MFA, RBAC | Token replay detection test; gateway rate-limit test |
| 4 | **customer-service** — KYC state machine, MinIO documents | Pre-signed upload flow; KYC events consumed by identity (account activation) |
| 5 | **intelligence-service** — fraud rules (sync, budgeted), anomaly consumer, insights projections, OCR-KYC worker, Claude assistant | Fraud budget p99 < 50 ms under load; chaos test: intelligence down ⇒ payments follow documented fail policy |
| 6 | **credit-service** + **notification-service** (WebSocket) | EMI correctness ports from monolith tests; WS push demo; DLQ redrive runbook exercised |
| 7 | K8s/Helm umbrella, GitHub Actions full pipeline, Grafana dashboards-as-code, k6 suite, failure-injection demos | `kind` cluster demo script; dashboards render; SLO report generated |
| 8 | Next.js customer portal + admin portal (saga inspector, KYC queue, DLQ tools) | E2E happy-path + failure-path walkthroughs |

Per-service design docs follow the 23-point template (`docs/architecture/TEMPLATE.md`)
**before** that service's code, per the review gate.

## 5. What the existing monolith becomes

It stays in the repo as the **reference implementation** — its ledger math, EMI
amortization, and idempotency tests seed Phases 1, 2, and 6. Strangler-style extraction
is itself an interview talking point.

## 6. Open decision for the sponsor

**Scope: 8 services (recommended) vs. the literal 15–20.** Everything else in this
review stands either way; only the decomposition table changes. The reviewer's position:
8 is the production-correct answer for these constraints and the stronger interview
artifact; 18 optimizes a bullet-point count at the cost of depth everywhere.
