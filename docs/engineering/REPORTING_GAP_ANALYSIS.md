# Reporting and Analytics Gap Analysis

**Assessment basis:** repository source and migrations reviewed 2026-12-15. This is a read-only architecture and business-data assessment; it does not certify ledger balances, Finance policy, or production behavior. Findings below describe checked-in capability, not a live database.

## Executive summary

The React Admin `/reports` page exposes seven report types. Backend reporting is distributed across Admin controllers and operational screens rather than a common reporting API. Additional existing read APIs cover dashboard snapshots, ledger journals, trial balance, wallet reconciliation, and a ledger-backfill preview. This is a useful foundation for an Analytics Center, but it is not yet a unified center with saved report definitions, consistent dimensions, exports, groupings, or scheduled delivery.

The source contains useful transaction-level data for deposits, withdrawals, tickets/refunds, claims/prizes, promotional grants, wallet adjustments/transfers, audit events, and sessions. Flyway V81 adds a double-entry ledger and V84 audited backfill plans. The ledger documentation calls its mapping a draft and explicitly says it is not Finance approval or production release authorization. Therefore the journal and wallet-reconciliation views are operational controls; they are not, by themselves, approved statutory statements or proof of bank settlement.

Classification totals in the catalog: **44 report families** — 7 EXISTING, 5 PARTIAL, 21 AVAILABLE from current data, 9 DATA GAP, and 2 NOT APPLICABLE. Several families intentionally combine candidate variants that should be filters or drilldowns, not separate reports. Priorities are planning guidance, not a product commitment.

## Verified current surface

### Admin reports

`bingo-admin/src/features/reports/ReportsPage.tsx` and `bingo-admin/src/api/admin.ts` expose these seven report types:

| Existing report | API | Evidence and scope |
|---|---|---|
| Support ticket activity | `GET /api/v1/admin/support/tickets/report` | `AdminSupportController`; filtered by required `from`/`to`, optional query/status; ADMIN and SUPPORT. Rows include ticket identity, category, priority/status, assignment, linked entity and timestamps. |
| Admin audit activity | `GET /api/v1/admin/reports/audit-activity` | `AdminReadController`; ADMIN only. Actor/action/target/reason/operation/time; details expose metadata JSON through a separate detail API. |
| Game session activity | `GET /api/v1/admin/reports/sessions` | `AdminReadController`; ADMIN and SUPPORT. Session/room/state, scheduled and actual lifecycle timestamps, ticket/draw/win counts, price/prize/capacity snapshots. |
| Game financial performance | `GET /api/v1/admin/reports/game-performance` | `AdminGamePerformanceReportController` and `AdminGamePerformanceReportService`; ADMIN only. Start-time filtered operational summary; net tickets/sales, settled prize amounts, and required-retention threshold. It does not calculate actual platform commission. |
| Player verification activity | `GET /api/v1/admin/player-verifications/report` | `AdminPlayerVerificationController`; ADMIN and SUPPORT. Review status, reason, reviewer and review time. |
| Deposit review activity | `GET /api/v1/admin/deposits/report` | `AdminDepositController`; ADMIN and SUPPORT. Submitted/calculated amounts and review timestamps/status. |
| Prize credit activity | `GET /api/v1/admin/prize-entitlements/report` | `AdminGameController`; report endpoint explicitly ADMIN only. Entitlement/claim/session/ticket/player, amount/currency, settlement path/status and timestamps. |

The page supports date ranges and report-specific query/status filters, not a general group-by builder. It paginates at 100 rows, gathers up to 100,000 for client-side CSV, previews 15 rows, and escapes formula-like CSV cells. Date bounds are converted to canonical Gregorian/ISO instants; the report interval is exclusive at `to`. These controls and export limits should remain explicit in a redesigned center.

### Existing supporting APIs (not all are Reports-page reports)

