# Reporting and Analytics Report Catalog

Inventory snapshot: 2026-12-15. “Existing” means an Admin Reports page report; “Partial” means supporting APIs or operational views exist but not a complete business report. “Available” means source data exists for a report design, not that a reporting endpoint currently exists. The inventory is based on repository source and migrations, not a live database or production certification. See the [data dictionary](REPORT_DATA_DICTIONARY.md) for source/field definitions and [financial definitions](FINANCIAL_REPORTING_DEFINITIONS.md) before interpreting financial values.

## Consolidated inventory

Status counts: **7 EXISTING, 6 PARTIAL, 20 AVAILABLE, 9 DATA GAP, 2 NOT APPLICABLE (44 total).** Candidate reports with essentially the same data and purpose are grouped as one report family; periods and dimensions should be filters/groupings, not duplicate products. Implementation status is updated as of 2026-12-15.

| ID | Report / family | Category | Status | Data availability | Complexity | Priority | Recommendation |
|---|---|---|---|---|---|---|---|
| RPT-001 | Support ticket activity and queue | Support | EXISTING | Ticket facts and current state | Low | P1 | Retain; add aging and category/assignee summaries after defining status-history limitations. |
| RPT-002 | Admin audit activity | Security | EXISTING | Recorded audit events only | Low | P0 | Retain; constrain metadata detail and exports to ADMIN. |
| RPT-003 | Game session activity | Games | EXISTING | Session, room and activity facts | Low | P1 | Retain; expose occupancy and lifecycle durations with clear definitions. |
| RPT-004 | Game financial performance | Finance/Games | EXISTING | Ticket/refund/settled prize/threshold proxy | Medium | P0 | Retain as operational; relabel retention as threshold and reconcile sales to ledger. |
| RPT-005 | Player verification activity | Players | EXISTING | Review history | Low | P1 | Retain; mask reason/identity detail by role. |
| RPT-006 | Deposit review activity | Payments | EXISTING | Deposit workflow and review timestamps | Low | P0 | Retain; distinguish submitted, matched, approved, credited and posted values. |
| RPT-007 | Prize credit activity | Prizes | EXISTING | Entitlements and settlement state | Low | P0 | Retain; add liability reconciliation and age bands. |
| RPT-008 | Dashboard operational snapshot and trends | Executive/Ops | PARTIAL | Current counts plus registration/support daily trend | Low | P1 | Clarify snapshot semantics; add bounded, verified daily business metrics. |
| RPT-009 | Ledger journal and account detail | Accounting | PARTIAL | Posted journal headers/lines | Medium | P0 | Expand into consistent account activity report with source drilldown and quality flags. |
| RPT-010 | Trial balance by account/currency/as-of | Accounting | PARTIAL | Ledger query exists; completeness/approval caveats | Medium | P0 | Preserve; require balanced journal and source-coverage controls in the presentation. |
| RPT-011 | Wallet-to-ledger liability reconciliation | Integrity | PARTIAL | Current wallet and ledger liability comparison | Medium | P0 | Preserve; show player/bucket/currency differences and evidence coverage. |
| RPT-012 | Ledger backfill preview / source coverage | Integrity | PARTIAL | Preview identifies unmappable sources and differences | Medium | P0 | Retain as read-only exception report; keep apply flow separate and gated. |
| RPT-013 | Withdrawal activity and outstanding obligation aging | Payments | AVAILABLE | Request, review, status, reasons, reference reservations | Medium | P0 | Build status/age and payable reconciliation; no false claim of bank settlement. |
| RPT-014 | Deposit lifecycle and processing aging | Payments | AVAILABLE | Claim, review, receiving account and verification records | Medium | P0 | Build stage timestamps, rejection reasons, aging and posted-credit reconciliation. |
| RPT-015 | Deposit statement evidence reconciliation | Payments | AVAILABLE | Statement entries, match/verification attempts and accounting journals | High | P0 | Build unmatched, duplicate, amount/currency and posting exceptions. |
| RPT-016 | Ticket sales and refund reconciliation | Sales | AVAILABLE | Tickets, session price snapshots, wallet transactions and ledger | High | P0 | Prefer posted ticket journals and reversal links; show snapshot-based estimates separately. |
| RPT-017 | Game cancellation and canceled-ticket reconciliation | Games/Finance | AVAILABLE | Session state, ticket refunds and wallet/ledger events | High | P0 | Build canceled session refund coverage and unresolved exceptions. |
| RPT-018 | Prize claims, unclaimed wins and outstanding entitlements | Prizes | AVAILABLE | Claims, deadlines, entitlements and settlement events | Medium | P0 | Build claim-state/aging and payable-to-wallet reconciliation. |
| RPT-019 | Wallet transaction history by player/type/bucket | Finance/Ops | AVAILABLE | Wallet transactions and current balances | Medium | P1 | Add ADMIN-only cross-player aggregate; restrict player drilldown and identifiers. |
| RPT-020 | Wallet adjustments and maker/checker exceptions | Integrity | AVAILABLE | Adjustment requests, approvals and journals | Medium | P0 | Report pending, rejected, posted and separation-of-duty violations. |
| RPT-021 | Wallet transfers and internal movement | Finance | AVAILABLE | Transfer records, wallet history and ledger | Medium | P1 | Separate internal transfers from external cash movement. |
| RPT-022 | Campaign/reward distribution and cost | Rewards | AVAILABLE | Campaign policy, grants, promo wallet and ledger | Medium | P1 | Report counts and ledger-posted cost; do not count configured value as expense. |
| RPT-023 | Signup/referral/deposit reward reconciliation and duplicate signals | Rewards/Risk | AVAILABLE | Reward grants, referral campaign data, device registrations and postings | High | P1 | Join by campaign/source; label device matches as indicators, not abuse findings. |
| RPT-024 | Player registration, account status and verification funnel | Players | AVAILABLE | User records and review history | Medium | P1 | Funnel can cover captured transitions only; define cohort and deduplicate by player. |
| RPT-025 | Player participation and ticket engagement | Players/Games | AVAILABLE | Ticket purchases linked to sessions/players | Medium | P2 | Use participation proxy; do not call it active-user or retention measurement. |
| RPT-026 | Game completion, cancellation and lifecycle duration | Games | AVAILABLE | Scheduled/start/end/state timestamps | Medium | P1 | Define completion and cancellation from state machine; compare scheduled vs actual. |
| RPT-027 | Game occupancy/capacity and public/private activity | Games | AVAILABLE | Ticket/capacity snapshots and private game membership/session links | Medium | P2 | Separate public/private denominators; avoid exposing invitees in aggregate reports. |
| RPT-028 | Draw cadence and winning-pattern distribution | Games | AVAILABLE | Draw timestamps and claim pattern | Medium | P2 | Report observed inter-draw intervals and validated claim patterns, not scheduler SLA. |
| RPT-029 | Current operational exceptions (overdue claims/stuck sessions) | Operations | AVAILABLE | Current session/claim records and existing job query logic | Medium | P1 | Make a current-state exception report; historical trend requires persisted snapshots. |
| RPT-030 | Private game policy/configuration history | Games/Governance | AVAILABLE | Private game policy history and audit/config records | Medium | P2 | Show effective versions and actors only where audit evidence exists. |
| RPT-031 | Duplicate payment references and reservation conflicts | Risk/Payments | AVAILABLE | Deposit reference constraints and withdrawal reservation/issue records | Medium | P0 | Surface conflicts and migration issues; do not expose full reference/account values. |
| RPT-032 | Authentication throttle/lockout indicators | Security | AVAILABLE | Aggregate throttle buckets and limited account login fields | Medium | P1 | Report counts by window/status; not a complete login or IP event history. |
| RPT-033 | Financial journal integrity exceptions | Integrity | PARTIAL | Journal headers/lines and source keys | High | P0 | Implemented line-less/unbalanced journal diagnostic; duplicate-source checks and expected-source coverage remain. |
| RPT-034 | Historical wallet/account balances | Accounting | DATA GAP | Current wallet balances; ledger historical basis incomplete until reconciled | High | P0 | Defer history claims until openings, coverage and effective-time policy are approved. |
| RPT-035 | Actual commission, recognized net revenue and profitability | Executive/Finance | DATA GAP | No approved commission mapping or complete operating cost basis | High | P0 | Do not calculate or label revenue/profit from current sales/retention proxies. |
| RPT-036 | Cash flow and external payment account settlement | Finance | DATA GAP | Deposit statement evidence partly available; no complete withdrawal bank settlement evidence | High | P0 | Add verified provider/bank statement linkage and account dimensions before claiming cash flow. |
| RPT-037 | DAU/WAU/MAU, retention cohorts and player funnel drop-off | Analytics | DATA GAP | Registration/current state and ticket participation only | High | P3 | Requires governed product-event/session telemetry and retention/privacy policy. |
| RPT-038 | Ticket purchase failures and idempotency conflicts | Risk/Ops | DATA GAP | Successful history and idempotency results do not form full failed-attempt telemetry | High | P2 | Add structured, privacy-safe failure events if business need is approved. |
| RPT-039 | Scheduler execution history, duration, retries and missed runs | Operations | DATA GAP | Spring job code and logs; no durable run record | Medium | P2 | Preserve backend scheduler; only add minimal persisted run evidence if needed. |
| RPT-040 | Support resolution SLA and status-transition history | Support | DATA GAP | Current status and timestamps, no complete transition/SLA target history | Medium | P2 | Define SLA calendar and capture transitions before reporting resolution performance. |
| RPT-041 | Responsible gaming limits/exclusion monitoring | Player safety | DATA GAP | No verified limits/exclusion source was found in reviewed migrations/domain | High | P3 | Not reportable until policy and records exist; do not infer from account state. |
| RPT-042 | Email/notification delivery outcomes and API performance/availability | Technical Ops | DATA GAP | Notification sending/config and health endpoints exist; no complete persisted delivery/latency telemetry | High | P3 | Requires telemetry definitions and retention; health indicator is not uptime history. |
| RPT-043 | Legacy agent/float reporting | Legacy | NOT APPLICABLE | Agent module removed by V59 and residual roles by V67 | — | — | Exclude from current product; historical work only if separately authorized. |
| RPT-044 | Statutory income statement/balance sheet | Accounting | NOT APPLICABLE | Current ledger chart and posting map explicitly draft; statutory approval absent | — | — | Do not present as statutory statements until Finance-approved accounting model and evidence. |

