# Reporting Center production readiness review

**Review date:** 2026-12-15
**Verdict: NO-GO for production financial reporting.** Required isolated-MySQL financial verification, end-to-end service checks and measured load tests could not be completed. This review did not inspect or modify production data.

## Review baseline

| Item | Observed |
|---|---|
| Branch / commit | `functional-review` / `5f75c60899a60e735dbb7d14f49a967b755fdb56` |
| Working tree | Already dirty before this review; numerous reporting, accounting, admin, docs and unrelated changes/untracked files. All were preserved. |
| Backend | Maven artifact `com.bakaroo.bingo:bingo-backend:0.0.1-SNAPSHOT`; Spring Boot parent `4.1.1`; Java target 25. |
| Admin | `bingo-admin` version `0.1.0`; React/Vite application. |
| Schema | Latest checked-in migration is `V86__saved_report_visible_columns.sql`. Whether V86 has been applied to any running database was not verifiable. |
| Test environment | Windows workspace `D:\GitHub\bingo-platform`; repository source, unit/component tests and build tools available. No verified isolated MySQL test database was configured. |
| Test credentials | No Admin or Player credentials were supplied. `BINGO_MAVEN_MYSQL_URL`, `BINGO_MAVEN_MYSQL_USERNAME`, and `BINGO_MAVEN_MYSQL_PASSWORD` were absent. Other environment values were not printed. |
| Services / data | No authenticated backend/database environment or synthetic financial fixture set was established for this review. No production data was accessed. |
| Implementation | Shared report executor currently registers seven legacy report handlers; a financial journal integrity diagnostic is registered but not on the shared executor. Saved/scheduled report management is implemented for handler-backed reports. See the inventory below and [catalog](REPORT_CATALOG.md). |

The repository had unrelated pre-existing modifications, so test results describe this working tree and cannot be attributed solely to the reporting feature or the recorded commit.

## Report inventory and verification status

`PASS` means independently verified to the requested scope. `PARTIALLY VERIFIED` means repository/code or isolated tests provide some evidence, but end-to-end or financial evidence is missing. `BLOCKED` means the verification could not be performed in this environment. `NOT IMPLEMENTED` and `NOT APPLICABLE` describe implementation status, not successful verification.

