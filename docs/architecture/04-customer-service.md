# Customer Service — Design Document

**Status:** APPROVED FOR IMPLEMENTATION (Phase 4) · Port 8084 · DB `customer_db` +
object storage · Topic `fintech.kyc.v1`

> **Prerequisite refactor — the rule of three fires.** This is the third service needing
> a transactional outbox (ledger, payment, now customer). Phase 2 §23 recorded the
> duplication as deliberate debt with "rule of three" as the exit criterion, so this
> phase first extracts `platform-outbox` (entity, repository, appender, relay,
> auto-configuration) and migrates ledger and payment onto it. The existing 113 tests
> are the regression harness: the refactor is only accepted if they stay green with no
> behavioral edits. Doing this now — rather than writing the pattern a third time — is
> the point of recording debt with an exit criterion in the first place.

## 1–3. Responsibility & boundaries
Owns **who the customer is** and **whether they are allowed to bank**: profile data
(name, DOB, address, phone), the KYC lifecycle, and the identity documents backing it.
It cannot live in identity-service (credentials must keep the smallest possible attack
surface; KYC is a business workflow with reviewers, retries, and regulatory retention)
nor in payment (KYC gates account opening, not individual payments, and its data is the
platform's most sensitive PII — it deserves its own blast radius and its own database
encryption/retention posture).

## 4. Database design (`customer_db`)

**`customers`** — one row per banking customer.
| Column | Why |
|---|---|
| `id UUID PK` | Customer identity used by every other context (`owner_ref` in the ledger) |
| `user_id UUID UNIQUE` | Link to identity-service's subject claim; unique so one login maps to exactly one customer |
| `full_name`, `date_of_birth`, `phone`, `address_line`, `city`, `postal_code`, `country_code` | The KYC data set a regulator expects; `country_code` drives jurisdiction rules later |
| `kyc_status VARCHAR(20)` | State machine: NOT_STARTED → PENDING_REVIEW → VERIFIED / REJECTED |
| `kyc_rejection_reason VARCHAR(255)` | Told to the customer so resubmission is actionable |
| `kyc_decided_at`, `kyc_decided_by` | Audit: who approved this customer and when — the first question in any compliance review |
| `created_at`, `updated_at`, `version` | Optimistic locking; `updated_at` for review-queue ordering |

**`kyc_documents`** — metadata only; bytes live in object storage.
| Column | Why |
|---|---|
| `id UUID PK` | |
| `customer_id UUID FK` | Owner |
| `type VARCHAR(24)` | ID_PROOF / ADDRESS_PROOF / INCOME_PROOF — reviewers need the checklist |
| `storage_key VARCHAR(512) UNIQUE` | Object-storage key; **the DB never holds bytes** |
| `content_type`, `size_bytes` | Declared at request time, **re-read from storage on confirm** so a client cannot lie about what it uploaded |
| `status VARCHAR(20)` | PENDING_UPLOAD → UPLOADED; a pre-signed URL that is never used leaves a harmless orphan row that a sweeper can reap |
| `created_at`, `uploaded_at` | Audit + orphan detection |

**`outbox`** — now provided by the shared `platform-outbox` module (identical schema).

Indexes: `customers(user_id)` unique, `customers(kyc_status, updated_at)` (review
queue), `kyc_documents(customer_id)`.

## 5. API design
| Endpoint | Why it exists |
|---|---|
| `POST /v1/customers` | Creates the profile for the authenticated user (subject from JWT). Idempotent on `user_id`: a retry returns the existing customer rather than a duplicate |
| `GET /v1/customers/me` | Profile + KYC status for the portal |
| `POST /v1/customers/me/documents` | Returns a **pre-signed PUT URL** + documentId. The bytes go browser→storage directly: the service stays stateless, never buffers files, and its pods never become a bandwidth bottleneck |
| `POST /v1/customers/me/documents/{id}/confirm` | Client says "uploaded"; the service **verifies the object exists in storage and reads its real size** before marking UPLOADED. Trust storage, not the client |
| `POST /v1/customers/me/kyc/submit` | Moves NOT_STARTED/REJECTED → PENDING_REVIEW once required document types are present |
| `GET /v1/customers/me/documents` | Checklist state for the UI (never returns bytes — download is a separate pre-signed GET) |
| `GET /v1/customers/me/documents/{id}/download-url` | Short-lived pre-signed GET, owner-scoped |
| `POST /v1/customers/{id}/kyc/decision` (ADMIN) | The reviewer decision: VERIFIED or REJECTED + reason. Emits the event other contexts wait on |
| `GET /v1/customers?kycStatus=PENDING_REVIEW` (ADMIN) | The ops review queue — the admin portal's main screen |

