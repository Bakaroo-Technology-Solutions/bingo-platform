# Reporting Center Implementation Roadmap

This is a recommended sequence based on repository evidence, not an approval to change application behavior or accounting policy. See the [gap analysis](REPORTING_GAP_ANALYSIS.md), [catalog](REPORT_CATALOG.md), [data dictionary](REPORT_DATA_DICTIONARY.md) and [financial definitions](FINANCIAL_REPORTING_DEFINITIONS.md).

## Delivery update — 2026-12-15

Implemented the ADMIN-only, read-only RPT-033 journal line integrity slice at `GET /api/v1/admin/finance/ledger/integrity/unbalanced-journals`. It flags journals with no lines and journals whose exact decimal debit and credit totals differ; it supports optional currency filtering, bounded paging, and a total count over the full filtered set. The report is registered in the reporting catalog as a legacy-endpoint report. It performs no financial writes. Successful ledger report executions now audit actor, report ID, safe scope and complete result count. Isolated MySQL integration coverage was added for missing lines, unbalanced amounts, balanced exclusion, currency isolation, and totals beyond the visible page; it was not executable in this workspace because the required disposable MySQL connection variables were unavailable. This is a partial RPT-033 implementation; it does not test source completeness, duplicate source keys, or reversal equivalence. No financial CSV export route was added.

Validation run: `mvn -q '-Dtest=FinancialLedgerQueryServiceTest,ReportRegistryTest,FinancialLedgerServiceTest,AdminFinancialLedgerControllerAuditTest' test` — **15 tests, 0 failures, 0 errors**. The newly added MySQL integration test compiled with the test sources but was not executed. `git diff --check` passed for tracked changes.

No other financial report family in the approved catalog is marked implemented by this delivery. Existing ledger journal, trial balance and wallet reconciliation endpoints remain the previously documented partial facilities. Revenue/commission, historical account balances, verified external cash movement, full source-to-posting reconciliations, and statutory statements remain unavailable or unsupported as catalogued.

## Shared catalog executor update — 2026-12-15

RPT-001 through RPT-007 now execute through the shared reporting API using the existing domain services/repositories and their established date/status definitions. This does not replace the existing Reports page endpoints. The report executor returns the complete filtered row count and totals for the full result where the source provides them; export pages through the complete result in one read-only transaction, rejects over 100,000 rows, neutralizes formula cells, redacts metadata-marked sensitive columns, and writes execution/export audit events with filter names rather than filter values. Game financial performance accepts a currency filter and server-side ordering over its supported start-time/currency fields.

No new scheduler history, payment-failure telemetry, player activity/retention events, support transition history, responsible-gaming data, bank settlement evidence, or approved revenue/commission model was added. The current scheduler report data remains limited to the two documented `@Scheduled` jobs and live operational state; there is no durable run history. Those report families remain data gaps or proposed work, not implemented reports.

## Principles

- Implement in the existing Spring Boot backend, MySQL and React Admin; keep report reads close to domain services and permissions.
- Preserve existing backend Spring `@Scheduled` jobs. Do not add Spring Batch, Quartz, a reporting service or another deployment component.
- Treat ledger draft status and missing evidence as first-class. Finance owners must approve definitions before money metrics are labeled accounting-grade.
- Define grain, currency, timezone and event-vs-posting date basis. Use `from` inclusive and `to` exclusive.
- Enforce permissions in services/controllers; UI visibility is not authorization.
- Prefer paged aggregates and bounded drilldowns; mask player/payment/audit/support data in exports.

## Phases