| ID | Report family | Catalog implementation | Review status | Evidence / boundary |
|---|---|---|---|---|
| RPT-001 | Support ticket activity and queue | Existing | FAIL | Shared handler exists, but `execute` returns fields marked sensitive without masking (SEC-01); DB results and drill-down remain untested. |
| RPT-002 | Admin audit activity | Existing | PARTIALLY VERIFIED | Admin-only registry definition; no live audit fixture or authorized download test. |
| RPT-003 | Game session activity | Existing | PARTIALLY VERIFIED | Shared handler and unit coverage; no live service or Player regression run. |
| RPT-004 | Game financial performance | Existing | PARTIALLY VERIFIED | Explicitly describes required retention as a threshold, not commission. No independent ticket/refund/prize-to-ledger reconciliation was run. |
| RPT-005 | Player verification activity | Existing | FAIL | Shared handler exists, but `execute` returns fields marked sensitive without masking (SEC-01); DB result and role behavior remain untested. |
| RPT-006 | Deposit review activity | Existing | PARTIALLY VERIFIED | Workflow report exists; lifecycle amounts were not reconciled to posted ledger events. |
| RPT-007 | Prize credit activity | Existing | PARTIALLY VERIFIED | Entitlement handler exists; obligation/settlement tie-out and sensitive-field policy not verified. |
| RPT-008 | Dashboard operational snapshot and trends | Partial | BLOCKED | Not part of shared report executor; live data semantics and chart totals unverified. |
| RPT-009 | Ledger journal and account detail | Partial | BLOCKED | Ledger APIs exist; report-level end-to-end and source drill-down not tested. |
| RPT-010 | Trial balance by account/currency/as-of | Partial | BLOCKED | BigDecimal ledger query implementation exists; isolated MySQL balance fixture and period close verification unavailable. |
| RPT-011 | Wallet-to-ledger liability reconciliation | Partial | BLOCKED | Comparison DTO/service exists; synthetic wallet/liability differences were not run against MySQL. |
| RPT-012 | Ledger backfill preview / source coverage | Partial | BLOCKED | Backfill preview exists; no isolated parity integration run in this review. |
| RPT-013 | Withdrawal activity and outstanding obligation aging | Available | NOT IMPLEMENTED | Source workflows exist; no shared reporting handler. |
| RPT-014 | Deposit lifecycle and processing aging | Available | NOT IMPLEMENTED | No shared reporting handler or measured reconciliation. |
| RPT-015 | Deposit statement evidence reconciliation | Available | NOT IMPLEMENTED | No shared report handler. |
| RPT-016 | Ticket sales and refund reconciliation | Available | NOT IMPLEMENTED | No shared report handler or financial fixture proof. |
| RPT-017 | Game cancellation and canceled-ticket reconciliation | Available | NOT IMPLEMENTED | No shared report handler. |
| RPT-018 | Prize claims, unclaimed wins and outstanding entitlements | Available | NOT IMPLEMENTED | Current prize activity is not a complete obligation aging/reconciliation report. |
| RPT-019 | Wallet transaction history by player/type/bucket | Available | NOT IMPLEMENTED | No shared report handler. |
| RPT-020 | Wallet adjustments and maker/checker exceptions | Available | NOT IMPLEMENTED | No shared report handler. |
| RPT-021 | Wallet transfers and internal movement | Available | NOT IMPLEMENTED | No shared report handler. |
| RPT-022 | Campaign/reward distribution and cost | Available | NOT IMPLEMENTED | No shared report handler or ledger-posted cost report. |
| RPT-023 | Signup/referral/deposit reward reconciliation and duplicate signals | Available | NOT IMPLEMENTED | No shared report handler. |
| RPT-024 | Player registration, account status and verification funnel | Available | NOT IMPLEMENTED | No shared report handler. |
| RPT-025 | Player participation and ticket engagement | Available | NOT IMPLEMENTED | No shared report handler or governed engagement telemetry. |
| RPT-026 | Game completion, cancellation and lifecycle duration | Available | NOT IMPLEMENTED | No shared report handler. |
| RPT-027 | Game occupancy/capacity and public/private activity | Available | NOT IMPLEMENTED | No shared report handler. |
| RPT-028 | Draw cadence and winning-pattern distribution | Available | NOT IMPLEMENTED | No shared report handler. |
| RPT-029 | Current operational exceptions | Available | NOT IMPLEMENTED | No shared report handler. |
| RPT-030 | Private game policy/configuration history | Available | NOT IMPLEMENTED | No shared report handler. |
| RPT-031 | Duplicate payment references and reservation conflicts | Available | NOT IMPLEMENTED | No shared report handler. |
| RPT-032 | Authentication throttle/lockout indicators | Available | NOT IMPLEMENTED | No shared report handler. |
| RPT-033 | Financial journal integrity exceptions | Partial | PARTIALLY VERIFIED | Diagnostic endpoint and MySQL integration test are present; database isolation variables absent, so fixture test was blocked. The report detects line-less/unbalanced journals only, not duplicate sources or missing expected postings. |
| RPT-034 | Historical wallet/account balances | Data gap | NOT IMPLEMENTED | Opening/coverage basis is not established. |
| RPT-035 | Actual commission, recognized net revenue and profitability | Data gap | NOT IMPLEMENTED | Approved commission map and cost basis are absent; current threshold proxy is not actual revenue. |
| RPT-036 | Cash flow and external payment account settlement | Data gap | NOT IMPLEMENTED | Complete provider/bank settlement linkage is absent. |
| RPT-037 | DAU/WAU/MAU, retention cohorts and player funnel drop-off | Data gap | NOT IMPLEMENTED | Product event telemetry is not evidenced. |
| RPT-038 | Ticket purchase failures and idempotency conflicts | Data gap | NOT IMPLEMENTED | Complete failed-attempt telemetry is not evidenced. |
| RPT-039 | Scheduler execution history, duration, retries and missed runs | Data gap in catalog | PARTIALLY VERIFIED | Scheduled-report executions now persist; historical records for existing game/payment jobs remain absent. No concurrent multi-instance MySQL test was run. |
| RPT-040 | Support resolution SLA and status-transition history | Data gap | NOT IMPLEMENTED | Complete status-transition/SLA evidence is absent. |
| RPT-041 | Responsible gaming limits/exclusion monitoring | Data gap | NOT IMPLEMENTED | Verified source records were not found in catalog assessment. |
| RPT-042 | Email/notification delivery outcomes and API performance/availability | Data gap | NOT IMPLEMENTED | Durable complete delivery and latency telemetry is absent. |
| RPT-043 | Legacy agent/float reporting | Not applicable | NOT APPLICABLE | Legacy agent module was removed per catalog. |
| RPT-044 | Statutory income statement/balance sheet | Not applicable | NOT APPLICABLE | Accounting model and statutory approval are not established. |