Counts are report families, not report variants.

## Shared specification for report APIs and UX

These are recommendations, not current behavior. Each report should define the following before implementation:

| Specification field | Recommended contract |
|---|---|
| Date bounds | `from` inclusive, `to` exclusive; ISO-8601 instant; reject reversed or excessive ranges. Existing `ReportRangeValidator` limits selected APIs to 366 days. |
| Date basis | Explicit per report: e.g. session `started_at`, deposit submission/review/posting, withdrawal request/completion, journal `posted_at`, ticket purchase/refund. Never silently switch between event and posting time. |
| Timezone | Keep event storage canonical; provide declared business timezone for grouping. Dashboard response already returns `businessTimezone`; define it consistently. |
| Filters/grouping | Currency and status where relevant; stable IDs; only dimensions backed by an authoritative field. Default grouping daily for operational periods; monthly/annual are range/group choices. |
| Sorting/paging | Stable deterministic ordering with bounded page size and total/continuation semantics. Avoid loading up to 100,000 records into browser memory for large exports. |
| Calculations | Decimal money per currency; never combine currencies without explicit FX source/rate/time. Distinguish count, requested, approved, credited, posted and settled amounts. |
| Drilldown | Aggregate to authorized detail endpoint; apply same permissions and record-level privacy rules. |
| Export | CSV formula-safe, bounded or streamed, masked, permission-checked and auditable. Do not export unrestricted identity, account, reference, audit metadata, messages or notes. |
| Chart | Time series for trends; stacked status bars for workflows; waterfall/bridge only for reconciled source-to-posting flows; exception table for controls. |

