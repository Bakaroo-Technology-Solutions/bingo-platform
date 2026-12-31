# Scheduler-Run Defect Register

This scheduler-only run did not resume comprehensive component QA. Findings
not retested here are carried forward without status promotion.

| ID | Severity | Status | Finding / action |
|---|---|---|---|
| `SBQA-API-20261230-001` | Medium | Open, not retested | Live OpenAPI still requires owner review/classification against the checked-in snapshot. Do not regenerate blindly; preserve the contract equality assertion. |
| `WEB-DEF-06` | Low | Open, not retested | Website download heading hierarchy needs the focused accessibility/content retest. |
| `ADMIN-UI-RUNNER-02` | Medium | Partially remediated, runtime confirmation pending | Requires an approved synthetic active-room fixture and guarded Admin runtime retest. |
| `ADMIN-DEF-001` | Low | Narrow retest PASS in prior run | Not retested in this scheduler-only run; prior result is not expanded into full password/accessibility acceptance. |
| `ADMIN-RUNNER-RAW-001` | Medium | Narrow retest PASS in prior run | Not retested in this scheduler-only run; prior helper regression result is not broadened. |

No new product defect was established by this task. The scheduler finding
`QA-SCHED-AUDIT-001` is tracked as an execution/safety blocker in
[blocker-register.md](./blocker-register.md), not as a new independent
business-rule defect.

The preceding consolidated register and evidence remain preserved at
[QA_PLATFORM_20261230_123348 defect register](../QA_PLATFORM_20261230_123348/defect-register.md).
