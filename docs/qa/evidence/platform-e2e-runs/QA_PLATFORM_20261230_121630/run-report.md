# Targeted Remediation and QA Run Report

**Run:** `QA_PLATFORM_20261230_121630`
**Source commit:** `6da696917e6a856c8b75110ac46062b151f21f23`
**Source fingerprint:** `6BA6E868EEAAB0C93CA399EFD9E6CB1836E102EA0AB6C266DFB20968082A32D1`
**Backend source fingerprint:** `2E509856E4E03B8864D435C871D9A045B7B91BE073FC69846B457EB63F5A933C`
**Scope:** Targeted remediation and retests only; the 125-case platform inventory was not rerun.

## Executive result

**Overall: NO-GO for comprehensive functional acceptance.** The current source-bound preflight verifies the isolated functional QA database at Flyway V172 and the Website local origin. It does not verify a usable backend process identity for this parent run. The guarded backend identity check rejected the existing listener because its recorded source commit belongs to an earlier run; no process was stopped, no guard was bypassed, and no restart was attempted.

Targeted Admin password validation and Website regressions pass. The stale OpenAPI snapshot now has an automated drift assertion, but snapshot refresh and its integration test remain blocked by the separate Maven schema mismatch (V18 versus source V172). No financial posting, real-provider calls, remote application access, or destructive database operations occurred.

## Remediation outcomes

| Finding | Outcome | Evidence / boundary |
|---|---|---|
| `ADMIN-DEF-001` | Resolved | Admin password-change component tests: 4/4 passed, including short-password feedback, `aria-invalid`, associated helper text, and disabled submission. |
| `SBQA-API-20261230-001` | Partially remediated; defect remains open | Live-versus-snapshot drift was previously observed in historical run `QA_PLATFORM_20261230_103259`. Added generated-spec equality enforcement to `OpenApiContractIntegrationTest`; the checked-in snapshot was not regenerated because Maven readiness fails. No live API behavior was changed. |
| `WEB-CONT-001` | Resolved as a content defect | Source review confirms Player purchase controls and backend purchase routes exist; guarded QA configuration disables the Player purchase flag. Terms and QA inventory wording now describe the feature-flagged behavior. No purchase was performed. |
| `ADMIN-RUNNER-RAW-001` | Resolved | The scheduling runner uses the shared MySQL helper; native-argument and escaped-grant regression checks passed. |
| `ADMIN-UI-RUNNER-02` | Partially remediated; runtime retest blocked | Missing active-room fixture now has a specific checkpoint/failure code. Successful authenticated login and protected-route rendering were not verified in this run. |
| Earlier Website findings from `QA_PLATFORM_20261230_070958` | Retained as resolved | Website regressions and local browser retests verify automatic win-evaluation wording, legal-review draft notices, privacy/deletion consistency, homepage heading hierarchy, and non-invented APK/release details. Availability and support configuration fixes remain intact. |

## Test evidence

| Area | Result | Evidence boundary |
|---|---|---|
| Admin password component | PASS, 4/4 | `ChangePasswordPage.test.tsx`; short-password error/ARIA association and submit gating included. |
| Admin build and lint | PASS | Component lint and production build/type-check passed. |
| Website regression | PASS, 8/8 | Site configuration/content regression suite. |
| Website static/build checks | PASS | Astro check had 0 errors and 0 warnings; production build generated 7 pages; link validation passed. |
| Website local browser retest | PASS for reviewed public pages | Homepage, Terms, Privacy, account-deletion, and download returned HTTP 200 on loopback. Screenshots are in the ignored local `test-results/qa-runs/QA_PLATFORM_20261230_121630/website-qa/` folder; they contain public pages, not authenticated user data. |
| OpenAPI validator unit tests | PASS, 6/6 | Backend test sources compiled. The new generated-versus-checked-in integration assertion was not executed. |
| QA MySQL helper regression | PASS | Shared helper regression suite passed; Admin runner PowerShell syntax check passed. |
| QA repository validator | PASS | Repository validator and `git diff --check` passed. |
| Authenticated backend / Admin / Player / Gateway flows | NOT EXECUTED | The current guarded backend identity is unavailable. No source inspection or health result is counted as a business E2E pass. |
| Maven integration tests | BLOCKED | Read-only preflight found Flyway V18 where source requires V172. No Maven schema mutation or destructive test was attempted. |

The current run's source-bound readiness evidence is in `attempts/FunctionalInfrastructure-postremediation-01/` and `attempts/MavenIntegrationTests-postremediation-01/`. Website readiness and retest evidence are in `attempts/Website-postremediation-final-01/`.

## Player session and ticket-purchase findings

The supported Player session-replacement flow exists at `POST /api/v1/auth/login/replace-session`; the Player UI exposes it after `PLAYER_ALREADY_LOGGED_IN`. `AuthSecurityIntegrationTest` already contains positive coverage for conflict, explicit replacement, invalidation of the old token, and acceptance of the replacement token. This run did not invoke the flow because no current-parent backend identity was verified. No SQL authentication-record edits or PIN reset were performed.

Player ticket purchasing is implemented in the UI and backend but disabled in guarded QA configuration. Website copy and inventory documentation were corrected without removing the feature or making a purchase. Purchase E2E remains unverified.

## Release decision

**NO-GO.** Comprehensive acceptance remains blocked by backend run identity and dependent authenticated workflows. Maven remains an independent V18/V172 blocker and does not invalidate the passing Website/Admin component checks.

See [`defect-register.md`](defect-register.md), [`blocker-register.md`](blocker-register.md), and [`test-case-inventory.csv`](test-case-inventory.csv).
