# Consolidated Defect Register

Defects are kept separate from environment, approval, and evidence blockers.
Only findings supported by current-run evidence are listed as confirmed.

| ID | Severity | Status | Finding | Evidence / owner action |
|---|---|---|---|---|
| `SBQA-API-20261230-001` | Medium | Open | The live OpenAPI document differs from the checked-in snapshot: 44 added paths, 6 changed operations, schema-detail changes including newly required `claimWindowSeconds`, and a changed `servers` section. Global security did not change. | `api-qa/openapi-drift-openapi-20261230_123811_187.json`. Backend/API contract owner must review and classify each material delta, then update the snapshot and tests through the approved source workflow. Do not regenerate blindly; Maven V18/V172 remains an independent test blocker. |
| `WEB-DEF-06` | Low | Open | Download page heading hierarchy skips from H1 to H3 for platform cards and preview title. | Current Playwright/DOM evidence and `website-qa/WEBSITE_QA_REPORT.md`. Website owner should restore logical heading order and rerun the focused accessibility/content check. |
| `ADMIN-UI-RUNNER-02` | Medium | Partially remediated; runtime confirmation pending | The active-room fixture precheck now returns a specific guarded error instead of an ambiguous runner failure, but the underlying protected-route runtime behavior was not confirmed. | Admin run records `ADMIN_NO_ACTIVE_ROOM_FIXTURE`; no fixture was created. Admin/Backend owners should rerun only after the scheduler safety gate is resolved and an approved synthetic room is available. |
| `ADMIN-DEF-001` | Low | Narrow retest PASS | Short password input exposed invalid state, associated helper text, and disabled Save; no password change was submitted. | Admin current-run narrow UI retest. This does not certify password change or complete accessibility behavior. |
| `ADMIN-RUNNER-RAW-001` | Medium | Narrow retest PASS | MySQL grant-output handling regression was not reproduced in the guarded helper retest. | Admin runner regression evidence. This does not clear unrelated scheduling or runtime blockers. |

## Not classified as confirmed defects

- The 1,358-row audit increase is an **unresolved safety anomaly**, not an
  attributed product defect. The responsible process/actor is unknown.
- Player session state after `player-ui-03` is unknown; no behavior defect is
  inferred from an interrupted run.
- Gateway authenticated connectivity was not attempted because the app was
  unprovisioned and the formal evidence handoff was absent.
- Maven V18/V172 is a separate environment/schema blocker, not evidence that
  the functional V172 database or backend failed.
- No confirmed financial integrity defect was found in the bounded aggregate
  precheck. Its point-in-time checks are not complete reconciliation evidence.

## Retest boundaries

No production source was changed during this independent QA continuation.
Historical fixes are not promoted to full E2E acceptance by narrow current-run
regressions. Keep `SBQA-API-20261230-001` open until contract reconciliation
and an approved current-source test establish the intended contract.