The reviewed inventory reports 44 families. Catalog statements of “available” data are not evidence that a production report exists or that its history is complete. No report received a full PASS in this review.

## Functional and financial verification

| Area | Result | Evidence / gap |
|---|---|---|
| Catalog, metadata, category visibility | PARTIALLY VERIFIED | Registry code applies required roles and exposes categories; endpoint/E2E behavior against a running backend was not exercised. |
| Filters, sort/group validation, paging and date bounds | PARTIALLY VERIFIED | `ReportExecutionService.validateRequest` allowlists filters, date fields, sort/group columns and page size; focused unit tests cover invalid filters, range/timezone, sort/page and export pagination. Handler SQL semantics were not verified against a database. |
| Summary scope | PARTIALLY VERIFIED | `PageReportHandler` defines `rowCount` as total matching rows, but has no financial aggregate summary contract. Full-scope financial summary parity was not demonstrated. |
| Search, date presets, calendar, charts, refresh, empty/error states, drill-down | BLOCKED | Admin build/lint/components can run, but live API and independent browser workflow with actual role credentials was unavailable. |
| Saved configurations | PARTIALLY VERIFIED | Owner-scoped persistence and role checks exist; no MySQL CRUD/ownership/execute scenario run. |
| Scheduled reports | PARTIALLY VERIFIED | Daily/weekly/monthly, timezone calculations, bounded retry and claim logic exist; DB concurrency, restart and disabled game/payment regression tests not run. |
| Currency arithmetic | PARTIALLY VERIFIED | Ledger DTOs use `BigDecimal`; export preserves typed numeric cells where source values are numeric. Financial report outputs were not independently tied to journal lines and exact decimal fixture expectations. |
| Revenue and obligations | BLOCKED | No synthetic controlled fixture was loaded. Catalog defines retention as a required threshold, not actual commission, and financial reporting must retain that distinction. Deposits must not be inferred as revenue; no live tie-out was performed. |
| Reconciliation mutation safety | PARTIALLY VERIFIED | Integrity query is read-only by inspection; its MySQL integration test was not executable here. No before/after database comparison was run. |
| Timezones and DST | PARTIALLY VERIFIED | `ReportScheduleCalculatorTest` is included in executed tests; reporting date boundaries in each query, Ethiopian business date consistency, and exported/UI parity were not end-to-end tested. |

**Financial reconciliation result:** Not performed. There was no verified isolated MySQL instance or authorized synthetic ledger/wallet fixtures. No claim is made that ledger, wallet, payment, prize, cancellation or historical balances reconcile.

## Security findings

### SEC-01 — Sensitive fields are returned unmasked by the report execution API

