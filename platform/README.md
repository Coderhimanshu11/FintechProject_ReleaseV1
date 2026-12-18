# FinTech Platform (monorepo)

Event-driven digital banking platform — 8 independently deployable services (7 + the edge gateway), each with
its own database, communicating over REST (sync) and Kafka (async).

**Read first:** [`../docs/architecture/00-platform-architecture-review.md`](../docs/architecture/00-platform-architecture-review.md)
— the design review that produced this architecture. Every service has a 23-point design
doc in `../docs/architecture/` **before** its code exists.

## Layout

```
platform/
├── pom.xml                 # parent build (Java 21, Spring Boot 3.5)
├── platform-commons/       # minimal shared kernel: Money VO, EventEnvelope, UUIDv7
├── platform-outbox/        # transactional outbox: entity, appender, Kafka relay (auto-configured)
├── docker-compose.yml      # local infra only: Postgres, Redis, Kafka, MinIO, Jaeger, Prometheus, Grafana
├── docker-compose.full.yml # infra + all seven services, wired by container name
├── Dockerfile              # one parameterised image build for every service
├── build-images.ps1        # builds all seven images from the reactor output
├── infra/                  # scrape configs, alert rules, Grafana provisioning, k6 profile
└── <service>/              # one directory per service (added phase by phase)
```

Deployment manifests live outside this directory, in [`../deploy/`](../deploy):
`k8s/` (raw reference manifests) and `helm/` (the shared chart plus per-service values).

## Local development

```bash
docker compose up -d        # from platform/
mvn -f platform/pom.xml verify
```

Ports: Postgres 5433 · Redis 6380 · Kafka 9093 · MinIO 9000/9001 · Jaeger UI 16686 ·
Prometheus 9090 · Grafana 3000. (Offset from the legacy monolith's infra so both stacks
can run side by side during the strangler migration.)

**Windows + Docker Desktop note (Testcontainers):** Docker Desktop exposes only the
`dockerDesktopLinuxEngine` named pipe, and Docker Engine 29 dropped API versions < 1.44.
Both are configured machine-wide in `~/.testcontainers.properties`
(`docker.host=npipe:////./pipe/dockerDesktopLinuxEngine`) and `~/.docker-java.properties`
(`api.version=1.44`). CI on Linux needs neither.

Testcontainers must run on the **host** JDK. Running Maven inside a container with the
Docker socket mounted does not work here: Docker Desktop's mounted socket rejects
`/info`, so Testcontainers finds no daemon and silently skips every integration test.
A container build is fine for `-DskipTests package`; it is not fine for `verify`.

## Running the whole platform locally

```powershell
.\setup.ps1          # build -> start -> seed -> ready
.\smoke-test.ps1     # verify end to end
.\setup.ps1 -Down    # remove everything
```

`setup.ps1` is ordered by dependency, not convenience. The ledger starts first and its
chart of accounts is created **before** credit-service boots, because credit is
configured with the funding account's id — and the ledger mints its own UUIDv7 ids, so
that value cannot be a constant in `application.yml`. Setup discovers it and writes
`platform\.env`, which compose reads. Any other ordering yields a service that starts
happily and fails on its first real request.

`smoke-test.ps1` asserts observable outcomes across all eight services: money actually
moves, a replayed `Idempotency-Key` moves it exactly once, a loan schedule sums to its
principal, overpayment is refused, the journal balances, both drift gauges read zero
(not `-1`, which means "not checked yet"), Prometheus scrapes 8/8 targets, and the
outbox → Kafka → consumer loop has delivered.

Then: Grafana <http://localhost:3000> (admin/admin) → *FinTech Platform — Golden Signals*,
Prometheus <http://localhost:9090>, Jaeger <http://localhost:16686>.

Structure and layering conventions: [`../docs/STRUCTURE.md`](../docs/STRUCTURE.md).

Frontends: [`../web/README.md`](../web/README.md) — customer portal on :3001, admin portal
on :3002, both Next.js 15 against the gateway.

## Observability

Metrics are the contract between the design docs and the on-call. Two rules the code
enforces rather than documents:

- **Latency is recorded as histogram buckets, never per-instance percentiles.** Averaging
  three pods' p99 values is not the fleet p99, and every SLO here is a fleet-level
  statement. `payment_saga_duration`, `risk_assessment_latency`, and
  `http.server.requests` all publish buckets so `histogram_quantile()` over a `sum()`
  means something.
- **Unknown is not the same as zero.** `ledger_recon_drift_accounts` and
  `credit_schedule_drift_loans` both start at `-1` and keep their last value if a sweep
  fails, each paired with a last-success timestamp that proves freshness. A drift gauge
  that resets to 0 during a database outage would silence a page-severity alert at
  exactly the wrong moment.

`infra/prometheus/alerts.yml` holds 17 rules, each carrying a runbook annotation. Four are
`severity: page` — ledger drift, refresh-token reuse, credit schedule drift, and stale
interest accrual. Everything else degrades rather than pages.

