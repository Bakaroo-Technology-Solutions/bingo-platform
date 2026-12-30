# Backend QA Continuation Report

**Run:** `QA_PLATFORM_20261230_070958`  
**Observed:** 2026-12-30, approximately 07:14–07:20 EST  
**Disposition:** **BLOCKED** for guarded restart and Player fixture provisioning  
**Branch / source commit:** `functional-review` / `6be7dffd363ed872f4268292ca8292efe17bcc35`  
**Current backend source fingerprint:** `2E509856E4E03B8864D435C871D9A045B7B91BE073FC69846B457EB63F5A933C`

## Scope and outcome

This continuation did not submit the rejected Player credential again, alter
the existing Player account, create a new Player, perform a financial
operation, run Maven tests, or execute a migration. No credentials or phone
numbers were printed, placed in arguments, or written to evidence. The ignored
Player credential file was not modified; no new PIN or phone was generated.

The same-run readiness evidence at `../readiness.json` was generated at
07:14:22 EST for `FunctionalInfrastructure` and reports **READY**. It records
the exact local `127.0.0.1:3306/bingo_qa_test` identity/grants, read-only Flyway
validation and checksum compatibility at V172, loopback-only mail and disabled
external/push delivery. Login checks are **NOT_EXECUTED** by that scope. Maven
remains blocked at V18 versus source V172. No full preflight was run here.

The guarded launcher could not safely be invoked:

1. Port 8080 already had a listener, PID 14368. The guarded launcher refuses
   startup whenever that port is occupied.
2. Its existing parameters do not accept the orchestrator's run ID; it
   generates a new run ID and writes its own root-level backend identity file.
   That would split this continuation across run IDs and violate the requested
   evidence location. No alternate launcher, guard bypass, or script change
   was used.
3. The listener has a verifiable prior launcher identity in
   `../../QA_PLATFORM_20261230_063028/backend-identity.json`, not in this run.
   Its prior process identity is internally consistent, but records source
   commit `a86011a85523a2a59ba547b6cf0ac68dca4bb034`, not this run's commit.
   Its artifact SHA-256 matches that prior identity, and its backend source
   fingerprint matches the current fingerprint. The prior run's startup log,
   process start time, command line, profile (`android-test`), local schema
   (`bingo_qa_test`), and Flyway V172 were checked. This does **not** make it a
   current-run backend identity. It was not stopped.

A bounded, redirect-disabled GET to `http://127.0.0.1:8080/actuator/health`
returned HTTP 200 with health `UP` and database health `UP` from loopback.
This is evidence about the already-running prior-run process only, not a
current-run startup or acceptance. No other API route, authentication
endpoint, WebSocket, or external service was called.

The prior process was also checked for its recorded draw-scheduler and
financial-disabled identity, startup guard log, loopback SMTP host/port, and
disabled scheduled/external/FCM notification arguments. These settings are
from the prior process; this continuation did not start a fresh process.

## Player failure diagnosis

The prior [`QA_PLATFORM_20261230_063143` Player report](../../QA_PLATFORM_20261230_063143/mobile-qa/MOBILE_QA_REPORT.md) says its same-run
preflight recorded a rejected local Player login. That attempt did not query
the Player row or report an authentication error code that distinguishes a
wrong PIN from account state, throttling, or another rejection cause. This
continuation performed no further login attempt. Therefore a **credential
mismatch is suspected, not proven**.

The opt-in bootstrap is documented in source as create-only and refuses to
change an existing identity. However, its three-argument `RegisterRequest`
sets both referral code and installation ID to null, and `AuthService.register`
still invokes the signup-reward service. That service returns without a grant
only when device eligibility or an active positive signup campaign does not
permit one. This continuation did not collect a read-only campaign snapshot
or before/after database proof. Accordingly, the required no-reward-side-effect
condition was **not established**, and a new fixture was not provisioned.

## Evidence and command results

| Evidence/action | Result |
|---|---|
| Same-run FunctionalInfrastructure preflight | PASS in existing readiness evidence; V172 checksums compatible; unrelated login checks NOT_EXECUTED |
| Guarded-backend prior identity inspection | Current-run acceptance BLOCKED: prior identity is run `QA_PLATFORM_20261230_063028` and commit differs |
| Existing process health GET | HTTP 200, health UP, DB UP, loopback only; prior-run process |
| `Start-AndroidTestBackend.ps1 -ProvisionAndroidTestFixtures` | **Not invoked**; listener collision and run-ID/evidence-location conflict; no command exit code |
| Old Player credential retry | **Not executed** |
| New Player provisioning / before-after proof | **Not executed**; reward-policy precondition not verified |
| Maven DB tests / migrations | **Not executed** |

