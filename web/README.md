# Web

Two Next.js 15 applications (App Router, TypeScript strict, Tailwind v4).

| App | Port | Purpose |
|---|---|---|
| `customer-portal` | 3001 | The customer-facing bank |
| `admin-portal` | 3002 | Operations: KYC, disbursement, recovery, integrity |

Port 3000 is Grafana in the compose stack, which is why the portals do not use it.

```bash
cd web/customer-portal && npm install && npm run dev   # http://localhost:3001
cd web/admin-portal    && npm install && npm run dev   # http://localhost:3002
```

Both need `GATEWAY_URL` (default `http://localhost:8080`). Copy `.env.local.example`.

## Auth: why there is a BFF

The browser never talks to the gateway directly.

- The **access token lives in memory only** — never `localStorage`, never a
  script-readable cookie. An XSS bug then costs a token that expires in minutes.
- The **refresh token lives in an httpOnly cookie** set by this app's own route handlers
  (`/api/auth/*`). A script-readable refresh token turns any XSS into permanent account
  takeover.
- Everything else is proxied through `/api/gateway/[...path]`, which keeps the browser on
  one origin so that cookie stays first-party — and means the gateway's CORS
  configuration is not load-bearing for these apps at all.

`identity-service` rotates the refresh token on every use and revokes the whole family if
one is replayed, so the route handler **must** store the rotated value. Refresh is also
**single-flight**: when a token expires every in-flight request 401s at once, and
refreshing per-request would fire N rotations against a server that treats reuse as
theft — the client would trip the platform's own alarm.

## Money

`src/lib/money.ts` is the most important file here, and it has 18 tests.

- Amounts stay **integers end to end**. `12.30` is never a number; it is `1230` minor
  units, formatted at the last moment.
- Parsing works on the decimal **string**, not `parseFloat(x) * 100` — the latter turns
  `0.29` into `28.999999999999996`, which floors to 28 and loses a cent per transaction.
- Formatting uses integer division, so a balance beyond 2^53 minor units does not
  silently start rounding.
- Zero-decimal (JPY) and three-decimal (KWD) currencies are handled; assuming 100
  everywhere would display ¥1,000 as ¥10.00.
- Nothing here rounds. Rounding is a backend decision with regulatory implications.

## Writes

Every write carries an `Idempotency-Key`, generated **once per user intent** and reused
across retries (`useMutation` holds it). A retry of the same intent therefore replays the
original payment instead of making a second one. The key only resets after a definitive
success.

Nothing is confirmed optimistically. A payment that returns `LEDGER_PENDING` is shown as
*in progress*, not as sent — telling a customer their money arrived when the outcome is
unknown is the worst thing these apps could do.

## Customer portal — 16 pages

Login · Register · Dashboard · Wallet · Transactions · Transfer · Beneficiaries · Loans ·
Loan apply · EMI schedule · Cards · Documents · Insights · Assistant · Notifications ·
Profile · Security

Notes on a few:

- **EMI schedule** re-checks that the instalments sum to the principal and says so loudly
  if they do not — the same invariant credit-service's nightly drift check enforces.
- **Documents** uploads straight from the browser to object storage via a pre-signed URL.
  The file never passes through this app or any service. That request deliberately does
  *not* carry the platform bearer token.
- **Cards** cannot show a card number because none exists: credit-service stores an issuer
  token and the last four digits, which is what keeps the platform out of PCI DSS scope.
- **Insights** is computed from the customer's own statement, in the browser, and is
  labelled as such. Calling a monthly sum "AI" would be a claim the system cannot support.
- **Assistant** is a real Claude call (`claude-opus-5`) with **no tools and no write
  path**. Context is fetched server-side with the caller's own token, so it can see
  nothing the customer could not. Needs `ANTHROPIC_API_KEY`; without it the route returns
  an honest 503 rather than a canned reply.
- **Security** offers no toggle for security alerts, because the platform refuses to
  disable them at the API *and* with a database constraint. A control that always fails
  is worse than none.

## Admin portal — 5 screens

KYC queue · Lending · Stuck items · Notification delivery · Ledger integrity

- Deliberately styled differently from the customer portal. An operator with both open
  must never be unsure which one they are acting in.
- **Rejecting a KYC case requires a reason.** An adverse decision the institution cannot
  explain is a regulatory problem.
- **Disbursement is separate from approval.** Underwriting says the customer *may* borrow;
  releasing funds is a second human decision under a distinct role.
- **Stuck items has no "force complete".** An operator cannot know the ledger's answer
  better than the recovery job, and overriding an unknown outcome is how a customer gets
  paid twice.
- **Ledger integrity has no "fix".** Drift is repaired by rebuilding the projection from
  the journal — a deliberate operation, not a web button.

## Accessibility

Labels tied to inputs, `aria-describedby` for hints and errors, `role="alert"` on
failures, visible focus rings, a skip link, `aria-current` on navigation, tabular numerals
so digits align, and every chart has a table view. Status is never conveyed by colour
alone. Dark mode is designed, not an inverted light palette.

## Known gaps

These are real and are surfaced in the UI rather than hidden:

1. **No "list my accounts" endpoint.** ledger-service addresses accounts by id and has no
   list-by-owner. The portal asks the customer to link their account id once. Fixed by
   `GET /v1/accounts?ownerRef=`.
2. **Beneficiaries are browser-local.** There is no beneficiary service, so saved payees
   do not follow a customer to another device. The page says so.
3. **Some endpoints are assumed.** `/customers?kycStatus=`, `/loan-applications?status=`,
   `/cards`, `/credit-lines`, `/auth/password`, `/mfa/enrol` are called but not all exist
   yet; those screens will show their error state until they do.
4. **`next@15.1.6` has a published CVE** (CVE-2025-66478). Upgrading was left to you
   rather than done unilaterally, since it is a framework bump.

## Verified

- `tsc --noEmit` clean in both apps.
- `npm test` — 18/18 money tests pass.
- `next build` — 25 routes (customer), 14 routes (admin).
- All 16 customer pages and all 6 admin pages return 200 from a running server.
- `/api/gateway/*` proxies to the live gateway and returns its `problem+json` verbatim.
