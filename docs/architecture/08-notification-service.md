# Notification Service — Design Document

**Status:** APPROVED FOR IMPLEMENTATION (Phase 6) · Port 8087 · DB `notif_db` ·
Consumes every domain topic · Produces `fintech.notification.events.v1`

---

## 1. Business responsibility
Turns domain events into messages a human actually receives — email, SMS, push, and
in-app/WebSocket — and records what was sent, to whom, when, and whether it arrived.
It owns delivery, preferences, and the audit trail of both.

## 2. Why this service exists
Notification is the only place on the platform where **at-least-once delivery becomes
user-visible harm**. A duplicated ledger event is invisible; a duplicated "your account
was debited $5,000" text at 3 a.m. is a support call and a trust problem. Concentrating
delivery here means the deduplication, quiet-hours, and preference logic is written once
and is auditable in one place.

It also isolates the platform's flakiest dependencies. Email and SMS providers fail,
throttle, and go down; that turbulence must not live inside a service on the money path.

## 3. Why it cannot belong to another service
- **Not inside each producing service.** Then every service grows an SMTP client, a
  Twilio key, a template engine, and its own opinion about quiet hours — and a customer
  who opts out of marketing has to be opted out in six places. Preference enforcement
  that is not centralised is preference enforcement that does not exist.
- **Not inside api-gateway.** The gateway is request-scoped and stateless; notification
  is event-driven with a durable outbox and retry state measured in hours.
- **Not merged with customer-service.** Customer owns *who the person is*; notification
  owns *what we sent them*. Different write rates by two orders of magnitude, and
  notification's table is append-heavy log data that would distort customer's tuning.

## 4. Database design (`notif_db`, Flyway-managed)

**`notifications`** — one row per intended message.
| Column | Why |
|---|---|
| `id UUID PK` | UUIDv7 |
| `event_id UUID` | The source domain event; part of the dedup key |
| `recipient_id UUID` | Customer reference — never a name |
| `channel VARCHAR(16)` | EMAIL / SMS / PUSH / IN_APP |
| `category VARCHAR(24)` | **TRANSACTIONAL / SECURITY / MARKETING.** Drives suppression: marketing is opt-out-able, security notices are not (§13) |
| `template_key VARCHAR(64)`, `template_version INT` | Which template rendered it; the version is stored so a re-render years later reproduces what the customer actually saw |
| `status VARCHAR(16)` | PENDING → SENT → DELIVERED / FAILED / SUPPRESSED |
| `attempts INT`, `next_attempt_at TIMESTAMPTZ` | Backoff state; the retry scheduler's index |
| `provider_message_id VARCHAR(128)` | For reconciling delivery receipts |
| `failure_reason VARCHAR(255)` | |
| `rendered_subject VARCHAR(255)` | Stored for audit |
| `body_hash VARCHAR(64)` | **A hash, not the body.** The body is PII; the hash proves what was sent without retaining it (§13, §14) |
| `created_at / updated_at / sent_at TIMESTAMPTZ` | |
| `UNIQUE (event_id, channel, recipient_id)` | **The anti-duplicate guarantee.** Kafka redelivery, a retried consumer, two pods — all converge on one message per event per channel per person |

Index `(status, next_attempt_at)` — the retry sweep's only access path.

**`preferences`** — per customer, per channel, per category.
| Column | Why |
|---|---|
| `customer_id UUID`, `channel VARCHAR(16)`, `category VARCHAR(24)` | Composite PK |
| `enabled BOOLEAN` | |
| `quiet_hours_start / quiet_hours_end SMALLINT` | Local-hour window; NULL means none |
| `timezone VARCHAR(64)` | Quiet hours are meaningless without it |

**`templates`** — versioned, immutable rows.
| Column | Why |
|---|---|
| `template_key VARCHAR(64)`, `version INT` | Composite PK; a template is never edited in place, only superseded — otherwise the audit trail lies about what was sent |
| `channel VARCHAR(16)`, `subject VARCHAR(255)`, `body TEXT`, `locale VARCHAR(8)` | |
| `active BOOLEAN` | Exactly one active version per (key, channel, locale) |

