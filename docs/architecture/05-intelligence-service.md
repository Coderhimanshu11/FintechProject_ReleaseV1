# Intelligence Service — Design Document

**Status:** APPROVED FOR IMPLEMENTATION (Phase 5) · Port 8086 · DB `intel_db` ·
Consumes `fintech.payments.v1`, `fintech.ledger.entries.v1` · Produces `fintech.fraud.scores.v1`

## 1–3. Responsibility & boundaries
Owns **risk and insight**: the synchronous pre-pivot fraud decision, the asynchronous
behavioural feature store those decisions read, anomaly scoring after the fact, and the
customer-facing AI assistant. It exists separately because its workload is the opposite
of every money service: read-heavy, latency-budgeted, model-driven, and *allowed to be
wrong*. Putting it inside payment would couple the money path's availability to an
analytics workload; putting it in the ledger would violate that service's
minimal-surface guarantee.

## 4. The central architectural rule: two speeds, never mixed

| | **Synchronous** (in the payment path) | **Asynchronous** (everything else) |
|---|---|---|
| What | Deterministic rules over precomputed features | Anomaly scoring, insights projections, OCR-KYC, LLM assistant |
| Budget | p99 < 50 ms, hard timeout 200 ms, circuit-broken | Seconds to minutes; nobody is waiting |
| Why | A regulator asks *"why was this blocked?"* — the answer must be a rule with a name and a threshold, reproducible on demand. An LLM cannot answer that, and its p99 is not a number you can put in a payment path | Narrative, model-driven analysis has real value once the money has already moved |
| Failure | Payment applies its own policy (below) — intelligence being down never blocks a payment silently | Consumer lag; the DLQ and lag alarms are the safety net |

**This is the single most important decision in this service.** Every "AI in fintech"
design that puts a model call inline is buying an availability incident.

### The unavailable-risk policy (owned by payment, not by intelligence)
When the risk call times out or the breaker is open, the adapter returns `UNAVAILABLE`
and **payment-service** decides:
- amount ≤ `payment.risk.fail-open-below-minor` → **proceed** (fail open). Blocking every
  small payment during an analytics outage is self-inflicted downtime.
- amount above it → **fail closed**, payment FAILS with `RISK_UNAVAILABLE`.

The threshold is the explicit, tunable statement of how much money the business will
risk to stay available. Owning it in payment keeps intelligence from deciding whether
money moves.

## 5. Database design (`intel_db`)

**`account_features`** — the read model the sync engine consults; one row per account,
updated by consumers. Precomputed because a 50 ms budget cannot afford aggregation.
| Column | Why |
|---|---|
| `account_id UUID PK` | Subject of the risk decision |
| `payments_last_hour INT`, `amount_last_hour_minor BIGINT` | Velocity rules — the classic card-testing/burst signal |
| `payments_last_day INT`, `amount_last_day_minor BIGINT` | Daily behaviour baseline |
| `window_hour_started_at`, `window_day_started_at TIMESTAMPTZ` | Fixed-window boundaries; the counters reset lazily on read/update rather than by a sweeper job |
| `lifetime_payments BIGINT`, `max_payment_minor BIGINT` | "Largest ever" comparison — the amount-anomaly rule needs a baseline, and a new account has none, which is itself a signal |
| `updated_at TIMESTAMPTZ` | Staleness: if features lag badly the rules are scoring yesterday's behaviour |

**`known_counterparties`** — `(account_id, counterparty_account_id)` seen before.
First-time-payee is one of the highest-signal, lowest-cost fraud features in payments.

**`risk_assessments`** — every sync decision: `id`, `payment_id`, `account_id`,
`amount_minor`, `decision`, `score`, `triggered_rules` (JSONB), `evaluated_at`,
`latency_ms`. **This table is the audit answer to "why was this blocked?"** and the
dataset a future ML model would train on.

**`processed_events`** — `event_id UUID PK`, `consumer VARCHAR`, `processed_at`.
Kafka is at-least-once; this is what makes consumption effectively-once
(review F5). Insert-first: the insert *is* the claim.

**`anomaly_scores`** — async post-hoc scores published to `fraud.scores.v1`.

