# Service Design Document — TEMPLATE

> Every service gets one of these **before** its first line of code, per the platform
> review gate. Sections may be tables; none may be empty. "N/A" requires justification.

1. **Business responsibility** — one paragraph, business language.
2. **Why this service exists** — the independent scaling/consistency/team reason.
3. **Why this cannot belong to another service** — the coupling argument.
4. **Database design** — every table, every column, why each column exists; indexes and why.
5. **API design** — every endpoint, why it exists, request/response, error contract.
6. **Event design** — events produced/consumed, envelope, payload versioning.
7. **Kafka topics** — names, partition keys (and the ordering argument), retention, DLQ.
8. **Failure scenarios** — enumerated, each with detection + handling + blast radius.
9. **Retry strategy** — what retries, backoff, max attempts, what must never retry.
10. **Idempotency strategy** — keys, storage (fast path vs source of truth), scope, TTL.
11. **Scaling strategy** — statelessness, partition/lock hotspots, projected bottleneck.
12. **Caching strategy** — what Redis holds, why Redis is required, invalidation, loss tolerance.
13. **Security strategy** — authn/z per endpoint, data classification, secrets.
14. **Logging strategy** — structured fields, what is never logged (PII/secrets).
15. **Monitoring strategy** — dashboards, alerts, runbooks.
16. **Metrics** — RED + domain metrics with names and labels.
17. **Health checks** — readiness vs liveness semantics (liveness never checks downstreams).
18. **Deployment strategy** — replicas, resources, PDB, rollout, migration ordering.
19. **Unit testing strategy** — domain coverage target, what is mocked.
20. **Integration testing strategy** — Testcontainers scope, contract tests.
21. **Load testing strategy** — k6 profile, thresholds (pass/fail), hotspot hypothesis.
22. **Disaster recovery** — backup/restore, RPO/RTO, event replay/rebuild procedure.
23. **Trade-offs** — what was rejected and why; known debt with exit criteria.