**`processed_events`** — the effectively-once claim table, as in every consumer here.

**`outbox`** — shape dictated by `platform-outbox`; publishes `NotificationSent` /
`NotificationFailed` so ops dashboards and the customer portal can react.

## 5. API design
Notification is primarily a **consumer**; its HTTP surface is deliberately small.
| Endpoint | Why | Errors |
|---|---|---|
| `GET /v1/notifications?recipientId=` | The in-app inbox | 403 (IDOR guard: id comes from the token) |
| `POST /v1/notifications/{id}/read` | Mark read | 404, 409 |
| `GET /v1/preferences` / `PUT /v1/preferences` | Customer-managed opt-outs | 422 on attempts to disable SECURITY |
| `POST /v1/notifications/{id}/redrive` | Ops: retry one failed message. Role `SUPPORT` | 409 if not FAILED |
| `POST /internal/dlq/redrive` | Ops: replay the DLQ. `SCOPE_notification.admin` | |
| `WS /ws/notifications` | Real-time in-app push | 401 |

There is **no** "send me a notification" endpoint. Notifications are consequences of
domain events, not requests. An HTTP send endpoint would become the platform's
best-known way to bypass preferences and rate limits.

## 6. Event design
**Consumed:** `fintech.payment.events.v1` (completed, failed), `fintech.credit.events.v1`
(approved, rejected, disbursed, installment.due, overdue), `fintech.identity.events.v1`
(login from new device, token reuse, MFA enrolled), `fintech.customer.events.v1`
(KYC approved/rejected).

**Produced:** `NotificationSent`, `NotificationFailed`, `NotificationSuppressed` — the
last one matters because "we deliberately did not tell the customer" is an auditable
decision, not an absence of a record.

An unknown event type is ignored, not dead-lettered: this service subscribes to topics
that will keep growing new types, and dead-lettering everything unrecognised would page
the on-call every time another team ships a feature.

## 7. Kafka topics
| Topic | Key | Ordering argument | Retention |
|---|---|---|---|
| consumed topics | producer's aggregate id | Per-aggregate order is what matters: "disbursed" must precede "installment due" for the same loan | producer-owned |
| `fintech.notification.events.v1` | `recipientId` | Per-recipient ordering keeps a customer's own timeline coherent | 7 days |
| `<topic>.dlq` | same | Poison messages park rather than blocking a partition | 30 days |

Consumer groups are **per source topic**, so a poison message in credit events cannot
stall payment notifications.

## 8. Failure scenarios
| # | Scenario | Detection | Handling | Blast radius |
|---|---|---|---|---|
| F1 | Email provider down | 5xx / timeout | Retry with exponential backoff behind a circuit breaker; after max attempts → FAILED + alert | Delayed messages, no loss |
| F2 | Provider accepted then silently dropped | Delivery receipt never arrives | `SENT` ages into a staleness alert; receipts reconcile status | Visibility only |
| F3 | Kafka redelivery | — | `UNIQUE (event_id, channel, recipient_id)` — the second insert loses | None |
| F4 | Two pods consume the same message | — | Same constraint, plus the `processed_events` claim | None |
| F5 | Send succeeded, status write crashed | Row stuck PENDING with a provider id | Provider id is written **before** dispatch, so recovery can query the provider rather than blind-resend (§10) | One message |
| F6 | Template references a missing field | Render throws | Fail the single notification, never the batch; alert on render failures | One message |
| F7 | Notification storm (batch job emits 1M events) | Rate limiter + queue depth | Per-recipient rate cap; excess collapses into a digest | Cost, not correctness |
| F8 | Customer deleted mid-flight | FK/lookup miss | Suppress and record SUPPRESSED | One message |
| F9 | WebSocket client disconnects | — | In-app notifications persist in the DB; WebSocket is a delivery optimisation, never the system of record | None |