Indexes: `risk_assessments(payment_id)`, `risk_assessments(account_id, evaluated_at)`,
`known_counterparties(account_id, counterparty_account_id)` unique.

## 6–7. Events
**Consumes** `fintech.payments.v1` (feature updates + anomaly scoring) and
`fintech.ledger.entries.v1` (balance-movement features), both with idempotent handlers
keyed on the envelope `eventId`. **Produces** `fintech.fraud.scores.v1` (key =
paymentId) so payment/ops can react to post-hoc findings. Consumer groups are
per-purpose (`intel-features`, `intel-anomaly`) so a slow scorer cannot stall feature
updates — different lag budgets, different groups.

## 8. Failure scenarios
| Scenario | Handling |
|---|---|
| Sync assessment exceeds budget | Caller times out at 200 ms → `UNAVAILABLE` → payment's policy applies |
| Feature row missing (new account) | Treated as a *risk signal*, not an error: no history = elevated caution |
| Consumer sees a duplicate event | `processed_events` insert conflicts → skipped, no double counting |
| Consumer sees events out of order | Features are commutative counters; ordering per account is guaranteed by the partition key anyway |
| Poison message | Retries then DLQ; the handler never blocks the partition indefinitely |
| LLM/API outage (assistant) | Assistant degrades to a deterministic summary from the read model; it is never on a money path |
| DB down | Sync assessments fail fast → `UNAVAILABLE`; consumers pause and resume from their offsets |

## 9–10. Retries & idempotency
Sync path retries nothing — a retry inside a 50 ms budget is a fantasy. Consumers use
Spring Kafka's `DefaultErrorHandler` (3 attempts, exponential backoff) then DLQ.
Idempotency is the `processed_events` claim; assessments are keyed by `payment_id` so a
replayed request returns the stored decision rather than re-scoring.

## 11–13. Scaling, caching, security
Feature reads are single-row primary-key lookups — the whole reason the write path is
async. Consumers scale by partition count. **No Redis:** a PK lookup on a warm Postgres
page already meets the budget, and a cache would add a staleness axis to a decision that
is being audited. Security: service-to-service only for `/v1/risk/assess`
(`risk:assess` scope); the assistant is user-scoped and returns only the caller's data;
the LLM prompt carries account-level aggregates, **never PII or credentials**, and the
system prompt states the assistant may not authorize or execute transactions.

## 14–17. Observability
`risk_assessments_total{decision}`, `risk_assessment_latency` (histogram — **the SLO
lives here**), `risk_rules_triggered_total{rule}`, `intel_events_consumed_total{topic}`,
`intel_events_duplicate_total` (proves idempotency is doing work),
`intel_consumer_lag`, `assistant_requests_total{outcome}`. Alerts: p99 latency > 50 ms
for 5 min; feature staleness > 5 min; consumer lag > 10k. Readiness = DB; **Kafka and
the LLM API are explicitly excluded from readiness** — degraded intelligence must not
remove a healthy pod.

## 18–22. Deployment & testing
2+ replicas. **Unit:** every rule in isolation with a table of inputs → expected
triggers; score aggregation; window-rollover arithmetic. **Integration
(Testcontainers Postgres + Kafka):** assess returns a decision within budget; a payment
event updates features and the *next* assessment reflects it (the async→sync loop, the
service's whole thesis); a duplicate event is counted once; first-time-counterparty
triggers; an assessment replay returns the stored decision. **Cross-service:** payment
+ WireMock intelligence proving (a) a rejection fails the payment before the pivot and
(b) an intelligence outage applies the fail-open/fail-closed threshold correctly.

## 23. Trade-offs
- **Rules over ML for the sync decision**: explainability and a bounded p99. The
  `risk_assessments` table is deliberately the training set for a future model, which
  would then run *asynchronously* and feed thresholds back — not inline.
- **Fixed windows over sliding**: one row, O(1), no time-series store. Slightly coarser;
  the accepted cost of meeting the budget on Postgres.
- **No Redis** (§11-13).
- **OCR-KYC documented, not implemented** in v1: it consumes `fintech.kyc.v1` and
  *proposes* a decision that a human commits (customer-service §23). Automating the
  approval is a regulatory decision, not an engineering one — the seam is defined so
  the worker can land without touching the KYC state machine.