- `AdminReadController`: `/dashboard/metrics`, `/dashboard/trends`, sessions and audit APIs. Metrics are an operational snapshot (active players, open reviews/claims, sessions, wallet balance, pending withdrawals, support queue); trends are registrations and support tickets, with days limited to 7–90. They do not provide revenue/profit KPIs.
- `AdminFinancialLedgerController`: `/api/v1/admin/finance/ledger/journals`, `/journals/{id}`, `/trial-balance`, `/wallet-reconciliation`, and `/backfill/report`. All are ADMIN-only. These are report-like read views; applying a backfill is a separately protected write and outside this assessment.
- Player-specific admin activity APIs expose wallet transactions, deposits, tickets, support tickets and (ADMIN-only) claims. These are detail views, not cross-player aggregate reports.
- Other operational list/review APIs cover withdrawals, deposit statement entries and verification attempts, grants, campaigns, reward history, claims and unclaimed wins. Their presence does not mean equivalent date-aggregated report UX exists.

### Source-of-truth map

| Process | Authoritative current records | Reporting caveat |
|---|---|---|
| Account and verification | `users`, `player_verification_reviews` | Current user row is current state; review rows supply review history. Do not infer login activity from active/inactive state. |
| Cash/promotional wallet | `wallets` current balances; `wallet_transactions` event history | Journal liability lines are the accounting counterpart when posted. Legacy history is not external cash evidence. |
| Deposit workflow | `deposit_claims`, receiving-account configuration, statement entries, verification attempts, deposit accounting journals | Submitted amount, calculated wallet credit, matched statement evidence, approved posting and journal are distinct facts. |
| Withdrawal workflow | `wallet_withdrawal_requests`, reference reservations, wallet transactions and ledger journals | A request/approval is not proof of completed external payout; do not equate a reference string with bank confirmation. Mask destination details. |
| Ticket and game | `bingo_sessions`, `bingo_tickets`, `bingo_draw_events`, `bingo_win_claims`, `bingo_prize_entitlements`, related wallet transactions/ledger journals | Snapshot price is not necessarily actual tender split; canceled/refunded tickets must be reconciled to reversal evidence. |
| Rewards/campaigns | promotional campaign/reward policy and grant records, wallet transfers, device registrations | Grants record awards; use wallet/journal postings for recognized costs and balances. Device signals are an abuse indicator, not proof. |
| Private games/progress | private-game, invitation/member, challenge claim and leaderboard records | Separate from public-room sessions; verify access scoping before exposing member-level data. |
| Audit and support | `audit_log_entries`, support tickets/messages/internal notes | Audit metadata may contain sensitive operational content; ticket message bodies and internal notes need stricter access than aggregates. |
| Authentication | `authentication_attempt_buckets`, admin last-login fields, audit/security events where emitted | Bucket table is a throttle mechanism (keyed hash/counters/window/lock), not a full immutable login event stream. |
| Scheduled operations | backend `@Scheduled` jobs and log output | There is no durable job-run history table in the reviewed job implementation. Logs are not an analytics dataset. |

Key schema evidence includes migrations V1–V3, V6–V12, V19, V23, V25, V35, V40–V41, V48, V54–V60, V61–V69, V72–V86. `V59__drop_agent_module.sql` removes the legacy agent module; this catalog excludes agent reporting.

## Gaps and constraints

1. **No unified semantic/report layer.** Existing APIs have report-specific filters and DTOs. There is no shared metric catalog, dimension contract, saved view/grouping model, or consistent cross-domain export endpoint.
2. **Financial authority is incomplete.** `docs/finance-ledger.md` labels the account/posting mapping a draft. The chart is not Finance-approved; ledger backfill preview can identify missing/ambiguous source evidence. Actual external cash settlement and bank/provider statement matching are not comprehensively represented for withdrawals. No reliable commission, net revenue, or profitability definition is implemented.
3. **Player engagement telemetry is sparse.** Registration and current active state exist, but durable app-session/heartbeat or event analytics needed for DAU/WAU/MAU, retention cohorts, feature engagement, and funnel drop-off are not established by the reviewed schemas. The active-player-session migration must not be treated as product analytics without checking its lifecycle/retention semantics.
4. **Operational history is not complete.** Scheduler jobs emit logs but no durable run/outcome/duration/retry history. Support tickets have current status/update timestamps but no complete status-transition/SLA event ledger. App errors/API latency/availability require telemetry not demonstrated in the report source.
5. **Security event coverage is partial.** Admin last-login tracking and authentication throttling exist, but throttle buckets are not a full event log; permission/config change reporting only works for events actually captured in audit records. Do not claim complete read-access monitoring.
6. **Historical balances require proven opening balances and posted ledger history.** Current wallet balances are available. Reliable historical account balances require complete journal coverage, timezone policy and approved openings; old transaction data or a partial backfill cannot be presented as reconciled history.
7. **Sensitive-data exposure needs deliberate controls.** Withdrawal destination/account/phone, deposit references and statement data, phone numbers, identity/verification reasons, player-level financial history, support content and audit metadata require purpose-based access, masking, export restrictions and audit logging.

