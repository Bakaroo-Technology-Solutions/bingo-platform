# Consolidated QA Run Report

**Run:** `QA_PLATFORM_20261230_085314`  
**Consolidated:** `2026-12-30T09:53:27-05:00`  
**Source commit:** `5aff9836d25baf86acba3db2dd2fdfa7f50aec5`  
**Parent source fingerprint:** `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`  
**Last recorded backend identity:** PID `27048`, profile `android-test`, schema `bingo_qa_test`, Flyway V172

## Executive result

**Overall: NO-GO for platform release and comprehensive functional acceptance.**

The unified parent-run backend lifecycle and protected verifier credential regressions passed, and safe local QA proceeded against the shared run identity. Component testing produced useful connected, UI, static, build, and read-only evidence, but essential authenticated Admin/Player flows, Gateway enrollment, API behavior, financial posting/reconciliation, capacity, and operational acceptance remain blocked or unverified. No report below treats source inspection, preflight, a health response, or a mocked regression as a successful business end-to-end workflow.

## Consolidated test inventory

The component CSVs contain **147 source rows**. Deduplicating exact stable scenario IDs across repeated attempts and components yields **125 unique IDs**:

| Consolidated status | Unique IDs |
|---|---:|
| PASS | 42 |
| FAIL | 2 |
| BLOCKED | 75 |
| NOT_EXECUTED | 6 |
| **Total** | **125** |

For a shared ID, the consolidated status uses the conservative precedence `FAIL > BLOCKED > PASS > NOT_EXECUTED`; all source attempt references and individual statuses remain in [`test-case-matrix.csv`](test-case-matrix.csv). PASS includes bounded checks at different evidence levels and is not equivalent to a full UI/API/database business-flow pass. The 13-command focused regression batch is reported separately because those commands are not business scenario IDs.

## Component results

| Component | Source inventory | Result and boundary |
|---|---:|---|
| Admin | 38 unique IDs across two attempts | 5 PASS, 31 BLOCKED, 2 NOT_EXECUTED. Initial safe UI checks included sign-in/session behavior and route rendering. Follow-up never established an attributable authenticated route; business pages and most UI workflows remain unverified. |
| Backend API | 6 IDs | 1 PASS, 1 FAIL, 3 BLOCKED, 1 NOT_EXECUTED. Live OpenAPI GET and bounded unauthenticated checks ran; snapshot parity failed. Authenticated pagination, filters, sorting, notifications, and WebSocket scenarios remain unverified. |
| Financial | 5 IDs | 3 PASS, 1 BLOCKED, 1 NOT_EXECUTED. PASS is limited to read-only identity/control/aggregate checks; no player-specific before/after reconciliation or posting test occurred. |
| Player Mobile | 28 IDs | 4 PASS, 24 BLOCKED. Emulator/build and bounded UI evidence were collected; there was no authenticated Player app workflow or verified app-level API/WebSocket destination. |
| Payment Gateway | 18 IDs | 4 PASS, 14 BLOCKED. Local emulator/build and a separate loopback health fallback were observed; Gateway remains NOT PROVISIONED, with no enrollment, signed request, heartbeat, or assignment proof. |
| Performance | 5 IDs | 5 BLOCKED. No separate approved disposable local target, pinned/available harness, or complete invariant guard; no load was sent. |
| Security | 12 IDs | 8 PASS, 2 BLOCKED, 2 NOT_EXECUTED. Five unauthenticated API GETs returned 401; role-specific authenticated authorization was not exercised. |
| Website | 19 IDs | 17 PASS, 1 FAIL, 1 BLOCKED. Regression, link validation, Astro check/build, and bounded loopback browser retests passed; current purchase-flow copy mismatch remains. |

The focused regression attempt passed **13/13 commands (exit code 0)**, including backend QA lifecycle/readiness/credential-store policy suites and Website tests, link validation, Astro check, and build. This is regression evidence, not connected application acceptance.

## Confirmed defects

Three confirmed product/content findings remain:

1. `ADMIN-DEF-001` — low: short password validation lacks clear invalid/error accessibility feedback.
2. `SBQA-API-20261230-001` — medium: checked-in OpenAPI snapshot is stale relative to the live API.
3. `WEB-CONT-001` — medium: homepage and Terms imply that the current Player UI supports ticket purchase, while the verified UI supports preview but not purchase.

