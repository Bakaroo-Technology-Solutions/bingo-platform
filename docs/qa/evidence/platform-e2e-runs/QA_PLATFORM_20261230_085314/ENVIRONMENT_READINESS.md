# Current-Run Environment Readiness

**Run:** `QA_PLATFORM_20261230_085314`  
**Evidence cutoff:** latest component records on 2026-12-30; this is a consolidation of those records, not a new live preflight.

## Baseline and shared runtime

| Item | Recorded result |
|---|---|
| Source commit | `5aff9836d25baf86acba3db2dd2fdfa7f50aec5` |
| Parent source fingerprint | `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7` |
| Worktree | Dirty; release review recorded 16 modified tracked files and 43 untracked paths. This is not a clean immutable release candidate. |
| Functional backend | Parent checkpoint records PID `27048`, loopback `127.0.0.1:8080`, profile `android-test`, schema `bingo_qa_test`, Flyway V172, health UP. |
| Runtime controls | Parent identity records draw scheduler disabled and financial posting/simulation disabled. Notification isolation was verified by component preflights. |
| Backend lifecycle | Parent-owned backend was reused; component reports record no backend shutdown/restart during their attempts. |
| Maven integration lane | BLOCKED: `bingo_qa_maven_test` was V18 while the source baseline requires V172. No migration, reset, repair, or destructive Maven test was run. |

The runtime values above are the values recorded by the run and its component preflights. This consolidation did not re-probe the live process, database, or network after those recorded attempts.

## Component readiness

| Scope | Readiness evidence | Remaining gap |
|---|---|---|
| Functional backend | Parent identity and guarded component preflights recorded same-run runtime, profile, schema, health, and source/artifact checks. | Current live state is not refreshed by this report. Authenticated contract coverage remains incomplete. |
| Admin | A fresh Admin preflight recorded ready after a loopback Vite server was started for `admin-ui-02-readonly`; that attempt stopped its own Vite process afterward. | The browser runner did not establish an attributable authenticated route. `GAME-02` runner refused its read-only grant assertion because its MySQL output omitted `--raw`. |
| Player | Explicit local emulator/build identity and bounded UI state were observed. One verified login attempt returned `409 PLAYER_ALREADY_LOGGED_IN`. | No safe existing authenticated session reuse, new non-routable synthetic allocation, guarded registration runner, or verified app-level REST/WebSocket activity. No retry or session invalidation. |
| Payment Gateway | `localDebug` app/package and emulator identity were inspected. A separate local emulator-shell HTTP health probe returned 200. | Formal preflight remains blocked by unavailable `toybox wget`; app is NOT PROVISIONED. No invitation/token, enrollment, signed request, heartbeat, synthetic receiving-account assignment, or app-level request was verified. |
| Website | Local loopback preview browser checks and regression commands ran; link validation, Astro check, build, route checks, and responsive spot checks passed. | Full accessibility/responsive/console coverage and production approval are incomplete. Ticket-purchase copy mismatch `WEB-CONT-001` remains. |
| Financial | Exact local read-only verifier identity/grants and aggregate campaign/reward/ledger counts were checked. | No player-specific before/after reconciliation or positive posting scenario; posting remains unauthorized/disabled. |
| Performance | Readiness inspection found no separately approved disposable local target or complete run-specific invariant guard. | No load was generated; no capacity result exists. |
| Security | Five protected unauthenticated GETs returned 401. | Authenticated per-role authorization, token lifecycle, revocation, and Gateway security scenarios remain unverified. |
| Release/operations | Exact-commit PR CI metadata was reviewed. | Dirty worktree, absent signed-artifact provenance, missing promotion/Environment protections, and unverified physical-device/recovery evidence keep release readiness NO-GO. |

## Protected credentials and data boundaries

Reports record in-process loading of DPAPI-protected read-only verifier credentials under the appropriate local user/process. No verifier credential values were placed in reports or MCP arguments. Application credentials, where used by an approved local runner, were loaded in-process; no credential-bearing screenshot or token was retained. The finance precheck used a SELECT-only identity scoped to `bingo_qa_test`.

No financial posting, real-provider contact, remote application traffic, destructive database action, Maven schema mutation, or production operation was performed.

## Evidence limitations

- A backend HTTP health response proves only the observed health response, not an authenticated user workflow.
- The Gateway fallback health request is not evidence that the Gateway app made an HTTP request.
- Parent checkpoint/backend identity are run evidence, not a newly refreshed liveness check.
- Admin preflight readiness does not turn blocked page workflows into passes.
- Static, mocked, and unit regression results remain labeled at their evidence levels in the case matrix.