| Phase | Priority | Scope | Dependencies / acceptance evidence | Complexity |
|---|---|---|---|---|
| 0. Definitions/access baseline | P0 | Approve report date fields, timezone, status mappings, financial vocabulary, currency, roles and masking. | Finance/Ops/Support/Security definitions; verify deployed schema and `@PreAuthorize`; no behavior change until separately approved. | Medium |
| 1. Financial integrity controls | P0 | Journal/source coverage; balance/duplicate/missing-posting exceptions; wallet liability; deposit evidence-to-credit; withdrawal reserve/reference; prize payable-to-wallet; canceled-ticket refund reconciliation. | V81/V82 ledger and workflow sources. Each exception links source/journal; currencies separate; no report writes or unexplained balancing entries. | High |
| 2. Daily operations/current reports | P1 | Improve existing seven; deposit/withdrawal aging; support workload; verification queue; current overdue claims/stuck sessions; player account/participation summaries. | Preserve role boundaries; label current state vs history. | Medium |
| 3. Management views | P2 | Daily/weekly/monthly aggregation for games/tickets/campaigns/operations; capacity; scheduled-vs-actual; draw cadence; public/private summaries. | Define grain/timezone; use session/ticket snapshots; no unsupported retention/revenue claims. | Medium |
| 4. Data capture gaps | P3 | If approved: durable job-run evidence, support transitions/SLA targets, product session/event telemetry, payment failure events, external settlement references and notification outcomes. | Define privacy/retention/purpose first. Keep minimal additions in existing backend; no separate framework. | High |
| 5. Advanced analytics | P3 | Cohorts, DAU/WAU/MAU, funnel drop-off, financial statements and profitability only after reliable events and Finance-approved model. | Demonstrate coverage/reconciliation, approved costs/FX/tax recognition and governance. | High |

## Recommended order from catalog

P0: RPT-011 wallet/ledger reconciliation; RPT-012 source coverage; RPT-033 journal integrity; RPT-015 deposit evidence/posting; RPT-013 withdrawal obligations; RPT-018 prize obligations; RPT-016/017 ticket and cancellation refunds; RPT-020 adjustments/separation of duties; RPT-031 reference duplicates. Then strengthen RPT-004, RPT-006 and RPT-007 with evidence labels.

P1: RPT-001 support; RPT-003 sessions; RPT-005 verification; RPT-008 dashboard; RPT-014 deposit lifecycle; RPT-024 player funnel; RPT-026 game lifecycle; RPT-029 current exceptions.

P2: RPT-019/021 wallet movements; RPT-022/023 promotions; RPT-025 participation; RPT-027 occupancy; RPT-028 draw/pattern stats; RPT-030 private policy history; RPT-032 security throttle; RPT-039 after run telemetry; RPT-040 after support transitions.

P3 remains gated by new data/policy: RPT-034 historical balances, RPT-035 commission/profitability, RPT-036 complete cash flow, RPT-037 engagement retention, RPT-038 failures, RPT-041 responsible gaming, and RPT-042 technical telemetry. RPT-044 is NOT APPLICABLE until statutory obligations and an approved accounting model are established.

## Delivery slices

1. Organize navigation into Operations, Finance, Games, Players, Risk/Audit and Technical Operations. Show availability labels and metric definitions; use filters/groupings instead of duplicate reports.
2. Standardize pagination, dates, timezone and sort while keeping report-specific filters and authorization. Bound request ranges and export size.
3. P0 APIs return aggregate totals and exception records with source ID, event/posting times, currency and quality classification. Keep finance access ADMIN-only unless explicit policy grants otherwise.
4. Reconciliation stays read-only; corrections use controlled workflows. Keep ledger backfill apply separately gated.
5. Exports are formula-safe, masked, bounded/streamed, permission-checked and auditable.
6. Label every dashboard tile as point-in-time, event-period or posting-period; don't mix bases silently.

## Validation required for each release

- Verify actual source tables/entities, joins, grain and query plan against deployed migration and representative records.
- Obtain Finance approval for money recognition, account mapping, opening balances and reconciliation interpretation.
- Test date edges/timezone grouping, stable paging, currency isolation, reversals, duplicates and missing records.
- Test API role authorization directly, masking and export redaction; UI tests alone are insufficient.
- Implement test cases in the [data dictionary](REPORT_DATA_DICTIONARY.md); none were added or run in this documentation assessment.
- Document query bounds and cost. Add indexes only with query evidence and a separate implementation change.
- Reconcile each aggregate to its drilldown without join multiplication.

## Architecture and operation

Jobs are in `feature/game/service/GameScheduledJobs.java` and documented in `docs/runbooks/scheduled-jobs.md`. Preserve this Spring scheduling model. Durable job execution history and scheduled report delivery are not established. If later required, define minimal backend-owned run records and ownership in a separate approved change; do not introduce a batch framework or infrastructure component.