## 9. Retry strategy
Per-notification, not per-batch: **6 attempts** separated by 1 m, 5 m, 15 m, 1 h, 6 h
(five waits between six tries, ≈7.5 h of coverage) — long tails,
because a provider outage lasting an hour should not exhaust retries in ninety seconds.
**Never retried:** a 4xx from the provider (invalid address, hard bounce) — that is an
answer. A hard bounce disables the channel for that recipient and raises a support signal.

## 10. Idempotency strategy
1. **Consume** — `processed_events` claim on `eventId`, first delivery wins.
2. **Persist** — `UNIQUE (event_id, channel, recipient_id)`; the row *is* the intent, and
   creating it is the idempotent step.
3. **Dispatch** — the provider message id is written **before** the send call is made, so
   a crash between send and status update leaves evidence to reconcile against rather
   than an unanswerable "did it go out?". Providers that support an idempotency key get
   `notification-{id}`.

Layer 2 is what stops duplicate messages. Layers 1 and 3 make it cheap and recoverable.

## 11. Scaling strategy
Stateless pods; scale by Kafka partition count. WebSocket sessions are the one stateful
element — held in Redis (session id → pod) so any pod can publish to any connected
client, and a pod restart drops connections rather than messages, because the DB is the
system of record. Projected bottleneck: provider API rate limits, not this service.

## 12. Caching strategy
**Not yet implemented — the service currently has no cache and no Redis dependency.**
That is deliberate: nothing here is hot enough yet to need one, and an unused cache
client is a health-check dependency that can fail readiness without buying anything.

When it is needed, Redis will hold: a rendered-template cache (templates are immutable
per version, so the cache can never go stale — invalidation is a non-problem by
construction), per-recipient rate counters, and the WebSocket session registry. Total
Redis loss would cost render CPU and rate-limit accuracy; it must never be able to cause
a duplicate or a lost message. Exit criteria: template rendering appearing in a CPU
profile, or WebSocket fan-out crossing more than one pod.

## 13. Security strategy
| Endpoint class | Authn | Authz |
|---|---|---|
| Inbox / preferences | Bearer JWT | `recipientId` comes from the token, never the query string |
| Redrive | Bearer JWT | Role `SUPPORT` |
| DLQ replay | client_credentials | `SCOPE_notification.admin` |
| WebSocket | Bearer JWT on connect | Subscription scoped to the token's subject |

**SECURITY-category notifications cannot be disabled.** A customer must not be able to
opt out of "your password was changed" or "refresh token reuse detected" — an attacker
who steals a session would otherwise silence the alarm as their first move. `PUT
/v1/preferences` returns 422 on any attempt.

Provider credentials come from the environment. Message bodies contain PII by nature,
which is why only a hash is retained.

## 14. Logging strategy
Structured ECS JSON with `traceId`. Always logged: `notificationId`, `eventId`,
`recipientId`, `channel`, `category`, `templateKey`, status transitions, provider error
codes. **Never logged:** the rendered body, subject line contents, email address, phone
number, or device token. The single highest-risk log line in this platform is a
well-meaning `log.debug("sending {}", message)` — it is called out here so a reviewer
knows to reject it.

## 15. Monitoring strategy
| Alert | Severity | Why |
|---|---|---|
| `SecurityNotificationFailing` | **page** | A fraud or credential alert that never arrived is a security control that silently stopped working |
| `NotificationDeliveryFailureRate > 5%` | warning | Provider degradation |
| `NotificationBacklogGrowing` | warning | Consumers cannot keep up |
| `NotificationStuckSending` (SENT with no receipt > 1 h) | warning | F2 |
| `DlqNotEmpty` | warning | Poison messages need a human |
| `TemplateRenderFailures` | warning | A template shipped referencing a field the event does not carry |

## 16. Metrics
RED via `http.server.requests` (histogram buckets). Domain:
`notification_enqueued_total{channel,category}`, `notification_sent_total{channel}`,
`notification_failed_total{channel,reason}`, `notification_suppressed_total{reason}`,
`notification_duplicate_total`, `notification_delivery_latency` (histogram),
`notification_pending_current`, `notification_dlq_depth`,
`notification_websocket_sessions`, `template_render_failures_total{template}`.