No confirmed application defect was established. No account, schema, grant,
application source, or existing evidence was changed. No process was stopped.

## Required next action

Before continuing this same run, resolve the runner/evidence-path conflict
without weakening any database or startup guard. Then verify and stop only the
identified stale listener if the approved guarded procedure requires it,
establish a current-run startup identity, capture the read-only reward-policy
and Player before/after invariants, and provision only a newly generated,
unique synthetic Player if those gates pass. Keep the existing account and its
credential untouched. Preserve Maven and all financial scenarios as blocked.

## Runtime-validation verdict

```text
environment:
  backend_target: VERIFIED LOOPBACK — http://127.0.0.1:8080 only
  functional_database: PASS IN SAME-RUN PREFLIGHT — bingo_qa_test, V172, exact local read-only verification
  maven_database: BLOCKED — V18 versus V172; no Maven tests run
  notifications: PRIOR CONFIG VERIFIED — loopback mail, external/push disabled; no new backend launched
startup: BLOCKED — guarded launcher not invoked; existing PID 14368 has prior-run identity and commit mismatch
integration: UNVERIFIED — exit_code: n/a; no test command executed
e2e: BLOCKED — exit_code: n/a; no credentialed or UI workflow executed
overall: BLOCKED — no current-run backend identity or safe fixture provisioning proof
```

## Read-only Player fixture investigation — follow-up

**Observed:** 2026-12-30 07:32 EST. This follow-up used no authentication
endpoint and made no account, credential, service, or database changes.

- The approved ignored Player fixture configuration is present and structurally
  valid (`expected_player_identity_configured=true`). Its phone and PIN were
  loaded only in-process; neither value is included here.
- Before account data was queried, the single MySQL listener was verified as
  loopback-only at `127.0.0.1:3306` and owned by/directly parented to the
  running `MySQL80` service. The DPAPI-protected Functional read-only identity
  authenticated as the exact local verifier, selected `bingo_qa_test`, had no
  active role, and passed the repository check for only `USAGE` plus
  schema-scoped `SELECT` grants.
- A read-only query matched one Player identity for the currently configured
  synthetic identifier. Metadata: `identity_type=PLAYER`, `status=ACTIVE`,
  role `PLAYER`, `must_change_password=false`, activation email state
  `NOT_SENT`, activation-token material absent, credential material present,
  and no recorded `last_login_at`. The query returned only the boolean
  presence of credential/activation-token material; it never selected or
  logged a hash or credential value.
- The matching account-throttle bucket exists with `attempt_count=0`,
  `locked_until` absent, and no active lockout at inspection time. A
  `last_attempt_at` value exists, but that timestamp alone does not establish
  a failed login: current throttle code can create/update the bucket while
  checking whether an attempt is allowed. This is only a current snapshot and
  cannot reconstruct the bucket state at the earlier rejection.
- The first read-only query submission through PowerShell's native stdin
  pipeline exited `1`; its raw output was suppressed. It contained only
  `SELECT` statements. The query was then submitted through redirected local
  process stdin after re-verifying the exact identity and grants, and returned
  the metadata above. No writes or authentication attempts occurred.

The current auth implementation makes a generic `BadCredentialsException`
for a missing Player and for failed authentication; a suspended Player with
an incorrect PIN follows the same generic path. The rate limiter can instead
reject before credential verification, and a valid authentication can still
be followed by a `PLAYER_ALREADY_LOGGED_IN` conflict. The prior Player report
does not preserve an HTTP status/error code or database snapshot that
distinguishes these paths. The current active status and present credential
material do **not** prove that the configured PIN matches the stored hash.

**Conclusion remains:** the earlier rejection is observed, but a PIN/credential
mismatch is **not proven**. No old PIN retry, reset, account update, new account
provisioning, service start/stop, or financial action occurred. Prior
fixture-bootstrap reward caveat remains open; this follow-up did not query
signup-reward policy state.
