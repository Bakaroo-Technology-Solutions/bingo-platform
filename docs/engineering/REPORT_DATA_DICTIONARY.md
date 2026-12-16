# Reporting Data Dictionary

This dictionary identifies checked-in authoritative records and recommended report semantics. It is not a schema contract; verify entity mappings and deployed migration version before implementation. Database names below are migration/source names. For report classifications and endpoint details see [catalog](REPORT_CATALOG.md).

## Business records and ownership

| Domain | Principal tables / entities | Relationships and source authority | Reporting fields and semantics |
|---|---|---|---|
| Player identity | `users`, roles; `feature/user/entity/User`, `AccountStatus`, `PlayerVerificationStatus` | User ID joins wallets, tickets, claims, deposits and reviews. Current user status is not full status history. | `created_at` registration cohort; account status and verification current value. Phone/email are direct identifiers and should be masked. |
| Verification | `player_verification_reviews`; verification review entities/services | `player_id` → users; reviewer user ID → users. Review rows are recorded review events. | status, reason, reviewed timestamp, reviewer. Reason may contain sensitive personal information; default aggregate only. |
| Wallets | `wallets`, `wallet_transactions`; `Wallet`, `WalletTransaction` | Wallet owner/player key; current cash and promotional balances. Transaction history is event detail; ledger lines are accounting counterpart when posted. | current `available_balance` and `promotional_balance`; currency; type; amount; reference; timestamp. Keep cash and promo separate. |
| Deposits | `deposit_claims`, deposit accounting journals, statement-entry and verification-attempt records; `DepositClaim`, deposit services | Claim → player and receiving account. Statement evidence and journal/posting are distinct linked evidence. | submitted amount vs calculated credit vs posted wallet credit; status, submitted/review/verified/posted times; reason/reference. V60 binds claims to receiving accounts; V63/V75/V79 add evidence/remediation and maker-checker controls. |
| Receiving accounts | Configured payment/receiving-account records and application configuration; `DepositBankAccountService`, `WalletPaymentConfiguration` | Account identifier referenced by deposit claim; configuration is not proof of a receipt. | account/provider label and enabled status when captured. Mask account number, phone and instructions in exports. |
| Withdrawals | `wallet_withdrawal_requests`, `withdrawal_transfer_reference_reservations`, reservation sources/issues; `WithdrawalRequest`, `WithdrawalService` | Request → player; normalized reference reservation; wallet/ledger records reserve/release/posting if present. | amount/currency, status, created/review/completed times, reason, reference/provider. Destination bank account/phone are highly sensitive; mask. Approval is not external settlement. |
| Tickets and sessions | `bingo_rooms`, `bingo_sessions`, `bingo_tickets`; `BingoRoom`, `GameSession`, `BingoTicket` | Ticket → session → room/player. Session keeps configuration/price/capacity snapshots; current room config can differ. | purchase time, price/funding snapshots and state; session schedule/start/end/state, capacity and type. Verify exact columns against V3 and later migrations. |
| Draws and wins | `bingo_draw_events`, `bingo_win_claims`, `bingo_prize_entitlements`; `DrawEvent`, `WinClaim`, `PrizeEntitlement` | Draw/claim/entitlement link to session and ticket/player; entitlement is prize authority after workflow validation. | draw sequence/time/number; pattern/claim state/deadline; entitlement amount/currency/status/settlement. A submitted claim is not automatically a payable. |
| Refunds | `wallet_transactions` refund rows, ticket/session references and ledger reversal journals | Game performance service links `TICKET_REFUND_CREDIT`/`CANCELLED_TICKET` to ticket. Prefer ledger reversal linkage. | original ticket, refund amount/tender, timestamp and reversal journal. Do not infer refund only from ticket state. |
| Promotions/rewards | Promotional campaign policy/grants, referral fields, wallet transfers and signup device registrations; wallet reward services | Campaign/grant source event links player and wallet transaction/journal. Device registration is a restriction signal, not proof of abuse. | type, award amount, grant status, source and posting time. Configured award is not expense until awarded/posted under approved policy. |
| Internal transfers | Wallet transfer records, wallet transactions and journals | Sender and recipient; two wallet liabilities move internally. | sender/recipient IDs, amount, currency, status and time; not cash inflow/outflow or revenue. |
| Adjustments | Wallet adjustment request/history and financial journal records | Request → maker/checker/reviewer and affected player; posting determines actual wallet effect. | requested vs posted amount, reason, actors, status and timestamps. Restrict notes/reasons. |
| Audit | `audit_log_entries`; `AuditLogEntry`, `AuditLogService`, `AuditLogAspect` | Actor, action, target and operation; ID links detail metadata where present. | actor ID, action, target type/ID, reason, operation ID, created time. Successful ADMIN ledger report calls record `FINANCIAL_REPORT_EXECUTED`, report ID, safe query scope and complete filtered row count; JSON may contain sensitive details and must be omitted from summary exports. |
| Support | `support_tickets`, `support_messages`, `internal_notes`; `SupportTicket`, `SupportMessage`, `InternalNote` | Ticket to requester/assignee and optional linked entity; messages/notes are child details. | created/updated, state/category/priority/assignee/link. Current timestamps do not establish all transitions; content is sensitive. |
| Authentication | `authentication_attempt_buckets`, user security token version and admin last-login fields; auth services | Throttle key is hashed/aggregated; login audit references exist only when emitted. | attempt count/window/lock/last attempt are throttle aggregates, not immutable per-attempt forensic events. Do not infer raw IP or complete failure reasons. |
| Private games/progress | `private_games`, memberships/invited players, policy history, challenge claims and leaderboard profiles; `CommunityRepository` and services | Private game/session/member/player relations; policies may be versioned. | game type/state/config, membership and challenge completion. Apply privacy and member access controls. |
| Scheduler/runtime | `GameScheduledJobs`, session/draw/claim rows and application logs/config | Backend Spring scheduled tasks operate on game records. No durable run table is evidenced in the job implementation. | Calculate current overdue state from source rows; run duration/retry history is unavailable from logs alone. |
| Financial ledger | `financial_ledger_accounts`, `financial_ledger_journals`, `financial_ledger_journal_lines`; accounting services | Journal source type/id/event type links source; account + currency + debit/credit. V81 adds source-event uniqueness and line constraints. | posted time, source identity, event type, account, currency, debit/credit. As-of requires complete postings/openings. `GET /api/v1/admin/finance/ledger/integrity/unbalanced-journals` reports headers with zero lines or unequal debit/credit sums, with optional currency and paged exception details. |
| Backfill control | Audited `financial_ledger_backfill_plans`, status/fingerprint and mutex; `FinancialLedgerBackfillService` | Plan captures preview evidence and approval/apply lifecycle, separate from source journal. V82. | status, fingerprint, approvers/reasons/timestamps and conflict metrics. Preview is read-only; apply is separately gated. |
| Admin dashboard | `AdminReadService` calculated response via `AdminReadController` | Snapshot is a service query, not persisted snapshot facts. | generated time, timezone, active players, queues, sessions, wallet balance and registration/support daily trends. No revenue measure. |