## Client apps, tests and observability reviewed

- The Flutter Player README describes the app as a client of backend REST/WebSocket APIs; the backend is authoritative for player/game state. A repository search for common analytics/telemetry SDKs and event instrumentation did not find a Player product-event pipeline. Existing Flutter tests cover UI, localization, navigation, preferences, notifications and formatting; they are not engagement analytics storage.
- React Admin `ReportsPage.test.tsx` and `bingo-admin/src/api/admin.test.ts` cover report UI/API client behavior. Backend tests include `AdminReadServiceTest`, `AdminGamePerformanceReportServiceTest`, `AdminPlayerVerificationServiceTest`, `FinancialLedgerQueryServiceTest`, `FinancialLedgerBackfillServiceTest`, `FinancialLedgerBackfillParityIntegrationTest`, `ReportRangeValidatorTest`, plus authorization/game and wallet integration tests. These provide implementation coverage points; this assessment did not execute them or certify test results.
- `GameScheduledJobs` has two in-process scheduled methods. The live draw sweep emits a log only when work counts are nonzero; the overdue-win job logs current counts. There is no durable job-run history in the job implementation. `ApplicationHealthIndicator.health()` returns `UP`; it is not an availability history. A search found no Micrometer registry/timer/counter integration in examined backend source, so API performance metrics are not evidenced by this code review.

## Recommended Reporting Center shape

- Keep report computation close to the existing Spring Boot domain services and MySQL records. Do not introduce a separate reporting deployment, new batch framework, or scheduler architecture.
- Build P0 read-only controls first: source-to-journal coverage, journal balance/duplicate/missing-source exceptions, wallet-to-ledger liabilities, deposit evidence/posting reconciliation, withdrawal obligation/reference reconciliation, prize payable/settlement reconciliation, and canceled-ticket refund reconciliation.
- Standardize common parameters: `from` inclusive, `to` exclusive; explicit date basis; currency; timezone; stable sort; bounded paging; status/entity filters; role checks at API and UI. Define report-specific date bases in the catalog.
- Provide aggregate-first views; drill into record details only for roles that already have domain permission. Keep exports bounded, CSV-injection-safe, masked and auditable.
- Distinguish operational workflow values from posted accounting values. Label unapproved mappings and incomplete historical evidence directly in any financial UI.
- Preserve current Spring `@Scheduled` jobs. If an execution history is later required, add narrowly scoped durable run records in the existing backend only after separate approval; do not adopt Spring Batch/Quartz or a reporting service for this task.

## Evidence limits and verification

This assessment uses repository code, checked-in Flyway files and docs. No production database, external bank statement, deployment telemetry, or live service was queried. “AVAILABLE” means the repository includes source records sufficient to design a report, not that an aggregate endpoint exists or that historical completeness has been proven. The consolidated report inventory and implementation metadata are in [Report Catalog](REPORT_CATALOG.md); source fields are in [Data Dictionary](REPORT_DATA_DICTIONARY.md); financial semantics are in [Financial Reporting Definitions](FINANCIAL_REPORTING_DEFINITIONS.md); sequencing is in [Implementation Roadmap](REPORT_IMPLEMENTATION_ROADMAP.md).
