# Payment Service — Design Document

**Status:** APPROVED FOR IMPLEMENTATION (Phase 2) · Port 8082 · DB `payment_db` ·
Topic `fintech.payments.v1` · Depends on: ledger-service (sync REST, the pivot)

## 1. Business responsibility
Customer money movement: transfers between accounts, deposits and withdrawals against
the external world. Owns the payment lifecycle (saga), client idempotency, and transfer
limits. It decides *whether* money should move; the ledger decides *that* it moved.

## 2. Why this service exists
The payment workflow changes at product speed (limits, risk rules, new payment types)
and must absorb retry storms and partner latency — a failure domain deliberately
separated from the ledger's correctness domain.

## 3. Why it cannot belong to another service
Inside the ledger it would drag product logic into the money-truth core (violating
Phase 1's minimal-surface guarantee); inside a future "customer" context it would couple
the highest-throughput write path to profile CRUD.

## 4. Database design (`payment_db`)

**`payments`** — the saga state machine, one row per requested movement.
| Column | Why |
|---|---|
| `id UUID PK` | Payment identity; also the ledger idempotency key (`pay-{id}`), making the pivot exactly-once |
| `client_idempotency_key VARCHAR(100) UNIQUE NOT NULL` | Client retry dedup — DB is the source of truth; Redis is only the fast path (review F7) |
| `type VARCHAR(16)` | TRANSFER / DEPOSIT / WITHDRAWAL — selects the posting shape |
| `source_account_id / destination_account_id UUID` | Ledger account refs; nullable per type (deposit has no customer source) |
| `amount_minor BIGINT CHECK (> 0)`, `currency VARCHAR(3)` | Money in minor units, platform-wide rule |
| `status VARCHAR(20)` | Saga state: RECEIVED → RISK_APPROVED → (LEDGER_PENDING ⇄) POSTED → COMPLETED, or FAILED |
| `failure_reason VARCHAR(64)` | Terminal diagnosis (LIMIT_EXCEEDED, INSUFFICIENT_FUNDS, RISK_REJECTED…) |
| `ledger_entry_id UUID` | Pivot receipt — proof the money moved |
| `requested_by VARCHAR(64)` | Actor ref for audit (JWT subject once identity ships; header until then) |
| `created_at / updated_at TIMESTAMPTZ` | `updated_at` drives stuck-saga detection |
| `version BIGINT` | Optimistic guard; state advances only via status-CAS updates |

**`outbox`** — identical shape to ledger's (accepted duplication; extract a shared
module only when a third service needs it — rule of three).

Indexes: `payments(source_account_id, created_at)` (daily-limit sum),
`payments(status, updated_at)` (recovery scan), partial outbox backlog index.

## 5. API design (RFC 7807 errors)
| Endpoint | Why |
|---|---|
| `POST /v1/payments` (`Idempotency-Key` header **required**) | The single money-movement command. 201 = COMPLETED synchronously; **202 = accepted but parked LEDGER_PENDING** (ledger unreachable — outcome unknown, recovery will finish it); 200 = idempotent replay; 422 problem (`paymentId` property) = terminal FAILED |
| `GET /v1/payments/{id}` | Poll a parked payment; support/debug |
| `GET /v1/payments?accountId=&page=&size=` | Account activity from the payment perspective |

## 6–7. Events & topics
Produces `fintech.payments.v1` (+ `.dlq`), key = `payment_id`: `payment.completed.v1`,
`payment.failed.v1` via outbox — async because notification/intelligence must never add
latency or availability risk to the payment path. Consumes: nothing in v1
(`fraud.scores.v1` consumption lands with intelligence-service).

## 8. Failure scenarios — the saga's whole point
| Scenario | Handling |
|---|---|
| Limit exceeded / risk rejected | FAILED before pivot — nothing to compensate |
| Ledger 422 (insufficient funds…) | Definitive rejection → FAILED(reason); no retry — 4xx is an answer, not an outage |
| Ledger timeout / 5xx / circuit open | **Outcome unknown** → park LEDGER_PENDING; recovery re-posts with the *same* idempotency key — ledger replay semantics make resume exact (posted-once, response replayed) |
| Crash between any two saga states | Every transition is its own committed transaction; recovery job resumes from the persisted state |
| Concurrent client retry | Redis fast path, then DB unique key; loser returns winner's payment (200) |
| Recovery vs live request race | Status-CAS updates (`… WHERE status = :expected`); losers no-op |
| Outbox publish failure | Same at-least-once + DLQ pattern as ledger |