- **Severity:** HIGH
- **Affected reports:** RPT-001, RPT-005 and any definition marking columns sensitive.
- **Business impact:** Support staff can receive personal/report fields beyond a masked view. **Financial impact:** No direct amount-calculation impact identified. **Security impact:** Sensitive fields bypass the declared mask in JSON responses.
- **Impact:** Registry definitions mark fields such as requester/player IDs, subjects, reasons and actor IDs sensitive. Exporters redact those columns, but `ReportingController.execute` returns `ReportExecutionResponse` directly from `ReportExecutionService` with the unredacted row maps. The controller grants `ADMIN` or `SUPPORT`; report definitions also grant SUPPORT for support-ticket and verification activity. UI visibility is not a server-side masking boundary.
- **Reproduction:** Authenticate as a `STAFF` identity with the report-view and relevant support/player-verification permissions; POST a valid request to `/api/v1/admin/reporting/reports/support-ticket-activity/execute` or `/player-verification-activity/execute`; inspect fields marked sensitive in the response. Legacy `ROLE_SUPPORT` authorities are not supported.
- **Expected:** Role-appropriate masked response fields, or a permission policy that explicitly authorizes their disclosure.
- **Actual:** `ReportExecutionService` returns raw rows; masking is performed only by `ReportCsvExporter` and `ReportDocumentExporter`.
- **Evidence:** `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/reporting/api/ReportingController.java` (`execute`); `.../service/ReportExecutionService.java` (`executeInternal`); `.../registry/ReportingDefinitionsConfiguration.java` (`isSensitive` and support role definitions); `.../export/ReportCsvExporter.java` (export-only masking).
- **Remediation:** Apply a centralized role-aware projection before API responses and exports, and add controller/service tests asserting support-role JSON never exposes unauthorized sensitive fields.

### SEC-02 — Saved report executions are not audited

- **Severity:** MEDIUM
- **Affected reports:** All reports executed through saved configuration; scheduled execution audit detail is also incomplete.
- **Business impact:** Investigations cannot reliably attribute saved report access or config changes. **Financial impact:** No direct calculation impact identified, but reduced evidence for access review. **Security impact:** Incomplete access/change audit trail.
- **Impact:** Direct execute/export routes record report audit metadata, but `ReportManagementController.executeSaved` delegates directly to the service and returns the report without an audit record. Scheduled execution and schedule/configuration changes also lack an audit event in the management service. This weakens traceability for sensitive report access and configuration changes.
- **Reproduction:** As an Admin, create a saved configuration and POST to `/saved-configurations/{id}/execute`; inspect audit records. Also create or modify a schedule and inspect audit records for a configuration-change event.
- **Expected:** Safe audit event identifies actor, action, report/config or execution ID and timestamp without logging report contents or filter values.
- **Actual:** This route does not call the audit service; management create/update/delete/run methods also have no audit call.
- **Expected / actual:** Record actor, report/config or execution identifier, action and safe metadata (not contents/filter values) for saved execution and configuration/schedule changes; current route does not call the audit service.
- **Evidence:** `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/reporting/api/ReportManagementController.java` (`executeSaved`, create/update/delete/run); direct audit call is in `ReportingController.recordReportAccess` only.
- **Remediation:** Add safe audit events for saved execution and management mutations; identify scheduled system runs without logging report data; test expected audit calls.

Other access-control boundaries: report endpoints have `ADMIN`/`SUPPORT` class authorization, management endpoints require `ADMIN`, and saved/scheduled data is owner-scoped. Controller authorization tests passed in the focused unit run. Cross-account behavior, downloads, filter abuse, injection and actual permission combinations were not integration-tested.

## Scheduler and export findings

### OPS-01 — A queued execution reads the mutable current schedule definition

