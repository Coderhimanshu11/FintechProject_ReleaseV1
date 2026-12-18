# API Gateway — Design Document

**Status:** APPROVED FOR IMPLEMENTATION (Phase 9) · Port 8080 · **No database** ·
Spring Cloud Gateway (reactive)

---

## 1. Business responsibility
The single front door. Every browser and mobile request enters here, is authenticated,
rate-limited, and routed to exactly one service. It owns the *public* API surface so the
seven internal services can keep their own contracts, ports, and release cadence.

## 2. Why this service exists
Three things must happen once, consistently, for every request, and cannot be trusted to
seven independent teams: **authentication at the edge**, **rate limiting across the whole
tenant**, and **a stable public URL space** decoupled from internal topology. Without it,
moving an endpoint between services is a client-visible breaking change.

It is also the only component that can rate-limit *by principal across services* — a
per-service limiter cannot see that one user is hammering four services at once.

## 3. Why it cannot belong to another service
- **Not an ingress-controller config.** Rate limiting needs a shared counter store and
  principal-awareness; JWT introspection needs JWKS caching and clock-skew handling.
  Expressing that in annotations produces a configuration nobody can test.
- **Not merged into any business service.** Whichever service hosted it would become a
  dependency of every other, inverting the whole decomposition.

## 4. Database design
**None, deliberately.** The gateway is stateless: no database, no migrations, no
persistence unit. Its only state is a Redis rate-limit counter it can lose without
correctness impact. A stateful gateway is a gateway that has to be drained on deploy.

## 5. API design
The gateway defines no endpoints of its own beyond health. It routes:

| Public path | Target | Notes |
|---|---|---|
| `/api/v1/auth/**`, `/api/v1/mfa/**` | identity:8083 | **Unauthenticated** — this is where tokens come from |
| `/api/v1/.well-known/**` | identity:8083 | JWKS, public |
| `/api/v1/payments/**` | payment:8082 | authenticated |
| `/api/v1/accounts/**`, `/api/v1/recon/**` | ledger:8081 | authenticated; recon additionally requires an ops role *at the service* |
| `/api/v1/customers/**`, `/api/v1/kyc/**` | customer:8084 | authenticated |
| `/api/v1/loan-applications/**`, `/api/v1/loans/**`, `/api/v1/credit-lines/**`, `/api/v1/cards/**` | credit:8085 | authenticated |
| `/api/v1/risk/**` | intelligence:8086 | authenticated |
| `/api/v1/notifications/**`, `/api/v1/preferences/**` | notification:8087 | authenticated |
| `/ws/**` | notification:8087 | WebSocket upgrade passthrough |

`/internal/**` is **never routed**. Batch triggers and service-to-service endpoints are
reachable only inside the cluster; exposing them at the edge would put a
`POST /internal/batch/accrual` one firewall rule away from the internet.

Errors are RFC 7807 `application/problem+json`, matching the services behind it, so a
client parses one error shape regardless of where the failure occurred.

## 6. Event design
Produces and consumes nothing. A gateway that publishes domain events has business logic
in it, which is the failure mode this document is most concerned with preventing.

## 7. Kafka topics
N/A — justified above.

## 8. Failure scenarios
| # | Scenario | Detection | Handling | Blast radius |
|---|---|---|---|---|
| F1 | A downstream service is down | Connection refused / 5xx | Per-route circuit breaker returns 503 problem+json fast; other routes unaffected | One product area |
| F2 | A downstream service is slow | Response timeout | Per-route timeout, shorter than the client's; the request fails rather than holding a connection | One route |
| F3 | Redis (rate limiter) is down | Lettuce error | **Fail open** — requests are served unlimited rather than refused. Losing rate limiting is a cost and abuse problem; refusing all traffic is an outage | Degraded protection |
| F4 | identity-service is down | JWKS fetch fails | Cached JWKS keeps validating tokens; only *new* key rotations are affected. Login is unavailable, existing sessions are not | Login only |
| F5 | Token with a forged signature | Signature check | 401 before any routing | None |
| F6 | Expired token | `exp` check with bounded skew | 401 with a distinguishable code so clients refresh rather than logging the user out | None |
| F7 | Gateway itself dies | Probe failure | ≥3 replicas behind a PDB; it is the SPOF that most needs redundancy | Total, hence the replica count |
| F8 | One client floods the platform | Rate-limit counters | Per-principal token bucket; anonymous traffic keyed by IP | Contained |

## 9. Retry strategy
**The gateway does not retry.** It cannot know whether a request was idempotent, and
retrying a `POST /payments` that timed out is precisely how a customer gets charged
twice. Retries belong to clients holding an `Idempotency-Key`, and to service-to-service
callers that own the semantics. Only `GET` on the JWKS route retries, because it is
provably safe.

## 10. Idempotency strategy
None of its own — it is a pass-through. It **must** forward `Idempotency-Key` unchanged;
stripping or rewriting that header would silently break every write path behind it.

## 11. Scaling strategy
Stateless, horizontally scaled, HPA on CPU. Reactive (WebFlux) rather than servlet: the
workload is almost entirely waiting on downstream IO, and a thread-per-request model
would need a very large pool to do nothing. Projected bottleneck: TLS termination and
JSON pass-through bandwidth, not CPU logic.

