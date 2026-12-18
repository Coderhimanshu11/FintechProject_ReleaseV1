# Identity Service — Design Document

**Status:** APPROVED FOR IMPLEMENTATION (Phase 3a) · Port 8083 · DB `identity_db` ·
Gateway hardening follows as Phase 3b.

## 1–3. Responsibility & boundaries
Authentication and token issuance for humans (login, MFA, refresh) and services
(client credentials): the only writer of credentials and the only signer of tokens.
It cannot live in another service: key custody and credential storage must have the
platform's smallest attack surface, and every other service must stay **stateless**
about auth (local JWT validation via JWKS — identity downtime never blocks reads).

## 4. Database design (`identity_db`)
**`users`** — `id UUID PK` (subject claim); `username`/`email` UNIQUE (login + contact,
citext-style lower-cased at the edge); `password_hash VARCHAR(100)` (BCrypt, cost 10 —
never reversible); `roles VARCHAR(100)` comma-joined enum names (bounded set, never
queried by role — a join table is deliberate over-modeling here; revisit if role
queries appear); `mfa_enabled BOOLEAN`; `totp_secret VARCHAR(64)` (Base32; encrypted
at rest via KMS in production — documented gap in dev); `status` ACTIVE/LOCKED;
`created_at`.

**`refresh_tokens`** — the rotation ledger. `id UUID PK`; `family_id UUID` (one family
per login session — the unit of revocation); `user_id FK`; `token_hash CHAR(64) UNIQUE`
(SHA-256 — raw tokens are never stored, a DB leak yields nothing replayable);
`status` ACTIVE/ROTATED/REVOKED; `expires_at`; `created_at`; `rotated_at`;
`replaced_by UUID`. Indexes: `token_hash` (login-path lookup), `family_id` (mass
revocation).

**`recovery_codes`** — `user_id FK`; `code_hash CHAR(64)`; `used BOOLEAN`. Single-use
MFA fallback, hashed like passwords.

Service clients (payment→ledger etc.) are **config-registered** (bounded, static set of
internal services; secrets hashed in memory at startup) — a DB client registry earns
its keep only with third-party clients, which is the Spring Authorization Server
upgrade path (§23).

## 5. API design
| Endpoint | Why |
|---|---|
| `POST /v1/auth/register` | Create user (role USER), returns first token pair |
| `POST /v1/auth/login` | Password check → token pair, **or** `{mfaRequired, mfaToken}` (5-min pending JWT, `token_use=mfa_pending`, no authorities) when MFA is on |
| `POST /v1/auth/mfa/verify` | mfaToken + TOTP/recovery code → token pair |
| `POST /v1/auth/refresh` | **Rotation**: presented token → ROTATED, new one issued in the same family. **Reuse detection**: presenting a ROTATED/REVOKED token revokes the entire family (401 `TOKEN_REUSED`) — a stolen-then-replayed token kills the session for the thief *and* the victim, forcing re-auth |
| `POST /v1/auth/logout` | Revokes the family |
| `POST /v1/mfa/totp/enroll` (authenticated) | TOTP secret + otpauth URI + 8 recovery codes (shown once, stored hashed) |
| `POST /v1/mfa/totp/activate` (authenticated) | First valid code arms MFA |
| `GET /v1/users/me` (authenticated) | Claims echo; the canonical "is my token good" probe |
| `POST /v1/oauth/token` (form) | `client_credentials` for service-to-service (`token_use=client`, `scope` claim) |
| `GET /.well-known/jwks.json` | Public keys — resource servers validate locally; **identity is off the request hot path** |

Tokens: RS256 access JWT (10 min; claims `sub`, `preferred_username`, `roles`,
`token_use`, `iss`); refresh = 32 random bytes base64url (opaque, 30 days). Dev signs
with an ephemeral startup-generated RSA key (logged loudly); production injects a PEM
via secret — key rotation = publish new kid in JWKS, retire old after max token TTL.

## 6–7. Events & topics
None in v1 — deliberately: no Kafka/Redis dependency keeps the credential surface
minimal. `user.registered.v1` arrives with customer-service (Phase 4) via outbox.

## 8–10. Failure scenarios, retries, idempotency
Bad password / unknown user → uniform 401 (no user enumeration; same message, similar
timing). Refresh replay → family revocation (above). Expired refresh → 401, family left
intact. MFA code reuse within a step → accepted only inside the ±1 window per RFC 6238;
recovery codes burn atomically (`UPDATE … WHERE used=false` CAS). Registration races →
DB unique constraints, translated to 409. Nothing here retries — auth operations are
user-driven; idempotency comes from constraints, not keys.

## 11–13. Scaling, caching, security
Stateless (all state in `identity_db`); horizontal replicas; hot path for the *platform*
is JWKS which is static and cacheable by every resource server. No Redis: an access-token
denylist is only needed for instant revocation — 10-min TTLs bound the exposure window
and the gateway can add a denylist later without touching this service. BCrypt cost
tuned to ~100 ms (throttles offline attack, tolerable online). Secrets never logged;
TOTP secrets and recovery codes never returned after enrollment response.

## 14–17. Observability & health
Metrics: `auth_login_total{outcome}`, `auth_refresh_total{outcome}`,
`auth_token_reuse_detected_total` (**page on any nonzero** — that's an active attack
signal), `auth_mfa_challenges_total`. JSON logs carry `user_id` (UUID, not username)
after auth; never passwords/tokens/codes. Readiness = DB; liveness = process.

## 18–22. Deploy, testing, DR
2+ replicas, PDB. **Unit:** TOTP against RFC 6238 vectors, Base32 round-trip, rotation
state machine with mocked stores. **Integration (Testcontainers Postgres):** full HTTP
flows — register→login→me; refresh rotation; **reuse → family revocation**; TOTP
enroll→activate→MFA login→verify (client-side code computed with the same RFC
implementation); recovery-code single-use; client-credentials token carries scopes;
JWKS round-trip (token validated by a decoder built only from the JWKS endpoint —
proving the cross-service contract). DR: PITR; worst case users re-authenticate (RPO on
`refresh_tokens` costs sessions, never money).

## 23. Trade-offs
- **Direct-grant login over Spring Authorization Server**: OAuth 2.1 removed ROPC;
  first-party apps use a first-party login API. SAS (auth-code + PKCE, consent, client
  registry) is the documented third-party upgrade, additive behind the same JWKS.
- **JWKS-validated stateless access tokens** over introspection: latency and
  availability win; cost = revocation latency bounded by 10-min TTL.
- **Config-registered service clients** over a client table (bounded internal set).
- **roles-as-column** over join table (bounded enum, no role queries).
- Lockout/credential-stuffing throttling delegated to gateway rate limiting (3b) +
  `auth_login_total{outcome=failure}` alerting; per-account lockout listed as debt.
