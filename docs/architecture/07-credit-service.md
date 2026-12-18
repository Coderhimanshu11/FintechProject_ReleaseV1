# Credit Service — Design Document

**Status:** APPROVED FOR IMPLEMENTATION (Phase 6) · Port 8085 · DB `credit_db` ·
Topic `fintech.credit.events.v1`

---

## 1. Business responsibility
Credit owns the bank's **lending products**: term loans (apply → underwrite → disburse →
repay) and revolving credit lines with cards drawn against them. It answers *"what does
this customer owe, on what schedule, and what happens if they miss it."*

It does **not** own money. Every disbursement, repayment, interest charge and fee is a
posting request to the ledger. Credit owns the *obligation*; the ledger owns the *balance*.

## 2. Why this service exists
Lending has a change cadence (product terms, rates, and underwriting rules change
constantly) and a compute profile (nightly batch accrual over every open account) that
nothing else on the platform shares. Its batch window would contend with the payment
path's latency budget if colocated, and its rate/term churn would drag the money-path
services into weekly releases.

## 3. Why it cannot belong to another service
- **Not in payment-service.** Payments are point-in-time and short-lived; a loan is a
  multi-year stateful obligation with a schedule that must survive every deploy in
  between. Colocating gives payments a batch scheduler and a five-year retention story
  it does not want.