## 9. Retry strategy
Resilience4j on the ledger client only: retry ×3, 200 ms backoff, **only** on transport
errors/5xx (`LedgerRejectedException` is ignored — never retry a 4xx); circuit breaker
(10-call window, 50% threshold, 5 s open) so a dying ledger sheds load fast; open
circuit ⇒ park, don't fail. The recovery scheduler is the long-horizon retry (30 s
scan interval, resumes non-terminal payments idle > threshold).

## 10. Idempotency
Layer 1 Redis (`payment:idem:{key}` → paymentId, TTL 24 h) absorbs hot retries in O(1);
**fails open** — Redis loss degrades latency only. Layer 2 `client_idempotency_key`
unique constraint is the truth. Layer 3: the ledger call keyed `pay-{paymentId}` makes
the pivot itself idempotent. Money can be lost by a cache; it cannot be lost by a
unique constraint — hence the layering.

## 11–12. Scaling & caching
Stateless replicas; recovery scan uses `SKIP LOCKED`-style CAS so replicas don't fight.
Hotspot: daily-limit SUM per source account — index-covered; documented upgrade is a
Redis counter with DB reconciliation. No response caching (payment state must be fresh).

## 13. Security
Edge-facing via gateway once identity ships (same conditional resource-server chain as
ledger; `payments:write` scope). Until then `X-Requested-By` header is recorded for
audit and marked as a Phase 3 replacement. No PII stored.

## 14–17. Logging, monitoring, metrics, health
JSON logs with `payment_id`, `status`, `trace_id` on every transition; never log
idempotency keys at INFO. Metrics: `payment_initiated_total{type}`,
`payment_completed_total`, `payment_failed_total{reason}`, `payment_parked_total`,
`payment_recovered_total`, `payment_saga_duration_seconds` histogram, outbox backlog
gauge, plus Resilience4j's `resilience4j_circuitbreaker_state`. Alerts: parked > 10 for
5 min; circuit open > 1 min; recovery failures. Readiness = DB; liveness = process.
Kafka/Redis/ledger outages must NOT fail readiness (degraded-but-accepting is the
design: park and recover).

## 18. Deployment
2+ replicas, PDB; recovery job runs on every replica safely (CAS). Config via
ConfigMap/Secrets; suspense account ids injected as config (provisioned in ledger at
environment bootstrap).

## 19–21. Testing
**Unit:** status-transition table, limit policy, saga step logic with Mockito ports.
**Integration (Testcontainers Postgres + Redis + Kafka, WireMock as ledger):** happy
transfer; replay; ledger-422 → FAILED; ledger-503 → 202 parked → WireMock heals →
recovery completes it (Awaitility); circuit-breaker opens after repeated 5xx (park, not
fail); `payment.completed` envelope on Kafka. WireMock stubs mirror the ledger OpenAPI —
consumer-driven contracts formalized when the contract module lands (documented debt).
**Load (k6, later phase):** 500 rps initiate, p99 < 500 ms with ledger stub at 20 ms.

## 22. Disaster recovery
PITR on `payment_db`. After restore, recovery re-drives non-terminal sagas against the
ledger; idempotency keys make double-drive harmless. RPO ≤ 5 min, RTO ≤ 30 min.

## 23. Trade-offs
- **Orchestration over choreography** — one place to see/resume a payment; accepted
  coupling of payment→ledger API.
- **Sync happy path** (client gets COMPLETED in-request) over queue-first — better UX,
  and the park-and-recover path covers the async case anyway.
- **Outbox code duplicated** from ledger — rule of three before extracting a module.
- **Beneficiaries deferred** to keep v1 surface = the saga; the monolith still serves
  them (strangler).
- **Risk check is a no-op adapter in v1** — the port, budget (50 ms), and circuit
  breaker are wired now so intelligence-service plugs in without touching the saga.
