# Confirmed Defect Register

This register tracks product and repository defects separately from environment and approval blockers. “Resolved” describes the targeted source/content correction and regression evidence; it does not imply full-platform E2E acceptance.

| ID | Severity | Finding / root cause | Status | Resolution and evidence |
|---|---|---|---|---|
| `ADMIN-DEF-001` | Low | Too-short Admin password input did not provide sufficiently clear inline invalid feedback and accessibility state. | Resolved | Error text is associated with the input, invalid state is exposed, and submit remains disabled. Admin password component suite passed 4/4. |
| `SBQA-API-20261230-001` | Medium | Checked-in OpenAPI snapshot is stale compared with the live API. Historical comparison found path, operation, and schema drift, including a newly required `claimWindowSeconds`; global security was unchanged. | Open; detection added | `OpenApiContractIntegrationTest` now asserts generated-spec equality with the checked-in snapshot. The snapshot remains stale and was not regenerated because the isolated Maven schema is V18 versus source V172. Historical comparison is not current-run live API acceptance. |
| `WEB-CONT-001` | Medium | Website wording implied current Player purchase availability without accounting for the guarded feature flag. | Resolved as content defect | Verified purchase UI/routes exist and the QA profile disables them. Terms and the QA inventory now state the feature-flagged behavior. No purchase was performed; no separate missing-feature defect is warranted by the evidence. |
| `ADMIN-RUNNER-RAW-001` | Medium | Native MySQL output handling could escape grant text and break the runner's grant check. | Resolved | Reused the shared MySQL client helper; native-argument and escaped-grant regression checks passed. |
| `ADMIN-UI-RUNNER-02` | Medium | A local Admin runner failure was not attributable to a reliable stage-specific diagnosis. | Partially remediated; runtime confirmation pending | Added an explicit active-room-fixture check and failure code, and preserved explicit codes through the runner trap. No current-run protected-route E2E was possible, so the original runtime failure is not claimed resolved. |

## Previously resolved Website findings

The five findings from `QA_PLATFORM_20261230_070958` remain resolved in the current source baseline: outdated manual win-claim guidance, legal/draft wording, privacy and account-deletion consistency, homepage PhonePreview heading hierarchy, and APK metadata/release-destination wording. Local Website regression, Astro check/build, link validation, and route retests passed. Availability and support configuration corrections were preserved.

No environment blocker is classified as a product defect in this register.