- **Not in ledger-service.** The ledger must never learn what a "loan" is. The moment it
  grows an `interest_rate` column, every product change becomes a change to the
  highest-assurance code on the platform (review finding F3's logic, applied again).
- **Debit cards are deliberately out of scope.** A debit card is an instrument over a
  deposit account and belongs with the account, not with credit. Only cards drawn
  against a *credit line* live here. Putting both here would couple deposit products to
  the lending release train for no reason other than the word "card" appearing twice.

## 4. Database design (`credit_db`, Flyway-managed)

**`loan_applications`** — the underwriting record, kept even when rejected.
| Column | Why |
|---|---|
| `id UUID PK` | UUIDv7 for index locality |
| `customer_id UUID` | Reference only; credit stores no PII (§13) |
| `principal_minor BIGINT` | Minor units, never floating point |
| `currency VARCHAR(3)` | VARCHAR not CHAR — `bpchar` breaks Hibernate validation (learned twice) |
| `term_months INT` | Schedule length |
| `annual_rate_bp INT` | **Basis points, integer.** A rate stored as `double` reintroduces the rounding error the minor-unit discipline exists to prevent |
| `status VARCHAR(24)` | RECEIVED → UNDER_REVIEW → APPROVED/REJECTED → DISBURSED |
| `decision_reason VARCHAR(255)` | Regulatory: adverse action must be explainable |
| `risk_score INT` | Snapshot at decision time — not a live lookup, or the audit trail changes retroactively |
| `idempotency_key VARCHAR(64) UNIQUE` | Source of truth for duplicate submission (§10) |
| `created_at / updated_at TIMESTAMPTZ` | Audit |

**`loans`** — an approved, disbursed obligation.
| Column | Why |
|---|---|
| `id UUID PK` | |
| `application_id UUID UNIQUE` | One loan per application; the constraint enforces it |
| `customer_id UUID`, `disbursement_account_id UUID` | Where the money went |
| `principal_minor BIGINT`, `annual_rate_bp INT`, `term_months INT` | Frozen product terms — a later rate change must never alter an existing loan |
| `emi_minor BIGINT` | Computed once at disbursement, stored, never recomputed (§23) |
| `outstanding_principal_minor BIGINT` | Denormalised for fast reads; reconciled against the schedule nightly |
| `status VARCHAR(24)` | PENDING_DISBURSEMENT → ACTIVE → CLOSED / WRITTEN_OFF / DEFAULTED |
| `ledger_entry_ref VARCHAR(64)` | Ties the disbursement to its journal entry — the audit join |
| `disbursed_at, closed_at TIMESTAMPTZ` | |

**`installments`** — the amortisation schedule, generated once.
| Column | Why |
|---|---|
| `id UUID PK`, `loan_id UUID FK` | |
| `sequence_no INT` | 1..term_months; `UNIQUE (loan_id, sequence_no)` makes double-generation impossible |
| `due_date DATE` | Batch driver |
| `principal_minor / interest_minor / total_minor BIGINT` | Split stored, not derived — see the rounding invariant in §23 |
| `paid_minor BIGINT DEFAULT 0` | Supports partial payment |
| `status VARCHAR(16)` | SCHEDULED → DUE → PAID / PARTIAL / OVERDUE |
| `paid_at TIMESTAMPTZ` | |
| Index `(status, due_date)` | The nightly sweep's only access path |

**`credit_lines`** + **`line_accruals`** — revolving credit.
| Column | Why |
|---|---|
| `credit_lines.limit_minor / drawn_minor BIGINT` | Available = limit − drawn, computed, never stored |
| `credit_lines.daily_rate_bp INT` | Revolving interest accrues daily, unlike a term loan |
| `line_accruals (line_id, accrual_date) UNIQUE` | **The idempotency guarantee for money creation.** A batch that reruns must not charge twice; the database enforces it, not the scheduler (§10) |

**`cards`** — instruments over a credit line.
| Column | Why |
|---|---|
| `token VARCHAR(64) UNIQUE` | **The PAN is never stored, never logged, never returned.** Only a token from the issuer |
| `last_four VARCHAR(4)`, `bin VARCHAR(8)` | Enough to render a card row in the UI; not enough to transact |
| `status VARCHAR(16)` | REQUESTED → ACTIVE → BLOCKED / EXPIRED |
| `expiry_month INT, expiry_year INT` | |

Storing a PAN would drag this service, its database, its backups, and its logs into PCI
DSS scope. Tokenisation keeps the entire platform out of it — that is the whole design.

**`outbox`** — the shared `platform-outbox` table.

## 5. API design
| Endpoint | Why | Errors |
|---|---|---|
| `POST /v1/loan-applications` | Apply. Requires `Idempotency-Key` | 400 validation, 409 duplicate key with different body, 422 ineligible |
| `GET /v1/loan-applications/{id}` | Status polling | 404, 403 (not owner) |
| `POST /v1/loan-applications/{id}/decision` | Underwriter decision. **Role `CREDIT_OFFICER`** | 403, 404, 409 wrong state |
| `POST /v1/loans/{id}/disburse` | Runs the disbursement saga | 409 wrong state, 503 ledger unavailable |
| `GET /v1/loans/{id}` / `GET /v1/loans?customerId=` | Customer view | 403 IDOR guard |
| `GET /v1/loans/{id}/schedule` | The EMI table the UI renders | 404 |
| `POST /v1/loans/{id}/repayments` | Make a payment. Requires `Idempotency-Key` | 409, 422 overpayment |
| `POST /v1/credit-lines` / `GET /v1/credit-lines/{id}` | Revolving product | |
| `POST /v1/cards` / `POST /v1/cards/{id}/block` | Issue / block. Block is deliberately one-way | 409 |

All errors are RFC 7807 `application/problem+json`, matching the rest of the platform.

## 6. Event design
Produced (envelope: `eventId`, `aggregateId`, `type`, `version`, `occurredAt`, `traceparent`):
`LoanApplicationSubmitted`, `LoanApproved`, `LoanRejected`, `LoanDisbursed`,
`InstallmentDue`, `InstallmentPaid`, `LoanOverdue`, `LoanClosed`, `CardIssued`, `CardBlocked`.

Consumed: `CustomerKycApproved` (from customer-service) — a loan may not be disbursed to
an unverified customer, and credit will not make a synchronous call to ask. It keeps a
local KYC-status projection, so customer-service being down never blocks disbursement.

Payloads are additive-only; a breaking change ships as `.v2` alongside `.v1`.

## 7. Kafka topics
| Topic | Key | Ordering argument | Retention |
|---|---|---|---|
| `fintech.credit.events.v1` | `loanId` (or `lineId`) | Per-loan ordering is the only ordering that matters: `Disbursed` must precede `InstallmentPaid` for the *same* loan. Cross-loan order is meaningless, so the key buys parallelism for free | 7 days |
| `fintech.credit.events.v1.dlq` | same | Poison messages park here rather than blocking the partition | 30 days |

## 8. Failure scenarios
| # | Scenario | Detection | Handling | Blast radius |
|---|---|---|---|---|
| F1 | Ledger unavailable mid-disbursement | Timeout / 5xx | Park in `DISBURSEMENT_PENDING`, recovery job re-drives with the same idempotency key | One loan, delayed |
| F2 | Ledger *outcome unknown* | Socket timeout after send | **Never blind-retry.** Park; the ledger's idempotency makes the re-drive safe | One loan |
| F3 | Accrual batch crashes halfway | Job metric + last-success gauge | `UNIQUE (line_id, accrual_date)` makes the rerun a no-op for lines already done | None — resumable |
| F4 | Accrual runs twice (two pods) | Duplicate-key violations | Same constraint. The scheduler is *not* trusted for correctness | None |
| F5 | Repayment posted, installment update crashes | Reconciliation mismatch | Repayment is recorded in the same transaction as the installment update; the ledger post is the pivot before it | One loan |
| F6 | Rounding drift in schedule | `Σ principal == principal_minor` assertion at generation | Reject the schedule; refuse to disburse | One loan, caught pre-money |
| F7 | Clock skew across pods shifts `due_date` | Dates derived from a single injected `Clock`, batch keyed by date not "now" | Idempotent by date | None |
| F8 | Customer KYC revoked after approval | Projection update | Disbursement re-checks local KYC at the pivot | One loan |

## 9. Retry strategy
Retry **only** transport failures and 5xx on the ledger call: 3 attempts, 100 ms base,
exponential with jitter, wrapped in a circuit breaker. **Never retry** a 4xx (a rejected
posting is a decision, not a blip), and never retry an unknown outcome — that parks.
The accrual batch does not retry within a run; it reruns tomorrow, idempotently.

## 10. Idempotency strategy
Three layers, same discipline as payment-service:
1. **Redis fast path** — `credit:idem:{key}`, 24 h TTL, fail-open. Cheap dedup only.
2. **Database unique constraint** — `loan_applications.idempotency_key`,
   `repayments.idempotency_key`, `line_accruals (line_id, accrual_date)`. **The source of
   truth.** Redis being empty, wrong, or down changes nothing about correctness.
3. **Downstream** — a deterministic `entry_ref` per posting (`loan-{id}-disb`,
   `loan-{id}-emi-{seq}`), so the ledger itself rejects the double post.

Layer 2 is what makes money correct; layers 1 and 3 only make it cheap and fast.

## 11. Scaling strategy
Stateless API pods, HPA on CPU. The bottleneck is the **nightly batch**, not the API:
it is O(open accounts). Sharded by `due_date` and claimed with
`FOR UPDATE SKIP LOCKED`, so adding pods adds throughput without a distributed lock.
Projected first pain point: single-writer Postgres on the accrual write at ~10M open
accounts, which is a partitioning problem, not a service-split problem.

## 12. Caching strategy
Redis holds: idempotency keys (§10) and the product rate card (rarely changes, read on
every application). Loan schedules are **not** cached — they are read rarely, must never
be stale, and a cache miss is a single indexed query. Total Redis loss degrades
performance and duplicate-detection latency; it does not affect correctness.

## 13. Security strategy
| Endpoint class | Authn | Authz |
|---|---|---|
| Customer reads | Bearer JWT | Ownership check — the `customerId` comes from the token, never the query string (IDOR) |
| Underwriting decisions | Bearer JWT | Role `CREDIT_OFFICER`; the applicant may never approve their own loan |
| Internal accrual endpoints | client_credentials | Service scope only, not reachable from the edge |

Data classification: no PII in this database — only customer *references*. PANs never
enter the system. Secrets come from the environment, never from config files.

## 14. Logging strategy
Structured ECS JSON with `traceId`. Always logged: `loanId`, `applicationId`, status
transitions, decision reasons, ledger `entryRef`. **Never logged:** PAN, card token,
customer name/address, or full request bodies on the application endpoints.

## 15. Monitoring strategy
Dashboard rows: application funnel (submitted → approved → disbursed), disbursement saga
health, batch freshness, portfolio quality. Alerts, each with a runbook:
| Alert | Severity | Why |
|---|---|---|
| `CreditAccrualStale` (last success > 26 h) | **page** | Interest silently not charged is revenue loss *and* a wrong customer balance |
| `CreditScheduleDriftDetected` | **page** | A schedule whose principal no longer sums to the loan means the books are wrong |
| `LoansParkedAccumulating` | warning | Disbursements stalled; money is safe but customers are waiting |
| `LedgerCircuitBreakerOpen{name="ledger"}` | warning | Reuses the existing payment-side rule |
| `OverdueRateSpike` | info | Portfolio signal, not a software fault |

Following the ledger's lesson: the batch publishes a **last-success timestamp**, and the
staleness alert is what makes the correctness alert trustworthy.

## 16. Metrics
RED on every endpoint via `http.server.requests` (histogram buckets — fleet quantiles).
Domain: `credit_applications_total{decision}`, `credit_disbursed_total`,
`credit_disbursed_amount_minor_total`, `credit_repayments_total{kind}`,
`credit_parked_total`, `credit_recovered_total`, `credit_accrual_last_success_epoch_seconds`,
`credit_accrual_lines_processed_total`, `credit_schedule_drift_loans`,
`credit_overdue_installments`, `credit_outstanding_principal_minor`.

## 17. Health checks
- **Liveness** — process only. It must never check Postgres, Kafka or the ledger:
  a downstream outage restarting every pod turns a partial outage into a total one.
- **Readiness** — Postgres reachable and Flyway migration complete. Kafka is *not* in
  readiness: the outbox means the service is still correct without it.
- **Startup probe** — generous, so slow migrations never trip liveness.

## 18. Deployment strategy
3 replicas, `requests 500m/512Mi`, `limits —/1Gi`, PDB `minAvailable: 2`, rolling update
`maxUnavailable: 0`. Migrations are expand-then-contract and ship one release ahead of the
code that needs them, so a rollback never meets a schema it cannot read. The batch runs as
a **`CronJob`, not a pod-local `@Scheduled`**, so replica count never changes how often
interest is charged.

## 19. Unit testing strategy
Domain target ≥ 90%. The amortisation calculator is tested against hand-computed fixtures
and property-based invariants: `Σ principal == principal`, `Σ total == Σ principal + Σ interest`,
every installment `> 0`, and the residual lands in the final installment. Ports are mocked;
`Clock` is always injected — no test may depend on the wall clock.

## 20. Integration testing strategy
Testcontainers (Postgres + Kafka), singleton pattern per the existing `PlatformContainers`.
WireMock stands in for the ledger to force F1/F2. Covered: full disbursement saga, park and
recover, idempotent replay returning the original result, accrual rerun changing nothing,
partial repayment, overdue transition, and the RBAC/IDOR guards.

## 21. Load testing strategy
k6, two profiles. (a) API: 200 rps of application submissions and schedule reads;
thresholds p99 < 800 ms, error rate < 0.1%. (b) Batch: 1M synthetic open lines, must
complete in < 30 min with zero duplicate accruals. Hotspot hypothesis: the batch's
`SELECT ... FOR UPDATE SKIP LOCKED` claim query, followed by outbox write amplification.

## 22. Disaster recovery
Postgres PITR, RPO 5 min / RTO 30 min. The schedule is reproducible: given the loan's
frozen terms it can be regenerated and compared byte-for-byte, which is exactly what the
drift detector does nightly. Outbox rows survive a crash, so no event is lost — only
delayed. Consumers rebuild their projections by replaying `fintech.credit.events.v1`.

## 23. Trade-offs
- **Stored schedule vs computed-on-read.** Stored. Computing on read means a future
  change to the rounding rule silently rewrites the past. Cost: a migration is needed to
  fix a genuinely wrong schedule — correct, because that *should* be deliberate.
- **Integer basis points vs `BigDecimal` rates.** Basis points. `BigDecimal` is exact but
  invites `divide()` without a rounding mode, which throws at runtime on a non-terminating
  expansion. Integer bp + explicit `HALF_EVEN` at one boundary is harder to get wrong.
  The residual is absorbed by the final installment so the principal sum is exact.
- **Rejected: credit posting balances directly.** It would give a second writer to the
  money invariant. Everything goes through the ledger, even when slower.
- **Rejected: synchronous KYC lookup at disbursement.** Would make credit's availability
  the product of customer-service's. A local projection is eventually consistent, which
  for "was this customer verified" is fine — verification does not expire in seconds.
- **Known debt:** underwriting is a rule table, not a model. Exit criteria: once labelled
  repayment outcomes exist, scoring moves to intelligence-service behind the existing
  risk port. Deliberately not built on synthetic data.
- **Known debt:** no early-settlement or restructure flow. Exit criteria: before any real
  customer money. Both change the schedule, and the schedule is immutable by design —
  they will be modelled as *supersede + new schedule*, never as an in-place edit.