- **Severity:** MEDIUM
- **Affected:** Scheduled report execution and history.
- **Business impact:** Operators may receive a different report/configuration than the schedule run represented. **Financial impact:** A report may use changed filters/periods, confusing reconciliations; no loss was demonstrated. **Security impact:** No direct access bypass identified; stale permission is separately revalidated at run time.
- **Impact:** `executeRun` joins an execution row to the current schedule row and reads `s.report_id`, `s.configuration_json`, `s.preferred_format`, and `s.visible_columns_json`. If an administrator edits a schedule after a run is queued but before the worker reads it, the execution can use the new report/configuration while its execution row records the old `report_id`. History can therefore misdescribe the artifact and the requested period/configuration.
- **Reproduction:** Queue/claim a run, update the schedule before `executeRun` reads it, then compare execution `report_id` and output to the edited schedule.
- **Expected:** An immutable execution snapshot captured at queue/claim time, or a locked edit policy preventing changes while pending/running.
- **Actual:** Worker loads mutable schedule fields at execution time; no snapshot columns exist on the execution row.
- **Evidence:** `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/reporting/service/ReportManagementService.java` (`insertRun`, `executeRun`, `saveSchedule`); migration `V85__saved_and_scheduled_reports.sql`.
- **Remediation:** Persist report/config/format/columns/period snapshot on the execution row in the transaction that queues it; execute only that snapshot and add an edit-vs-claim concurrency integration test.

### OPS-02 — Synchronous export buffers the full result and file in memory

- **Severity:** MEDIUM (production impact unmeasured)
- **Affected:** CSV/XLSX/PDF/PRINT direct export; scheduled artifact generation.
- **Business impact:** Large reports can compete with gameplay and financial operations for heap, DB connections and query capacity. **Financial impact:** No incorrect calculation was demonstrated; service latency/downtime could delay operations. **Security impact:** Authenticated users can request costly exports; this is a resource-exhaustion surface, not an authorization bypass.
- **Impact:** `executeAll` accumulates as many as 100,000 row maps in an `ArrayList`; exporters then build another complete string/byte array or ZIP/PDF buffer. The 25 MB artifact check is after export generation and applies to scheduled artifacts, not direct exports. Execution concurrency is bounded, but the path is not streaming/bounded-memory and large results can increase heap and DB load.
- **Expected / actual:** Bounded-memory streaming or lower byte-based thresholds and async generation for large requests; actual code accumulates full rows and export bytes.
- **Evidence:** `ReportExecutionService.executeInternal`; `ReportCsvExporter.export`; `ReportDocumentExporter.xlsx/pdf/html`; `ReportManagementService.executeRun` artifact-size check.
- **Reproduction:** Request the largest allowed date range/page set as an authorized report user and export up to the 100,000-row ceiling; observe full row-list and output-buffer materialization. Heap/query impact was not measured in this review.
- **Remediation:** Add configurable record/byte ceilings before full materialization; stream where formats permit; route large direct exports through bounded asynchronous jobs; load-test concurrency before production limits are set.

Other scheduler evidence: MySQL `FOR UPDATE SKIP LOCKED`, a bounded report executor, per-schedule active-run guard, retry limit, artifact expiry and stale-run recovery are present by code inspection. Multi-instance behavior and interference with live game/payment jobs were not measured. Existing game/payment jobs were not altered by this review.

## Export verification

| Check | Status | Evidence / limitation |
|---|---|---|
| CSV quoting/formula mitigation | PARTIALLY VERIFIED | Exporter tests ran; runtime spreadsheet clients and all control-character cases were not tested. |
| XLSX structure/numeric cells | PARTIALLY VERIFIED | Exporter tests ran; decimal values are emitted as numeric XML only when runtime value is a `Number`; no independent spreadsheet application validation. |
| PDF/print | PARTIALLY VERIFIED | Exporter code/tests present; PDF is limited to 10,000 rows and ASCII fallback. Print HTML is escaped. No browser/PDF-reader validation. |
| Metadata and filtered completeness | PARTIALLY VERIFIED | Code adds name/description/period/timezone/timestamps/filter/summary metadata. No cross-format comparison against live report results. |
| Authorization/masking | FAIL for JSON response masking; export masking PARTIALLY VERIFIED | See SEC-01. Download access is owner-scoped and expiry-checked by code; no two-account test was possible. |
| File expiry / auditing | PARTIALLY VERIFIED | Cleanup and download audit code exist; DB migration/expiry integration test not run. |
| Large exports / performance | BLOCKED | No benchmark, heap measurement, query plan or concurrent load test executed. |

## Database and operational performance