## 17. Health checks
- **Liveness** — process only. Never checks Kafka or the email provider: a provider
  outage restarting every pod converts a degraded feature into a total one.
- **Readiness** — Postgres reachable and migrations complete. Kafka is *not* in
  readiness; the service is correct while catching up.
- **Startup** — generous, so slow migrations never trip liveness.

## 18. Deployment strategy
2 replicas (scale with partitions), `requests 250m/512Mi`, `limits —/1Gi`, PDB
`minAvailable: 1`, rolling update `maxUnavailable: 0`. The retry sweep runs pod-local at
a short interval — unlike credit's accrual it is naturally idempotent per row via
`next_attempt_at`, so duplicate pods contend but cannot double-send.

## 19. Unit testing strategy
Domain ≥ 90%. Covered: suppression rules (marketing opt-out honoured, security opt-out
refused), quiet-hours windows including the midnight-crossing case and DST, backoff
schedule, template rendering with missing/extra fields. `Clock` injected everywhere —
quiet hours are pure time arithmetic and must be testable at 3 a.m. without waiting.

## 20. Integration testing strategy
Testcontainers (Postgres + Kafka + Redis), WireMock as the provider. Covered: event →
notification → send, redelivery producing exactly one message, provider 5xx → retry →
success, provider 4xx → immediate FAILED with no retry, DLQ redrive, preference
suppression, WebSocket push to a connected client.

## 21. Load testing strategy
k6: 5 000 events/min sustained for 10 minutes. Thresholds: p99 event→sent < 30 s,
duplicate rate **exactly 0**, zero lost messages (events in = notifications out +
suppressed). Hotspot hypothesis: the unique-constraint insert under a partition-key skew
where one recipient receives a disproportionate share.

## 22. Disaster recovery
Postgres PITR, RPO 5 min / RTO 30 min. Notifications are reconstructible: replaying the
source topics regenerates the intent rows, and the unique constraint makes the replay
safe — already-sent messages are not sent twice. This is the payoff for making the
constraint the dedup mechanism rather than application logic.

## 23. Trade-offs
- **Rejected: a synchronous "send notification" API.** It would immediately become the
  way to bypass preferences, quiet hours, and rate limits, and it would put a flaky
  provider on a caller's latency path.
- **Rejected: storing message bodies.** Auditors need proof of *what* was sent; a hash
  plus the versioned template provides it without turning this database into the
  platform's largest PII store.
- **Rejected: one consumer group for all topics.** A poison credit event would stall
  payment notifications. Per-topic groups cost a little more and fail independently.
- **WebSocket is an optimisation, never the record.** The DB is authoritative; a customer
  with a closed browser has lost nothing.
- **Known debt:** no digest/batching for storms (F7 caps rate but does not collapse).
  Exit criteria: before any bulk marketing campaign — transactional volume does not need
  it, marketing volume absolutely does.
- **Known debt:** delivery receipts are modelled but only the email provider reports
  them. Exit criteria: when SMS moves off the stub provider.
- **Known gap — payment events produce no notification.** `payment.completed` carries
  `sourceAccountId` and `destinationAccountId` but no `customerId`, and notification has
  no account→customer mapping, so the recipient cannot be resolved and the event is
  skipped. Credit and customer events work because they carry `customerId` directly.
  The fix belongs in payment-service (add `customerId` to the event payload — an additive,
  non-breaking change) rather than here: giving notification a synchronous lookup would
  put another service's availability on the delivery path, and giving it a second local
  projection duplicates data that the producer already has. Until then, payment
  notifications are silently absent, which is exactly the kind of gap the
  `notification_enqueued_total` panel is meant to expose.
- **Metric naming:** counters must not contain `_created`. The Prometheus client treats
  it as a reserved OpenMetrics suffix and silently rewrites `notification_created_total`
  to `notification_total`, so every dashboard and alert querying the declared name shows
  nothing. The counter is `notification_enqueued_total` for that reason.