## Existing API/UI evidence

Primary implementation evidence: `bingo-admin/src/features/reports/ReportsPage.tsx`, `bingo-admin/src/api/admin.ts`; backend controllers `feature/admin/controller/AdminReadController.java`, `AdminGamePerformanceReportController.java`, `AdminPlayerVerificationController.java`; `feature/support/controller/AdminSupportController.java`; `feature/wallet/controller/AdminDepositController.java`; `feature/game/controller/AdminGameController.java`; `feature/accounting/controller/AdminFinancialLedgerController.java`. API authorities are declared with Spring `@PreAuthorize`; retain them as the source of access control, not UI visibility alone.

Report DTO evidence: `AdminGamePerformanceReportResponse`, `DepositReportResponse`, verification/report DTOs, support ticket summary, prize-entitlement report DTO, and accounting query DTOs in the corresponding `feature/*/dto` packages. Actual status/date semantics must be checked in service/repository queries when implementing each report.

## Shared reporting executor implementation

The following existing reports are executable through `POST /api/v1/admin/reporting/reports/{reportId}/execute` and exportable through `/export`, in addition to their retained legacy endpoints: RPT-001 support tickets, RPT-002 admin audit activity, RPT-003 game session activity, RPT-004 game financial performance, RPT-005 player verification activity, RPT-006 deposit review activity, and RPT-007 prize entitlement activity. The executor applies registry role checks, bounded server paging, date-range validation, complete filtered row counts, CSV formula neutralization and sensitive-column redaction. CSV exports include all filtered rows up to 100,000 and are audited. Report execution/export audit metadata records date range, report ID, filter names and row count; filter values are not copied into audit metadata.