**Measured performance:** None. No benchmark or query plan is claimed.
**Review by inspection:** Report requests use a semaphore (default maximum eight concurrent executions), 30-second read-only transactions, bounded page size and a 100,000-row export cap. Scheduled exports have a separate bounded executor (1 core / 2 maximum / queue 10) and stored artifacts have a 25 MB check and 30-day retention. These limits do not prove safe operation under production row widths, query plans or traffic.

No live MySQL schema/migration test, `EXPLAIN`, N+1 check against realistic data, connection-pool test, concurrent export test, or game/payment interference measurement was possible. Shared MySQL load remains a production risk until measured.

## Regression test results

| Suite/command | Result |
|---|---|
| Reporting + ledger focused Maven unit tests | PASS: **36 tests, 0 failures, 0 errors, 0 skipped** across 11 requested test classes (`ReportDocumentExporterTest`, `ReportScheduleCalculatorTest`, `ReportCsvExporterTest`, `ReportExecutionServiceTest`, `ReportRegistryTest`, both reporting controller authorization tests, and four ledger service/controller unit suites). |
| Admin lint | PASS: `npm run lint`, exit 0. |
| Admin Vitest suite | PASS: `npm test -- --run`, **63 test files, 366 tests passed**. |
| Admin production build | PASS, `npm run build` exit 0; Vite emitted a >500 kB chunk advisory. |
| Playwright reporting E2E | PASS: `npm run e2e -- tests/e2e/reporting-center.spec.ts`, **2 tests passed** (English and Amharic, Chromium). API calls were mocked; this is UI workflow/layout coverage only. |
| Full Maven suite / MySQL integration / financial fixture tests | BLOCKED: `MySqlIntegrationTest` requires `BINGO_MAVEN_MYSQL_URL`, username and password plus verifies a restricted disposable `bingo_maven_test` schema; those variables are absent. No mock result was substituted for financial integration verification. |
| Player app regression | NOT RUN; this review did not change Player code, but backend behavior was not exercised against the app. |
| Migration test | BLOCKED; V86 was not applied to an isolated database. |

Executed reporting checks had **404 passing tests** total (36 backend unit + 366 Admin Vitest + 2 mocked Playwright); this total excludes lint/build, which passed, and does not include blocked MySQL integration tests. No failures or errors occurred in the executed suites. The separate full backend integration/regression suite was not executed because its required isolated database credentials were unavailable.

## Release recommendation and required remediation

**NO-GO.** This meets the request's explicit stop condition: required financial integration and reconciliation tests remain unverified. There are also concrete access-masking and schedule-snapshot findings, while operational performance is not measured.

Before reconsidering release:

1. Fix SEC-01 and add role-based JSON response tests for both Admin and Support; extend API authorization and cross-account download/history tests.
2. Add audit events for saved report execution and reporting configuration/schedule changes without recording filter values or report contents.
3. Snapshot the full report definition/configuration on each scheduled execution; verify edit/claim races using isolated MySQL and multiple workers/instances.
4. Provision the approved disposable MySQL test database, apply all migrations including V86, and run synthetic exact-decimal scenarios for journals, wallets, deposits, withdrawals, tickets/refunds, prizes, rewards, reversals, failures, pending states and game cancellations.
5. Reconcile trial balance and wallet liabilities against authoritative ledger fixtures; prove deposits are not revenue and retention threshold is not commission; prove diagnostic reports do not mutate sources.
6. Execute Admin and backend E2E tests with real test-role accounts, export/download tests, DST/timezone cases, and Player smoke tests.
7. Measure query plans, heap, pool usage and game/payment latency under concurrent representative reporting/export loads; reduce limits or isolate read capacity if required.
8. Implement and verify remaining P0 report families before presenting this center as a complete financial reporting solution.

## Evidence files

- [Report catalog](REPORT_CATALOG.md)
- [Reporting architecture](REPORTING_ARCHITECTURE.md)
- [Financial report definitions](FINANCIAL_REPORTING_DEFINITIONS.md)
- [Operations runbook](REPORT_SCHEDULES_OPERATIONS.md)
- Backend implementation: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/reporting/`
- Admin implementation: `bingo-admin/src/features/reports/`