## 12. Caching strategy
Redis holds only rate-limit counters. The JWKS is cached in-process with a bounded TTL.
No response caching: cached financial data served to the wrong principal is the worst bug
this component could have, and the safest way to never have it is to never cache.

## 13. Security strategy
- **Authenticate at the edge, authorise in the service.** The gateway proves *who* the
  caller is; it does not decide *what* they may do. Fine-grained checks stay in each
  service so a bug or bypass at the edge does not become platform-wide authorisation
  failure. Defence in depth, and it is why services keep their own `@PreAuthorize`.
- **Services never trust a gateway header.** No `X-User-Id` injection: the JWT is
  forwarded intact and re-validated locally against JWKS. A trusted header is a forgeable
  header the moment anything else can reach the service.
- TLS terminates at the ingress; the gateway speaks HTTP inside the mesh.
- CORS allow-list is explicit, never `*`, and never with credentials.
- Security headers (HSTS, X-Content-Type-Options, Referrer-Policy, frame-ancestors) are
  added here so all seven services inherit them.

## 14. Logging strategy
Structured ECS JSON. Always: method, path template (never the raw path — it contains
ids), status, duration, route id, principal subject, `traceId`. **Never:** request or
response bodies, `Authorization` headers, cookies, or query strings, which routinely
carry tokens.

## 15. Monitoring strategy
| Alert | Severity | Why |
|---|---|---|
| `GatewayDown` (replicas < 2) | **page** | It is the front door; below two replicas one node drain takes the platform offline |
| `GatewayErrorRate5xx > 2%` | warning | Aggregate health signal across every product area |
| `GatewayRouteCircuitOpen` | warning | Names the failing downstream directly |
| `GatewayLatencyP99 > 1s` | warning | Edge latency is what customers actually experience |
| `RateLimiterDegraded` (Redis unreachable) | warning | Fail-open is intentional but must not be silent |

## 16. Metrics
`http.server.requests` with histogram buckets (fleet quantiles). Gateway-specific:
`gateway_requests_total{route,status}`, `gateway_route_latency` (histogram, per route),
`gateway_rate_limited_total{principal_type}`,
`gateway_auth_failures_total{reason}` (expired / invalid-signature / missing),
`gateway_rate_limiter_degraded` (gauge, 1 when failing open).

## 17. Health checks
- **Liveness** — process only. It must never check downstreams: a single failing service
  restarting every gateway pod converts one product outage into a total one. This is the
  most important instance of that rule on the platform.
- **Readiness** — process and Redis-optional. Not ready before the route table loads.
- **Startup** — short; there are no migrations.

## 18. Deployment strategy
**≥3 replicas** (more than any other service — it is the SPOF), `requests 500m/512Mi`,
`limits —/1Gi`, PDB `minAvailable: 2`, rolling `maxUnavailable: 0`, HPA 3→20 on CPU 60%.
Deployed *after* the services it routes to, so a new route never 503s on first traffic.

## 19. Unit testing strategy
Route predicates and filter ordering, tested without a network: that
`/api/v1/payments/x` resolves to the payment route, that `/internal/**` resolves to
nothing, and that the strip-prefix rewrite produces the exact downstream path. Ordering
matters because an auth filter that runs after routing is not an auth filter.

## 20. Integration testing strategy
WireMock as every downstream. Covered: unauthenticated route reachable without a token,
protected route 401 without one, valid token routed with the `Authorization` header
intact, `Idempotency-Key` forwarded unchanged, `/internal/**` returning 404, downstream
5xx surfacing as problem+json, rate limit returning 429 with `Retry-After`, and CORS
preflight.

## 21. Load testing strategy
k6: 2 000 rps mixed read/write for 10 minutes. Thresholds: added p99 latency < 30 ms over
direct-to-service, error rate < 0.1%, zero requests routed to the wrong service.
Hotspot hypothesis: JWT signature verification per request — mitigated by JWKS caching
and, if it becomes real, a short-lived parsed-token cache keyed by signature.

## 22. Disaster recovery
Nothing to restore — no state. RTO is a pod restart. The route table is in Git; a bad
route ships and rolls back like any other deployment. This is the payoff for keeping it
stateless.

## 23. Trade-offs
- **Rejected: authorisation at the gateway.** Centralising authz sounds appealing and
  creates a single bypass point with platform-wide blast radius. Authenticate at the
  edge, authorise at the service.
- **Rejected: request aggregation / BFF logic.** The moment the gateway joins two
  services' responses it owns business rules, gains a release cadence tied to both, and
  becomes the thing everybody is afraid to deploy. Aggregation belongs in a BFF that is
  explicitly *not* the security boundary.
- **Rejected: retries.** See §9 — a retried `POST /payments` is a double charge.
- **Rejected: `X-User-Id` header injection.** Convenient, and it makes every service
  trust a header it cannot verify.
- **Fail-open rate limiting** is a deliberate availability-over-protection choice, made
  explicit because the opposite default is equally defensible for a different product.
- **Known debt:** no per-tenant quota tiers, only a global per-principal limit. Exit
  criteria: the first customer contract that specifies a rate.