RPT-033's line-less/unbalanced journal diagnostic remains available at its finance ledger endpoint and is registered as catalog metadata, but is not exposed through this shared executor because it currently has no date-range filter. Other proposed report families below remain unimplemented through the executor unless they have a separate current endpoint.

## Endpoint, permissions and report-specific specification

For AVAILABLE and DATA GAP families, routes below are proposals following current `/api/v1/admin` conventions; they do not exist unless marked current. Domain names in the data-source column refer to the dictionary above. Common recommended fields, date bounds, grouping, stable paging, chart and export rules are in the preceding section and dictionary.

| ID | Current endpoint or proposed route | Access target | Core output / filters / date basis |
|---|---|---|---|
| RPT-001 | Current `GET /api/v1/admin/support/tickets/report` | ADMIN, SUPPORT | Ticket ID/number, category, priority/status, assignee, linked type/ID, created/updated; date `createdAt`, query/status. Mask requester identifiers; no message/internal note content in aggregate. |
| RPT-002 | Current `GET /api/v1/admin/reports/audit-activity` | ADMIN | Actor/action/target/reason/operation/time; date created, actor/action/target filters; metadata excluded from export. |
| RPT-003 | Current `GET /api/v1/admin/reports/sessions` | ADMIN, SUPPORT | Session/room/state, scheduled/start/end, ticket/draw/win counts, price/capacity snapshots; date range and query/state. |
| RPT-004 | Current `GET /api/v1/admin/reports/game-performance` | ADMIN | Session/currency, net ticket/sales, settled prize and required-retention threshold; date actual start, query/currency/state. Never label threshold as commission. |
| RPT-005 | Current `GET /api/v1/admin/player-verifications/report` | ADMIN, SUPPORT | Player/reviewer/status/reason/review time; date review time, status/player filters; mask reason and player ID in broad export. |
| RPT-006 | Current `GET /api/v1/admin/deposits/report` | ADMIN, SUPPORT | Deposit/player/status/submitted and calculated amounts/submitted, verified, reviewed times; date submitted, query/status; mask reference/account data. |
| RPT-007 | Current `GET /api/v1/admin/prize-entitlements/report` | ADMIN | Claim/session/ticket/player, type/status/settlement path/amount/currency/operation and created/settled times; date created, status/session/currency filters; mask player details. |
| RPT-008 | Current `/api/v1/admin/dashboard/metrics`, `/dashboard/trends` | ADMIN, SUPPORT | Snapshot and registration/support daily points; trends `days` 7–90. Explicit generated time/timezone; no revenue. |
| RPT-009 | Current `/api/v1/admin/finance/ledger/journals`, `/journals/{id}` | ADMIN | Journal/source/event/account/currency/debit/credit/posted time; date posted, account/source/currency filters; no sensitive audit JSON. |
| RPT-010 | Current `/api/v1/admin/finance/ledger/trial-balance` | ADMIN | Account/currency debit, credit, net as-of; filter currency, synthetic-only, cutoff and timezone. |
| RPT-011 | Current `/api/v1/admin/finance/ledger/wallet-reconciliation` | ADMIN | Player/bucket/currency wallet vs ledger liability and variance; current point-in-time; mask player identifiers in exports. |
| RPT-012 | Current `/api/v1/admin/finance/ledger/backfill/report` | ADMIN | Source coverage/unmappable events/wallet differences; preview only, no write; apply routes are not report APIs. |
| RPT-013 | Proposed `GET /api/v1/admin/reports/withdrawals` | ADMIN finance; SUPPORT only existing workflow scope | Request/status/age/reason/amount/payable/release/payout evidence; date requested or completed selected explicitly; status/currency/provider filters; mask destination/reference. |
| RPT-014 | Proposed `GET /api/v1/admin/reports/deposit-lifecycle` | ADMIN finance; SUPPORT workflow scope | Claim stages and amounts/timestamps/rejection; date submitted/approved/posted selected explicitly; status/account/currency filters; mask references. |
| RPT-015 | Proposed `GET /api/v1/admin/reports/deposit-reconciliation` | ADMIN finance | Statement-entry ↔ claim ↔ journal match, amount/currency/age exceptions; date statement or posting selected; account/match status; mask reference. |
| RPT-016 | Proposed `GET /api/v1/admin/reports/ticket-sales` | ADMIN finance | Ticket/tender/revenue/reversal totals and drilldown; date purchase or journal posting; session/room/type/currency; separate estimated snapshots. |
| RPT-017 | Proposed `GET /api/v1/admin/reports/cancelled-game-reconciliation` | ADMIN finance | Canceled session tickets, refund amount/count, unrefunded/duplicate exceptions; date cancellation/refund; currency/room/status. |
| RPT-018 | Proposed `GET /api/v1/admin/reports/prize-obligations` | ADMIN finance; SUPPORT limited claim workflow | Claim/entitlement state, due age, payable, settlement/reversal; date entitlement/settlement; currency/session/status; mask player. |
| RPT-019 | Proposed `GET /api/v1/admin/reports/wallet-transactions` | ADMIN finance | Transaction/type/bucket/amount/reference/player; date transaction created; type/currency/player; mask player/reference on export. |
| RPT-020 | Proposed `GET /api/v1/admin/reports/wallet-adjustments` | ADMIN finance; SUPPORT existing request scope | Request/approval/posting amount, status, maker/checker, variance; date created/posted; status/currency; redact notes as needed. |
| RPT-021 | Proposed `GET /api/v1/admin/reports/wallet-transfers` | ADMIN finance | Sender/recipient/amount/currency/status/paired posting; date transfer; currency/status; mask both players. |
| RPT-022 | Proposed `GET /api/v1/admin/reports/reward-distribution` | ADMIN | Campaign/grant counts, awarded vs posted amount, type/status; date grant/posting; campaign/type/currency. |
| RPT-023 | Proposed `GET /api/v1/admin/reports/reward-reconciliation` | ADMIN | Signup/referral/deposit grant source, posting and duplicate device indicator; date grant; campaign/source/status; label indicator, not abuse conclusion. |
| RPT-024 | Proposed `GET /api/v1/admin/reports/player-registration-funnel` | ADMIN; SUPPORT aggregate-only if approved | Registration/current account state/review status; cohort registration date; verification/account filters; mask identities. |
| RPT-025 | Proposed `GET /api/v1/admin/reports/player-participation` | ADMIN | Distinct ticket buyers, tickets and games; date ticket purchase; public/private/session/currency. This is activity proxy, not MAU. |
| RPT-026 | Proposed `GET /api/v1/admin/reports/game-lifecycle` | ADMIN, SUPPORT summary | Scheduled/actual start/end/state/durations; date scheduled/start/end explicitly; room/state/type. |
| RPT-027 | Proposed `GET /api/v1/admin/reports/game-occupancy` | ADMIN | Tickets/capacity and occupancy ratio `ticketCount / capacitySnapshot` when capacity > 0; date session start; public/private/room. |
| RPT-028 | Proposed `GET /api/v1/admin/reports/draw-patterns` | ADMIN | Draw sequence intervals and validated claim pattern counts; date draw/session start; room/state/pattern. Do not claim scheduler SLA. |
| RPT-029 | Proposed `GET /api/v1/admin/reports/operational-exceptions` | ADMIN, SUPPORT limited operational scope | Current overdue claims/stuck sessions and age; current state evaluated at generation time; type/state/session filters. Historical trend requires snapshots. |
| RPT-030 | Proposed `GET /api/v1/admin/reports/private-game-policy-history` | ADMIN | Policy version/effective interval/actor/change summary; date effective; policy/game filters; omit private player invite details. |
| RPT-031 | Proposed `GET /api/v1/admin/reports/payment-reference-exceptions` | ADMIN finance | Duplicate/conflicting normalized reference, source IDs/status; date observed/created; provider/status; never export raw references. |
| RPT-032 | Proposed `GET /api/v1/admin/reports/auth-throttle` | ADMIN security | Bucket counts/window/locked counts; date bucket window; aggregate dimensions only; hashed key never exposed. |
| RPT-033 | `GET /api/v1/admin/finance/ledger/integrity/unbalanced-journals` | ADMIN | Line-less/unbalanced posted journals; optional currency; stable page of details and total count over the complete filtered result. No date filter yet. Does not assess source completeness, duplicate source keys, or reversals. |
| RPT-034 | Proposed route only after historical basis exists: `/api/v1/admin/reports/historical-balances` | ADMIN finance | Account/player/currency as-of balance; date cutoff; requires complete openings/postings; otherwise suppress output. |
| RPT-035 | Do not expose until policy/model exists: `/api/v1/admin/reports/revenue` | ADMIN finance | Approved revenue/commission accounts only; period/currency; date recognition/posting; currently unavailable. |
| RPT-036 | Proposed only after settlement evidence: `/api/v1/admin/reports/cash-movements` | ADMIN finance | Matched external inflow/outflow by account/provider; date settlement; currency/account/match status; currently incomplete. |
| RPT-037 | Proposed only after telemetry: `/api/v1/admin/reports/player-engagement` | ADMIN product analytics | DAU/WAU/MAU/cohorts/funnel; event-time and declared identity/session rules; currently unavailable. |
| RPT-038 | Proposed only after durable failure capture: `/api/v1/admin/reports/payment-failures` | ADMIN finance/ops | Attempts and failure reason category, idempotency conflict counts; date attempt; no raw request secrets. |
| RPT-039 | Proposed only after durable run records: `/api/v1/admin/reports/scheduler-runs` | ADMIN ops | Job/start/end/duration/outcome/retry/trigger; date started; current job execution history unavailable. |
| RPT-040 | Proposed only after transition/SLA capture: `/api/v1/admin/reports/support-sla` | ADMIN, SUPPORT team aggregates | Ticket transition/resolution duration, aging and workload; date created/resolved; SLA calendar/status/category/assignee. |
| RPT-041 | No route until policy/source exists | ADMIN safety roles to be defined | Exclusion/limit state/events; date effective; unavailable in reviewed model. Define privacy and policy before capture. |
| RPT-042 | Proposed only after telemetry: `/api/v1/admin/reports/technical-telemetry` | ADMIN ops/security | Notification result, API latency/error and availability measures; date emitted; current persisted coverage incomplete. |
| RPT-043 | No current route | Not applicable | Legacy agent/float output excluded; V59/V67 removed module/roles. |
| RPT-044 | No current route | Not applicable until approved | Statutory statement output excluded until Finance-approved model and reporting obligations. |

Recommended output columns and filters in these rows are a design contract to confirm with domain owners. They do not assert current response DTO fields for proposed routes.

## Complexity guide

- **Low:** a bounded query over one domain with established API and no reconciliation logic.
- **Medium:** joins across established records, aggregation, permissions/masking, or explicit date/status semantics.
- **High:** accounting-grade source-to-journal reconciliation, incomplete external evidence, approved policy definitions, or new governed telemetry/schema.

## Priority definitions

- **P0:** financial integrity, reconciliation and critical operational controls.
- **P1:** daily operations.
- **P2:** management reporting and analytics.
- **P3:** advanced reports requiring additional data or infrastructure.
