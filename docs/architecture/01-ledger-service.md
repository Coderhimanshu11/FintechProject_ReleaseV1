# Ledger Service — Design Document

**Status:** APPROVED FOR IMPLEMENTATION (Phase 1) · Port 8081 · DB `ledger_db` ·
Topic `fintech.ledger.entries.v1`

---

## 1. Business responsibility
The ledger is the bank's single source of truth for money. It records every movement as
an immutable double-entry journal entry and answers two questions authoritatively:
*"what is the balance of account X right now"* and *"how did it get there."*

## 2. Why this service exists
Money correctness has a different consistency requirement (strict serializability per
account, immutability, auditability) and a different change cadence (almost never) than
every other context. Isolating it means the highest-assurance code has the smallest
surface area, its database can be tuned for append-heavy writes, and no product feature
can "just update a balance."

## 3. Why it cannot belong to another service
Inside payment-service it would couple the money invariant to the fastest-changing
context (payments product logic), and every other debit source (credit, fees, interest)
would either route through payments (false coupling) or duplicate posting logic (drift).

## 4. Database design (`ledger_db`, Flyway-managed)

**`ledger_accounts`** — the chart of accounts.
| Column | Why |
|---|---|
| `id UUID PK` | Stable identity; UUIDv7 for index locality |
| `account_number VARCHAR(34) UNIQUE` | External reference (IBAN-length); never reuse ids externally |
| `owner_ref VARCHAR(64)` | Customer/service that owns it — the ledger stores a reference, not PII |
| `type VARCHAR(16) CHECK IN (ASSET, LIABILITY, INCOME, EXPENSE, SUSPENSE)` | Double-entry semantics; suspense accounts represent the external world |
| `currency CHAR(3)` | Single currency per account; cross-currency is FX, a different product |
| `status VARCHAR(16)` | ACTIVE / FROZEN / CLOSED — posting is refused on non-ACTIVE |
| `allow_negative BOOLEAN` | Suspense accounts may go negative; customer accounts may not — an invariant, not an if-statement in app code |
| `created_at TIMESTAMPTZ` | Audit |

**`journal_entries`** — one business event = one entry.
| Column | Why |
|---|---|
| `id UUID PK` | Identity |
| `entry_ref VARCHAR(64) UNIQUE` | Caller-supplied business reference (payment id, loan id) — the join key across services |
| `idempotency_key VARCHAR(100) UNIQUE NULL` | DB-level truth for exactly-once posting (F7 in the review) |
| `source_service VARCHAR(32)` | Which service posted — audit + per-source metrics |
| `description VARCHAR(255)` | Human-readable statement line |
| `posted_at TIMESTAMPTZ` | The ledger's clock; monotonic per account by row-lock ordering |

**`postings`** — the immutable legs. **No UPDATE or DELETE is ever issued;** a DB role
without UPDATE/DELETE privileges on this table enforces immutability below the app.
| Column | Why |
|---|---|
| `id BIGINT IDENTITY PK` | Cheap ordering within the service |
| `journal_entry_id UUID FK` | Parent entry |
| `account_id UUID FK` | The leg's account |
| `direction CHAR(1) CHECK IN (D, C)` | Debit/credit |
| `amount_minor BIGINT CHECK (> 0)` | Minor units; sign lives in `direction`, so amounts are always positive |
| `currency CHAR(3)` | Denormalized for recon queries without a join |

**`account_balances`** — CQRS read model, updated **in the same transaction** as the
postings (not eventually consistent internally — the projection and journal cannot
diverge under a single-node DB transaction).
| Column | Why |
|---|---|
| `account_id UUID PK FK` | 1:1 with account |
| `balance_minor BIGINT` | Current balance |
| `last_entry_id UUID` | Recon pointer: which entry produced this value |
| `updated_at TIMESTAMPTZ` | Staleness detection |

**`outbox`** — reliable event publishing (review F5).
| Column | Why |
|---|---|
| `id BIGINT IDENTITY PK` | Publish ordering |
| `aggregate_id VARCHAR(64)` | Kafka partition key (account id) |
| `event_type VARCHAR(64)`, `event_version INT` | Schema identification |
| `payload JSONB` | Serialized envelope payload |
| `occurred_at TIMESTAMPTZ`, `published_at TIMESTAMPTZ NULL` | Publish state; index on `published_at IS NULL` |

Indexes: `postings(account_id, id)` (statement scans), `journal_entries(entry_ref)`,
partial index `outbox(published_at) WHERE published_at IS NULL` (poller scans only the
backlog).

## 5. API design (sync REST, RFC 7807 errors)
| Endpoint | Why it exists |
|---|---|
| `POST /v1/accounts` | Other services (payment, credit, customer-onboarding saga) provision ledger accounts; the ledger owns numbering and invariants |
| `POST /v1/entries` | **The** money-movement command: `{entryRef, idempotencyKey, description, postings:[{accountId, direction, amountMinor, currency}]}`. Balanced-set validation (Σdebits=Σcredits per currency), row locks in ascending account-id order, overdraft check, projection update, outbox append — one DB transaction. Returns 201 with per-account resulting balances; replay of the same idempotency key returns 200 with the original result |
| `GET /v1/accounts/{id}/balance` | Authoritative balance read for the payment pivot |
| `GET /v1/accounts/{id}/statement?from&to&page` | Paged postings for statements/support |
| `GET /v1/recon/daily` (internal, admin-scoped) | Exposes recon job results: Σd=Σc and projection=journal drift report |