## Join rules and grain

1. Use primary IDs for joins; display codes and normalized payment references are search attributes, not identities.
2. Declare row grain before aggregation: one row per journal line, transaction, ticket, claim, entitlement, deposit, withdrawal, support ticket, or day/currency. Avoid joining ticket × draw × claim × journal lines before aggregating; it multiplies sums.
3. Keep currency in every monetary grouping key. Never combine currencies without approved FX source/rate/effective time; no cross-currency methodology is assumed here.
4. Declare event time separately from create/update and journal posting time. Suggested bases: ticket purchased, deposit submitted/posted, withdrawal requested/completed, entitlement created/settled, journal posted.
5. Link corrections/reversals to originals and show gross, reversal and net separately. Do not rewrite historical values.
6. Use historical session/campaign snapshots; do not apply current room/campaign rules retroactively.

## Common report fields and UX requirements

| Field | Definition |
|---|---|
| `reportGeneratedAt` | Server generation UTC instant. |
| `businessTimezone` | Configured zone used for calendar buckets; include in output/export metadata. |
| `from` / `to` | Inclusive start / exclusive end instants. |
| `currency` | Source currency; totals separated by currency. |
| `sourceRecordId` | Internal ID for authorized drilldown; omit from broad external exports. |
| `sourceEventAt` | Business event time, distinct from create/update and posting. |
| `postedAt` | Accounting posting time; populated only when a journal exists. |
| `dataQualityStatus` | Proposed `RECONCILED`, `UNPOSTED`, `UNMATCHED`, `AMBIGUOUS`, `SYNTHETIC`, `INCOMPLETE`, only after rules are defined. |