## 6–7. Events & topics
Produces `fintech.kyc.v1` (+ `.dlq`), **key = customerId** (per-customer ordering:
VERIFIED must never overtake PENDING_REVIEW for the same customer):
`customer.registered.v1`, `customer.kyc_verified.v1`, `customer.kyc_rejected.v1`.

Asynchronous because verification **unblocks** downstream work rather than being part
of it: ledger account provisioning, welcome notifications, and analytics all react to
`kyc_verified` on their own schedule. A synchronous fan-out would make customer-service
fail whenever any consumer is down, for no user-visible benefit — the reviewer's click
must succeed even if notifications are unavailable.

Consumes: nothing in v1. (Auto-provisioning a ledger account on `kyc_verified` belongs
to whichever service owns account opening; wiring it here would make customer-service a
choreography participant, which the review rejected for money flows.)

## 8. Failure scenarios
| Scenario | Handling |
|---|---|
| Client requests upload URL, never uploads | Row stays PENDING_UPLOAD; sweeper reaps after TTL (documented debt: sweeper not in v1) |
| Client confirms an upload that isn't there | `HEAD` fails → 422 `UPLOAD_NOT_FOUND`; status unchanged |
| Client lies about size/content-type | Real values re-read from storage on confirm and overwrite the declared ones |
| KYC submit with missing document types | 422 listing what's missing — actionable, not a generic rejection |
| Duplicate profile creation (retry/race) | Unique `user_id` constraint → returns the existing customer (200) |
| Illegal KYC transition (e.g. decide on NOT_STARTED) | Domain state machine rejects → 409 |
| Object storage down | Upload-URL and confirm fail with 503; **profile and KYC state remain consistent** — no partial writes |
| Kafka down | Decision still commits; event sits in the outbox until the relay drains it |

## 9–10. Retries & idempotency
Storage operations retry twice on transport failure (the SDK's own retry policy, bounded
by short timeouts). Profile creation is idempotent on `user_id`. Document creation is
naturally idempotent per requested key. KYC decisions are CAS'd on the expected status,
so a double-click by a reviewer produces one decision and one event.

## 11–13. Scaling, caching, security
Stateless; the file path scales with object storage, not with pods — the entire reason
for pre-signed URLs. No Redis: profile reads are cheap indexed lookups and KYC status
changes must be read-your-writes (a stale cached "VERIFIED" is a compliance incident).
**Security:** every endpoint requires a bearer token; `me` endpoints derive the customer
from the JWT subject — never from a client-supplied id (the classic IDOR); admin
endpoints require `ROLE_ADMIN`; document access is owner-checked before a pre-signed URL
is minted; URLs are short-lived (15 min upload / 5 min download). PII is never logged —
logs carry `customer_id` only. Production adds bucket-level SSE-KMS and object-lock
retention (documented gap in dev MinIO).

## 14–17. Observability
Metrics: `kyc_submissions_total`, `kyc_decisions_total{decision}`,
`kyc_documents_uploaded_total{type}`, `kyc_pending_review` gauge (**alert if it grows
without decisions — that is an ops backlog, not a code failure, and the on-call needs to
know**), storage-call timer. Logs: `customer_id`, `document_id`, `kyc_status`, actor for
decisions. Readiness = DB; storage unavailability degrades uploads only and must not
fail readiness (profile reads keep working). Liveness = process.

## 18–22. Deploy, testing, DR
2+ replicas, PDB; bucket provisioned by the platform (created on startup in dev only).
**Unit:** KYC state-machine transition table; required-document-set rule; storage-key
derivation. **Integration (Testcontainers Postgres + Kafka + MinIO):** create profile
(and idempotent retry); request upload URL → **PUT the bytes to that URL with a plain
HTTP client** → confirm → verify size was re-read from storage; confirm-without-upload
rejected; submit blocked until the document set is complete; admin decision → event on
Kafka with the customer id as key; a customer cannot read another's documents (IDOR
regression test); non-admin decision attempt → 403. **DR:** PITR for the DB; object
storage versioned + replicated; KYC documents carry regulatory retention (7 years) that
outlives the customer record — deletion is a compliance workflow, not a DELETE.

## 23. Trade-offs
- **Pre-signed URLs over proxying uploads**: keeps pods stateless and cheap; costs a
  two-step client flow (request → PUT → confirm) and the orphan-row case.
- **Metadata in Postgres, bytes in object storage**: the standard split; storing bytes
  in the DB would wreck backup/restore times and PITR windows.
- **No Redis** (§12) — correctness over a negligible latency win.
- **Manual review over automated OCR** in v1: the OCR path belongs to
  intelligence-service (Phase 5), which will consume documents and *propose* decisions;
  a human (or rule) still commits them. Automating the approval itself is a regulatory
  decision, not an engineering one.
- **Sweeper for orphaned PENDING_UPLOAD rows deferred** — recorded as debt with a
  metric to make the backlog visible.
