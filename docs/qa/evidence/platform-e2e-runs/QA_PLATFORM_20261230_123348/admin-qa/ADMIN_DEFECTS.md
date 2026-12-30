# Admin Defects and Retests

**Run:** `QA_PLATFORM_20261230_123348`

**Source commit:** `e58d792cdad724f8dc8723b3d6c58360ae14073d`

## Confirmed product defects

No new product defect was confirmed in this Admin module. Environment, permission, fixture, and safety blockers are listed separately below and are not classified as product defects.

## Requested defect retests

| ID | Retest result | Evidence and scope |
|---|---|---|
| `ADMIN-DEF-001` | **PASS — narrow UI retest** | On the actual local password form, short synthetic input exposed `aria-invalid=true`, associated helper text, and disabled Save. No password change was submitted. Raw runner result: `test-results/qa-runs/QA_PLATFORM_20261230_123348/admin-qa/admin-ui-02/admin-ui-02-summary.json`. The reviewable blank-form screenshot is `redacted-evidence/admin-password-form-blank.png`; it is not a screenshot of the short-input state. |
| `ADMIN-RUNNER-RAW-001` | **PASS — narrow read-only helper retest** | Guarded scheduling runner's read-only database identity/grant check and before snapshot completed using the shared helper. The runner then stopped at `ADMIN_NO_ACTIVE_ROOM_FIXTURE`; this does not pass scheduling. Evidence: `test-results/qa-runs/QA_PLATFORM_20261230_123348/admin-qa/admin-scheduling-01/checkpoint.json` and the matching `QA_M06A5_20261230_124149_442-database-before.json`. |
| `ADMIN-UI-RUNNER-02` | **BLOCKED — runtime acceptance incomplete** | Local in-process Playwright established successful authentication and protected-route rendering. The guarded scheduling runner stopped before browser execution because no active room fixture existed, so the complete runner workflow and original failure classification were not established. Evidence: ignored `admin-ui-01-summary.json`, `admin-ui-02-summary.json`, and scheduling checkpoint under the run's `test-results/qa-runs/.../admin-qa/` folder. |

## Potential feedback gap (not confirmed defect)

The synthetic invalid-login attempt returned HTTP 401, but the expected `role=alert` locator was not detected. The captured assertion does not prove that visible error feedback was absent, so no product defect is filed from this observation. The Admin owner should verify the user-visible message and accessible announcement in a follow-up local run.

## Environment and approval blockers (not product defects)

| Blocker | Current evidence | Owner action |
|---|---|---|
| Background-job isolation is not fully proven | Audit count increased by 1,358 during the observation window, including repeated scheduled-operation action names. Backend identity records the draw scheduler as disabled; it does not prove every job loop is disabled. Attribution is unresolved. | Backend/QA owner to verify effective settings for all relevant jobs, identify the audit delta source, and provide same-run isolation evidence before stateful QA resumes. |
| No approved active room fixture | Guarded scheduling runner stopped with `ADMIN_NO_ACTIVE_ROOM_FIXTURE`; no fixture was inserted. | Backend/QA owner to provide a registry-approved fixture through the guarded workflow after job isolation is verified. |
| Restricted Admin routes | Current synthetic Admin identity received Access denied on several gateway/finance routes; no multi-role matrix was available. | Admin owner to provide approved synthetic role assignments and permission evidence. |
| Gateway invitation handoff unavailable | Gateway readiness is blocked; Admin identity lacks gateway-route access; eligible receiving account/SIM mode and secure ignored handoff were not verified. | Gateway/Admin owners to establish all prerequisites and a secure local handoff. No invitation or token was created. |
| Financial workflows not authorized | No scenario-specific posting/payout approval or approved fixture was supplied. | Finance/QA owners to authorize the exact non-production workflow and supply reconciliation controls before any such test. |