Recommendations for each report: date filters use ISO instants and explicit date basis; filters/groupings only use authoritative dimensions; sorting is stable; money uses decimal arithmetic; charts use time series/status stacks and exceptions; drilldowns honor existing domain permission; exports are bounded, formula-safe and masked. Existing selected endpoints use `ReportRangeValidator` (366 days); the Reports page pages by 100, previews 15 and gathers up to 100,000 rows.

The shared executor (`POST /api/v1/admin/reporting/reports/{reportId}/execute`) now uses existing source queries for support tickets (created time), audit events (created time), sessions (scheduled start), game financial performance (actual start), verification reviews (reviewed time), deposits (submitted time), and prize entitlements (created time). Status filters use the current domain enums. It returns a full-filter `rowCount`; game financial performance also returns its complete currency summary. CSV export is bounded at 100,000 rows, uses the same source query and filters, redacts columns marked sensitive, neutralizes spreadsheet formulas, and records an audit event. Historical retention/active-player metrics, complete support resolution time, failed payments, scheduler run history and actual revenue remain unavailable from these sources.

## Masking, permissions and export

- Mask telephone, email, destination account and payment references by default; reveal only in role-authorized operational details.
- Exclude identity documents, authentication hashes/tokens, raw messages, internal notes and unrestricted audit JSON from aggregate exports.
- Separate ADMIN finance access from SUPPORT workflow access; UI hiding is not authorization. Preserve service/controller `@PreAuthorize` enforcement.
- Use bounded paging/server streaming for large extracts; neutralize CSV formula-leading characters (`=`, `+`, `-`, `@`, tab, carriage return). Existing page already formula-escapes CSV and caps fetched rows.
- Audit successful sensitive financial report executions and exports, including actor, report, safe query scope and complete filtered record count. The ledger read endpoints now audit successful executions; a financial CSV export route is not implemented.

## Minimum future test requirements

Backend tests added and run for this delivery cover the reporting registry, range/page/sort validation and complete exports, CSV formula neutralization and sensitive-field redaction, controller role enforcement, ledger integrity queries/auditing, and game-performance sorting. The new MySQL ledger-integrity integration test was not run because the configured test database credentials are unavailable in this environment. For further implementation, require:

| Family | Cases |
|---|---|
| Ledger/reconciliation | Integration coverage added for zero-line and unbalanced headers, exact decimal totals, balanced exclusion, currency isolation, and total count across a one-row page. Duplicate source, missing expected posting, reversal linkage, synthetic coverage, wallet-liability equality, date boundaries, and cross-grain controls remain required. |
| Deposits/withdrawals | Workflow stage/time, approved vs posted/completed, aging, duplicate reference, masking, maker/checker separation and access denial. |
| Games/tickets/prizes | Snapshot data, canceled/refunded ticket, duplicate refund, date/state boundaries, claim vs entitlement, settled vs outstanding, capacity and public/private scope. |
| Players/rewards | Deduplication, current status vs history, grant vs posting, device indicator not fraud conclusion, masking and role. |
| Audit/support/security | Actor/time filter, missing audit event not interpreted as no action, metadata redaction, internal note exclusion and direct API access. |
| Scheduler/technical | Deterministic current overdue query; do not assert run history absent records; future telemetry covers retry/failure/retention. |
| Common API/export | Auth roles, range validation, timezone, stable paging, empty/large result, formula escaping, Unicode and masking. |
