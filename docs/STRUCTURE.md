# Project Structure

Every service in `platform/` uses the **same** package layout. Learning one service
teaches you all of them, and a reviewer moving between services never has to re-orient.

## The layering

The platform is layered by technical responsibility — Controller, Service, Repository,
Model, DTO — arranged as ports and adapters so the dependency arrows all point inward.
Package-by-feature is deliberately **not** used: it scatters the same concern across a
dozen directories and makes "where do repositories live" a per-feature guess.

```
com.fintech.platform.<service>
│
├── adapter/                    OUTER RING — talks to the outside world
│   ├── in/                       things that call US
│   │   ├── rest/                   CONTROLLER layer + DTO layer
│   │   │   ├── XxxController.java      HTTP endpoints: validate, map, choose a status
│   │   │   ├── XxxDtos.java            DTO layer: request/response records only
│   │   │   └── XxxExceptionHandler.java RFC 7807 problem+json mapping
│   │   └── messaging/              Kafka consumers (idempotent, claim-gated)
│   │
│   └── out/                      things WE call
│       ├── persistence/            REPOSITORY layer
│       │   ├── XxxEntity.java          JPA entities — storage shape, never exposed
│       │   ├── XxxRepositories.java    Spring Data interfaces + CAS queries
│       │   └── XxxPersistenceAdapter.java  implements the outbound ports
│       ├── ledger/                 REST client to ledger-service (Resilience4j)
│       └── redis/                  cache adapters (always fail-open)
│
├── application/                 MIDDLE RING — orchestration, no framework leakage
│   ├── port/
│   │   ├── in/                     use-case interfaces + read models (Views)
│   │   └── out/                    outbound contracts the adapters implement
│   ├── service/                    SERVICE layer — the actual use cases
│   └── event/                      event payload records
│
├── domain/                      INNER RING — pure business rules, zero dependencies
│   ├── model/                      MODEL layer: entities, value objects, state machines
│   ├── service/                    domain services (calculators, policies)
│   └── exception/                  business-rule violations
│
└── config/                      Spring wiring: properties, security, beans
```

## Why this shape and not the other one

**Controllers are thin on purpose.** They validate, map, and pick a status code. Every
rule lives behind a use-case port, so the same logic is reachable from a Kafka consumer
or a batch job without pretending to be an HTTP request.

**The domain has no Spring, no JPA, no Jackson.** The amortisation calculator and the
ledger's entry validator are plain Java, so their tests run in milliseconds without a
container. This is enforced, not encouraged — see below.

**Entities never leave the repository layer.** Adapters map `XxxEntity` to a `XxxView`
record at the boundary. Returning the entity would let a controller mutate persistent
state by accident and would weld every consumer to the storage schema.

**Adapters depend on the application; the application never depends on adapters.** That
is what makes the ledger client swappable for WireMock in tests without touching a use
case.

## The rules are enforced by the build

Each service has a `HexagonalArchitectureTest` that fails the build on a violation:

| Rule | What it prevents |
|---|---|
| domain depends on no framework | business rules that need a Spring context to test |
| application never imports `adapter..` | the dependency arrow quietly reversing |
| `adapter.in.rest` never imports `adapter.out.persistence` | a controller reaching straight into the database |
| credit-service: no `Double`/`Float` anywhere | floating-point money |

These are written as plain JUnit tests calling `rule.check(classes)` rather than as
`@ArchTest` fields. The annotation-driven engine once silently ran **zero** rules here,
which a deliberately-failing canary exposed — a rule that cannot fail is worse than no
rule, because it reads as coverage.

## Repository layout

```
Mini_FIntech_Project/
├── platform/                   the microservices monorepo (Maven reactor)
│   ├── platform-commons/         shared kernel: Money, EventEnvelope, UUIDv7
│   ├── platform-outbox/          transactional outbox: appender, relay, DLQ
│   ├── ledger-service/     8081  double-entry books — the money authority
│   ├── payment-service/    8082  orchestrated payment saga
│   ├── identity-service/   8083  OAuth2, refresh rotation, MFA
│   ├── customer-service/   8084  profiles, KYC, document upload
│   ├── credit-service/     8085  loans, EMI schedules, accrual, cards
│   ├── intelligence-service/8086 risk rules + async feature store
│   ├── infra/                    prometheus, grafana, k6 profiles
│   ├── setup.ps1                 one-command bring-up (build → start → seed)
│   ├── smoke-test.ps1            end-to-end verification
│   └── build-images.ps1          image build for all six services
│
├── deploy/
│   ├── k8s/                      raw reference manifests (annotated)
│   └── helm/                     one parameterised chart + per-service values
│
├── docs/architecture/            23-point design doc per service, written BEFORE code
│   ├── 00-platform-architecture-review.md   the review that produced this design
│   └── NN-<service>.md
│
├── frontend/                   React SPA (legacy monolith UI)
└── src/                        legacy monolith, layered per the same principles
```

## Adding a service

1. Write `docs/architecture/NN-<service>.md` — all 23 sections, **before** any code.
   The gate exists because the expensive mistakes are design mistakes.
2. Copy the package skeleton above; add the module to `platform/pom.xml`.
3. Domain first, with tests. It should be fully testable before Spring is involved.
4. Ports, then application services, then adapters.
5. Add `HexagonalArchitectureTest` — the layering is not real until the build enforces it.
6. Wire deployment: `build-images.ps1`, `docker-compose.full.yml`, Prometheus scrape,
   alert rules, Helm values, K8s manifests, CI matrix, coverage floor.