The five Website findings in the `QA_PLATFORM_20261230_070958` report were reviewed against later evidence: availability copy, automatic win evaluation, privacy/deletion consistency, homepage heading hierarchy, and APK metadata documentation were corrected or aligned in subsequent local regression evidence. `WEB-CONT-001` is a distinct, newly identified mismatch and does not reuse an earlier defect ID. Details and evidence are in [`defect-register.md`](defect-register.md).

## Environment and approval blockers

The functional backend identity is recorded as passing for the parent run. This did not remove the independent Maven V18/source V172 mismatch or authorize destructive Maven testing. Other material blockers include the Admin runner/readiness path, existing Player session conflict and missing safe fixture path, unavailable authenticated API harness, Gateway enrollment prerequisites, lack of an approved performance target, financial posting restrictions, and release/operations controls. They are separated from product defects in [`blocker-register.md`](blocker-register.md).

## Evidence references

- Parent runtime/source identity: [`checkpoint.json`](checkpoint.json), [`backend-identity.json`](backend-identity.json), [`run-manifest.json`](run-manifest.json)
- Admin: [`admin-qa/ADMIN_QA_REPORT.md`](admin-qa/ADMIN_QA_REPORT.md), [`admin-qa/attempts/admin-ui-02-readonly/ADMIN_QA_REPORT.md`](admin-qa/attempts/admin-ui-02-readonly/ADMIN_QA_REPORT.md)
- API: [`backend-qa/API_CONTRACT_REPORT.md`](backend-qa/API_CONTRACT_REPORT.md), [`backend-qa/attempts/backend-api-readonly-01/BACKEND_QA_REPORT.md`](backend-qa/attempts/backend-api-readonly-01/BACKEND_QA_REPORT.md)
- Financial: [`financial-qa/FINANCIAL_INTEGRITY_REPORT.md`](financial-qa/FINANCIAL_INTEGRITY_REPORT.md)
- Player: [`mobile-qa/MOBILE_QA_REPORT.md`](mobile-qa/MOBILE_QA_REPORT.md), [`player-qa/REWARD_FIXTURE_PRECHECK.md`](player-qa/REWARD_FIXTURE_PRECHECK.md)
- Gateway: [`payment-gateway-qa/GATEWAY_QA_REPORT.md`](payment-gateway-qa/GATEWAY_QA_REPORT.md)
- Performance: [`performance-qa/PERFORMANCE_QA_REPORT.md`](performance-qa/PERFORMANCE_QA_REPORT.md)
- Security: [`security-qa/SECURITY_QA_REPORT.md`](security-qa/SECURITY_QA_REPORT.md)
- Website: [`website-qa/WEBSITE_QA_REPORT.md`](website-qa/WEBSITE_QA_REPORT.md), [`website-qa/attempts/website-regression-retest-02/WEBSITE_QA_REPORT.md`](website-qa/attempts/website-regression-retest-02/WEBSITE_QA_REPORT.md)
- Regression: [`regression-qa/candidate-retest-20261230-093748-29e2ea60/REGRESSION_REPORT.md`](regression-qa/candidate-retest-20261230-093748-29e2ea60/REGRESSION_REPORT.md)
- Release/operations: [`release-ops-qa/attempt-release-ops-20261230-0931-01/RELEASE_OPERATIONS_QA_REPORT.md`](release-ops-qa/attempt-release-ops-20261230-0931-01/RELEASE_OPERATIONS_QA_REPORT.md)

Reviewable screenshot references include the redacted Admin blank-form images under `admin-qa/redacted-evidence/`, the Player session-gate image under `mobile-qa/redacted-evidence/`, and Website route/copy images under `website-qa/attempts/website-regression-retest-02/evidence/`. API evidence is limited to the redacted report outcomes and counts; no credential, token, or raw authenticated response body is included.

## Release decision

**NO-GO.** No release or promotion should proceed until confirmed defects are addressed through the normal owner workflow and critical authenticated, financial, Gateway, and operations evidence is completed with the required approvals. See [`PRODUCTION_READINESS.md`](PRODUCTION_READINESS.md).
