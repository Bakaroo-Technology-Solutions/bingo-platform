# Bounded Security QA — Authorization Boundary

**Parent run:** `QA_PLATFORM_20261230_085314`  
**Attempt:** `SEC-AUTHZ-20261230_0936-01`  
**Execution time:** 2026-12-30 09:36 ET  
**Source commit:** `5aff9836d25baf86acba3db2dd2fdfa7f50aec5`  
**Source fingerprint:** `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`  
**Backend:** verified local `http://127.0.0.1:8080`, profile `android-test`, schema `bingo_qa_test`

## Outcome

**PASS — bounded unauthenticated API boundary only.** Five unauthenticated GET
requests were sent to the verified loopback backend. Every protected resource
returned HTTP 401 / `UNAUTHORIZED`; no redirect occurred. Static inspection
also found default-deny Admin controller annotations and permission checks on
the inspected read routes.

This is not a pass of the full `AUTHZ-01` scenario or of role-to-role
authorization. No authenticated credentials, tokens, mutations, browser
navigation, financial actions, gateway enrollment, or device-signed requests
were used. Full role and permission enforcement remains **BLOCKED / NOT
EXECUTED** under this narrowly authorized attempt. This result is not a
platform release approval and does not change the existing NO-GO status.

## Environment and baseline gate

- The parent run manifest and backend identity matched the requested commit and
  source fingerprint.
- A fresh `Test-LocalQAEnvironment.ps1 -RequestedScope Backend` preflight
  completed **READY**. It reported backend runtime, functional QA DB isolation,
  and listener binding as **PASS**. The report is retained at
  `redacted-evidence/preflight-readiness.json`.
- Independent process/listener recheck found one listener on `127.0.0.1:8080`,
  owned by the recorded backend PID. The Java executable and process start
  matched the parent identity; the parent artifact SHA-256 matched.
- Preflight confirmed the expected `android-test` / `bingo_qa_test` scope. No
  service was started, stopped, or restarted. No credentials were submitted
  through MCP.
- The repository worktree was already dirty in website and QA-harness files.
  The backend artifact and backend source fingerprint matched the parent
  evidence; no source or policy files were changed by this attempt.

## Implemented authorization model — static evidence

- `SecurityConfig` is stateless, disables form login and HTTP Basic, and applies
  route-level authorization. `/api/v1/auth/me`, `/api/v1/me`, and preference
  paths require `ROLE_PLAYER` or `STAFF_IDENTITY`. `/api/v1/admin/**` requires
  `STAFF_IDENTITY`; `/api/v1/payment-gateway/devices/**` requires
  `ROLE_PAYMENT_GATEWAY`. Other unmatched routes require authentication.
- Admin controllers inspected use class-level `@PreAuthorize("denyAll()")`
  and explicit permission checks on methods. Examples include `DASHBOARD_VIEW`,
  `PLAYER_VIEW`, `GAME_SESSION_VIEW`, `ADMIN_AUDIT_VIEW`, and
  `FINANCE_LEDGER_VIEW`.
- `BingoUserPrincipal` grants `ROLE_PLAYER` to player identities and
  `STAFF_IDENTITY` plus effective staff permissions to staff identities.
  The current staff templates are enumerated in
  `RBAC_PERMISSION_MATRIX.csv`. A role template is source evidence, not proof
  of a live account's assigned permissions.
- JWT source checks signature algorithm, signature, expiration, `nbf`,
  account status, token version, and active player-session identity. The
  authentication filter blocks suspended accounts and mandatory password
  changes; auth and staff-account services contain token revocation calls.
  These lifecycle controls were not exercised at runtime in this attempt.
- Source review found bounded request-log fields that exclude query strings and
  request bodies. No live logs, audit records, or sensitive-data responses were
  inspected.
- The gateway filter source applies HMAC request authentication to its
  implemented device POST routes and an enrollment-attempt rate check. No
  gateway enrollment, replay, revocation, or signed-message test was run.

## Connected runtime checks

| Case | Unauthenticated GET | Expected | Observed | Result |
|---|---|---:|---|---|
| `SQA-RUN-01` | `/api/v1/auth/me` | 401 | 401 `UNAUTHORIZED`; no redirect | PASS |
| `SQA-RUN-02` | `/api/v1/admin/dashboard/metrics` | 401 | 401 `UNAUTHORIZED`; no redirect | PASS |
| `SQA-RUN-03` | `/api/v1/admin/players?page=0&size=1` | 401 | 401 `UNAUTHORIZED`; no redirect | PASS |
| `SQA-RUN-04` | `/api/v1/admin/finance/ledger/trial-balance` | 401 | 401 `UNAUTHORIZED`; no redirect | PASS |
| `SQA-RUN-05` | `/api/v1/admin/payment-gateway/devices` | 401 | 401 `UNAUTHORIZED`; no redirect | PASS |

Requests were direct HTTP GETs with proxy and redirect following disabled.
Response bodies were parsed only for the generic error code; body contents were
not retained. Evidence is in `redacted-evidence/unauthenticated-get-results.json`.
No database write was attempted or needed for these checks.

## Scope limits and release implications

Not executed: authorized positive navigation/API access; player-to-player
isolation; staff permission denials; support/finance separation; role assignment
or removal; post-change session behavior; disabled-account behavior; expired or
invalid JWTs; logout/password-change invalidation; rate limiting; frontend route
visibility; device enrollment/revocation/replay; audit immutability; and
runtime secret/log masking. These require additional specifically authorized
test accounts or evidence and a separate attempt. The current matrix's full
`AUTHZ-01` remains **BLOCKED**.

The preflight was first invoked with a relative report path; the runner resolved
that output under an unintended nested path in the parent run. It was left
untouched. A second fresh preflight used an absolute path and is the authoritative
module evidence cited above.

**Release recommendation:** No new confirmed vulnerability from this bounded
check. Do not infer GO: role-specific enforcement and the broader security and
release gates remain unverified or blocked.