## 6–7. Events & topics
Produces `fintech.ledger.entries.v1` — **one `LedgerPostingRecorded` event per posting,
keyed by `account_id`**. Per-account ordering is what downstream projections (statements,
insights, fraud features) need; entry-level consumers re-join on `entry_ref`. Trade-off
accepted: 2+ events per entry vs. broken ordering with entry-level keys. DLQ:
`fintech.ledger.entries.v1.dlq`. Retention: 7 days (projections rebuild from the DB, not
from Kafka — Kafka is transport, not storage, here). Consumes: nothing in v1 (the ledger
is a source, which keeps its blast radius minimal).

## 8. Failure scenarios
| Scenario | Handling |
|---|---|
| Unbalanced posting set | 422, rejected before any write |
| Overdraft on `allow_negative=false` | 422 `INSUFFICIENT_FUNDS`; no partial writes |
| Duplicate idempotency key (race) | Unique constraint wins; loser re-reads and returns original result |
| Crash after commit, before publish | Outbox poller publishes on restart — no loss |
| Poller crash mid-batch | `FOR UPDATE SKIP LOCKED` + at-least-once → consumers dedupe on event_id |
| Projection drift (bug) | Nightly recon detects; rebuild command replays journal into `account_balances` |
| DB down | Service returns 503 via readiness; callers (payment saga) hold in RECEIVED state and retry — money never half-moves |

## 9. Retry strategy
The ledger itself retries nothing inbound (it is the pivot — callers own retries with the
same idempotency key). Outbox publishing retries forever with exponential backoff + DLQ
after 10 attempts per event.

## 10. Idempotency
`idempotency_key` unique constraint in `journal_entries` is the source of truth. No Redis
here — the ledger takes zero dependencies that could weaken its correctness story, and
p99 targets are met by Postgres alone. (Redis idempotency fast-path lives in
payment-service, where retry storms actually originate.)

## 11. Scaling strategy
Stateless service → horizontal replicas; contention is per-account row locks, which is
the *correct* serialization point. Hot suspense accounts are the known bottleneck →
mitigation documented: sharded suspense sub-accounts (`SYS-CASH-USD-00..15`) summed at
read time. Read path scales via the projection table and, later, read replicas.

## 12. Caching strategy
None on balances by design — an authoritative balance served from cache is how banks
double-spend. Statement pages are immutable history and safe for consumer-side caching.

## 13. Security
Service-to-service only (never exposed via gateway to end users); client-credentials JWT
with `ledger:post` / `ledger:read` scopes; DB role for the app lacks UPDATE/DELETE on
`postings`/`journal_entries`; no PII stored (owner_ref is an opaque id).

## 14. Logging
JSON logs; every posting logs `entry_ref`, `source_service`, account ids, amount,
`trace_id`. Never logged: owner PII (none exists here), idempotency keys at INFO (DEBUG
only).

## 15–17. Monitoring, metrics, health
RED metrics per endpoint + domain metrics: `ledger_entries_posted_total{source}`,
`ledger_posting_amount_minor_sum{currency}`, `ledger_outbox_backlog` (gauge, alert > 1000
for 5 min), `ledger_recon_drift_total` (alert on any non-zero — page immediately),
`ledger_overdraft_rejections_total`. Readiness = DB reachable + Flyway current; liveness
= process only. Grafana: ledger dashboard JSON committed in `platform/infra/grafana/`.

## 18. Deployment
2+ replicas, PDB minAvailable=1; resources 500m/512Mi requests; rolling update; Flyway
runs on startup with `out-of-order=false`; schema changes must be backward-compatible one
release back (N-1 rule).

## 19–21. Testing
**Unit (domain, no Spring):** balanced-set validator, Money arithmetic, overdraft rules,
account-type invariants — 90% line / 80% PIT mutation gate. **Integration
(Testcontainers Postgres + Kafka):** post→balance→statement flow; idempotent replay;
concurrent posting race (two threads, same key → one entry); outbox→Kafka publish; crash
simulation (kill poller between commit and publish). **Contract:** provider contract for
payment-service's client. **Load (k6):** target ≥1k postings/s locally, p99 < 50 ms,
zero balance drift under 10-minute soak (recon job as the oracle).

## 22. Disaster recovery
Postgres PITR (WAL archiving documented); RPO ≤ 5 min, RTO ≤ 30 min. Projections rebuild
from journal (runbook + admin command). Kafka loss is acceptable (7-day transport);
consumers requiring full history re-source from the ledger API.

## 23. Trade-offs (rejected alternatives)
- **Full event sourcing** rejected: journal-as-relational gives the same auditability
  with simpler ops; ES adds snapshotting/upcasting complexity with no interview-defensible
  benefit here.
- **Kafka as the ledger log** rejected: retention/compaction risks vs. a WAL-backed DB;
  Kafka remains transport.
- **Balance-in-cache** rejected (see §12).
- **Per-entry events** rejected for per-posting events (ordering, §6) — accepted cost:
  higher event volume.
