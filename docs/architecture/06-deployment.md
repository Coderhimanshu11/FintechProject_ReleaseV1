# Deployment & Delivery — Design Document

**Status:** APPROVED FOR IMPLEMENTATION (Phase 7)
**Scope:** container build, local full-stack compose, Kubernetes manifests, Helm chart,
CI/CD gates, alert rules, dashboards, load profile.

## 1. Build strategy: build once, package many

Each service does **not** run Maven inside its Dockerfile. CI runs `mvn verify` once for
the whole reactor, then six image builds copy the jars that run produced.

| | Maven-in-Dockerfile | **Build once, package many (chosen)** |
|---|---|---|
| Dependency downloads | 6× | 1× |
| Image ↔ tests relationship | Images built from a *different* compilation than the one tested | The exact artifact that passed the suite is what ships |
| Build time | Minutes per service | Seconds per service |
| Cost | 6× compute on every pipeline | One reactor build |

The second row is the real argument: if the image is compiled separately from the test
run, "the tests passed" is a statement about a different binary than the one deployed.

## 2. Image design
- **Base:** `eclipse-temurin:21-jre-alpine` — JRE not JDK (no compiler in production),
  Alpine for size. Distroless is the documented hardening step; it costs shell access
  during incidents, which is a real trade for a portfolio platform.
- **Layered jars:** Spring Boot's `tools` jarmode splits dependencies from application
  classes so a code change re-pushes kilobytes, not ~60 MB. Dependencies change rarely;
  application code changes every commit — the layer order encodes exactly that.
- **Non-root** (`uid 10001`), **read-only root filesystem**, dropped capabilities,
  `no-new-privileges`. A JVM needs no write access outside `/tmp`.
- **`MaxRAMPercentage=75`** rather than a fixed `-Xmx`: the same image must behave
  correctly under any container memory limit.
- **No secrets, no config baked in.** One image per service; environment decides
  everything (12-factor). The image that runs in staging is bit-identical to production.

## 3. Kubernetes topology

Per service: `Deployment` (2 replicas), `Service`, `HorizontalPodAutoscaler`,
`PodDisruptionBudget`, `ServiceMonitor`. Platform-wide: `Namespace`, `ConfigMap` for
shared endpoints, `Secret` for credentials, `NetworkPolicy` default-deny.

**Probes — the distinction that keeps outages small:**
| Probe | Checks | Why |
|---|---|---|
| `startupProbe` | HTTP `/actuator/health/readiness`, generous budget | A JVM + Flyway migration is slow to boot; without this the liveness probe kills the pod mid-migration and the deploy never converges |
| `readinessProbe` | `/actuator/health/readiness` | Only removes the pod from the Service |
| `livenessProbe` | `/actuator/health/liveness` — **process only** | If liveness checked downstreams, one database blip would restart every pod platform-wide, turning a partial outage into a total one plus a thundering herd |

Spring Boot's `livenessState`/`readinessState` groups give exactly this split, so the
health endpoints are configured to expose them separately.

**Rollout:** `maxUnavailable: 0, maxSurge: 1` — never fewer than the current replica
count during a deploy. **PDB** `minAvailable: 1` so a node drain cannot take a whole
service down. **Anti-affinity** spreads replicas across nodes; `preferred` rather than
`required` so a single-node dev cluster still schedules.

**Migrations:** Flyway runs at service startup. With `maxUnavailable: 0` two versions
run concurrently during a rollout, so **every migration must be backward-compatible one
release back** (expand/contract). This is a constraint on how migrations are written,
not something the platform can enforce for you — hence it being stated here.

## 4. Configuration & secrets
`ConfigMap` holds non-secret wiring (broker list, service URLs, JWKS URI). `Secret`
holds DB passwords, the signing key, MinIO and Anthropic credentials. **No secret is in
git**; the committed manifest carries placeholders and the real values come from
`kubectl create secret` (dev) or External Secrets Operator → cloud secret manager
(production, documented). Every service reads them as environment variables that
override `application.yml`, so no image rebuild is needed to change any of them.

## 5. CI/CD gates
```
build+test (reactor, Testcontainers)  →  coverage gate
       ↓                                      ↓
static analysis (SpotBugs/PMD)        dependency CVE scan
       ↓                                      ↓
        image build (6×)  →  Trivy image scan  →  Helm lint + manifest validation
                                    ↓
                          push (main only, digest-pinned)
```
Tiered coverage (review F13): money-path modules held higher than the rest, because a
flat 90% gate across everything gets ignored or gamed, and the ledger deserves more
scrutiny than a DTO. Image tags are the **git SHA**, never `latest` — a rollback must
name an exact artifact.

## 6. Observability as code
Prometheus alert rules and Grafana dashboards live in the repo and deploy with the
platform. Alerts encode the SLOs from the service docs: ledger recon drift (**page
immediately — money is wrong**), outbox backlog, saga parking, risk p99, consumer lag,
token-reuse detection. Dashboards are RED per service plus the platform-specific panels
(saga states, outbox, features).

## 7. Load profile
k6 drives the payment path — the only path where latency, correctness and money meet —
with pass/fail thresholds rather than a report to eyeball: p95 < 500 ms, p99 < 1 s,
error rate < 1%, and **zero 5xx**. A load test without thresholds is a screenshot, not
a gate.

## 8. Trade-offs
- **One generic Helm chart parameterised per service** over six bespoke charts: the
  services are deliberately shaped identically (same probes, same metrics, same config
  pattern), so six copies would be six places to fix every future change.
- **Raw manifests kept alongside Helm**: they are the readable, reviewable reference and
  what `kubectl --dry-run` validates in CI; Helm is what actually deploys.
- **Alpine over distroless** (§2) — revisit when incident tooling is settled.
- **Flyway-at-startup over migration Jobs**: simpler and safe under expand/contract; a
  Job becomes the right answer once migrations get long enough to time out a probe.