Load profile: `infra/k6/payment-load.js`. Its thresholds are pass/fail gates taken from
the design docs, and its teardown re-runs reconciliation — throughput numbers are
worthless if the books stopped balancing while producing them.

## Platform security

Services run open on a private network by default so the stack is trivially runnable.
Flip the whole platform to authenticated mode with one variable:

```bash
export PLATFORM_SECURITY_ENABLED=true     # ledger + payment require bearer tokens
```

Then ledger and payment activate their OAuth2 resource-server chains, validating tokens
**locally against identity-service's JWKS** (`/.well-known/jwks.json`) — no shared secret
and no runtime dependency on identity for validation. payment-service obtains a
client-credentials token at startup, caches it until shortly before expiry, and attaches
it to every ledger call.

## Risk checking

Payment consults intelligence-service before the ledger pivot, on a 200 ms socket
budget with a circuit breaker and **no retries** (a retry inside that budget is a
fantasy). Enable it with:

```bash
export PAYMENT_RISK_ENABLED=true          # requires intelligence-service on :8086
```

When the risk engine is unavailable, *payment* — not intelligence — applies the policy:
payments at or below `payment.risk.fail-open-below-minor` proceed, larger ones fail
closed with `RISK_UNAVAILABLE`. That threshold is where the business states how much
money it will move blind in order to stay available.

## Service port map

| Service | Port | Status |
|---|---|---|
| api-gateway | 8080 | **✅ built** — design doc: `09-api-gateway.md`; 14 tests (real signed JWTs, routing, /internal lockout, CORS) |
| ledger-service | 8081 | **✅ built** — design doc: `01-ledger-service.md`; 31 tests incl. Testcontainers |
| payment-service | 8082 | **✅ built** — design doc: `02-payment-service.md`; 28 tests incl. saga failure-mode ITs |
| identity-service | 8083 | **✅ built** — design doc: `03-identity-service.md`; 35 tests (RFC vectors, rotation/reuse, MFA) |
| customer-service | 8084 | **✅ built** — design doc: `04-customer-service.md`; 23 tests (KYC lifecycle, pre-signed uploads, IDOR + RBAC) |
| credit-service | 8085 | **✅ built** — design doc: `07-credit-service.md`; 87 tests (amortisation invariants, saga park/recover, idempotent accrual) |
| intelligence-service | 8086 | **✅ built** — design doc: `05-intelligence-service.md`; 24 tests (rule table, async→sync loop, idempotent consumption) |
| notification-service | 8087 | **✅ built** — design doc: `08-notification-service.md`; 58 tests (quiet hours incl. DST, dedup constraint, retry vs reject) |

## Lending (credit-service)

Credit owns the *obligation*; the ledger owns the *balance*. Every disbursement,
repayment, and interest charge is a posting request — credit never touches a balance
directly, for the same reason payment does not.

Three properties are enforced rather than documented:

- **`Σ principal == principal`, exactly.** The amortisation calculator asserts it before
  returning a schedule and refuses to produce one that fails. Rounding residue lands in
  the final installment, never smeared, because a customer can accept one odd final
  payment but not a schedule whose numbers do not add up. A nightly check re-verifies it
  on every live loan — an invariant checked only at birth is not enforced.
- **Once-per-day accrual, guaranteed by `UNIQUE (line_id, accrual_date)`.** Two pods, a
  crash mid-run, a retried CronJob, a manual replay: all converge on one charge. The
  scheduler is never trusted for correctness.
- **Rates are integer basis points and money is minor units in a `long`.** An ArchUnit
  rule fails the build if `Double` or `Float` appears anywhere in the service.

Batch work runs as Kubernetes CronJobs against `/internal/batch/*`, with the pod-local
schedules disabled — otherwise scaling to three replicas would silently triple how often
interest is charged.

## Deployment

Every service ships from the **same** `Dockerfile` and the **same** Helm chart —
five near-identical charts would drift, and the drift would only be discovered in
production. Differences live in `deploy/helm/values/<service>.yaml`.

```bash
./deploy/helm/install.sh <git-sha>
```

The chart *requires* an explicit `image.tag`; there is no `latest` default. A rollback
has to be able to name an exact artifact, and two clusters agreeing on `latest` is a
coincidence rather than a guarantee.

CI (`.github/workflows/platform-ci.yml`) runs one reactor build and feeds its jars to
every later job, so the binary that was tested is the binary that ships: build+test →
tiered coverage gate → static analysis → dependency CVE scan → image build (×5) → Trivy
image scan → Helm lint + manifest validation → SHA-tagged push on `main` only.

Coverage floors are tiered by blast radius (ledger 85%, payment 80%, identity 75%,
customer/intelligence 70%) rather than one flat number. A single platform-wide gate gets
waived the first time it blocks a release, and the ledger deserves more scrutiny than a DTO.
