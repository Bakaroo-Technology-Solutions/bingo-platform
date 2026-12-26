# Double-Entry Money Movement Ledger

**Status: implementation draft; not Finance approval or production release authorization.**

This ledger records wallet-affecting movements and related cash/expense movements in immutable, balanced journals. It is an operational accounting subledger; it does not replace statutory or tax reporting.

## Invariants

- Each posted journal has one currency and exact equal debit and credit totals.
- Every line has exactly one positive side: debit or credit.
- Journal lines and headers are append-only. Correct mistakes with a linked reversal and a corrected journal.
- A source event can post at most once. Wallet state, wallet transaction history, workflow state, and journal rows commit or roll back together.
- Transferable and promotional wallet liabilities are separately identified and reconcile to the corresponding wallet balances.
- Do not create an unexplained balancing line. Historical evidence gaps are exceptions until reconciled or covered by an explicitly approved opening-balance journal.
- New production financial posting and payout behavior remains subject to the approvals and release gates in [Financial Controls and Reconciliation](./qa/financial-reconciliation.md).

## Draft Chart of Accounts

The following codes are an implementation mapping draft. Finance must approve the codes, names, account classes, bank/provider mapping, and suspense disposition before production activation.

| Code | Draft class | Purpose |
|---|---|---|
| `BANK_CASH_ASSET` | Asset | Verified deposit receipts and completed external payouts |
| `PLAYER_WALLET_LIABILITY` | Liability | Player transferable/cash wallet balances |
| `PLAYER_PROMOTIONAL_WALLET_LIABILITY` | Liability | Player promotional wallet balances |
| `WITHDRAWAL_PAYABLE` | Liability | Player funds reserved for a requested withdrawal |
| `WITHDRAWAL_SUSPENSE` | Liability | External payout movement requiring reconciliation before resolution |
| `PRIZE_PAYABLE` | Liability | Approved, eligible prize entitlement before wallet credit |
| `PRIZE_SUSPENSE` | Liability | Valid rejected or explicitly expired prize disposition awaiting a final audited decision |
| `TICKET_SALES_REVENUE` | Revenue | Gross ticket sales, recognized when the ticket is purchased |
| `PRIZE_EXPENSE` | Expense | Authoritative prize entitlement recognized by the claim/entitlement flow |
| `PROMOTIONAL_REWARD_EXPENSE` | Expense | Approved signup/referral/campaign credits |
| `WALLET_ADJUSTMENT_CLEARING` | Clearing | Existing controlled wallet-adjustment offset; do not treat simulated postings as real funds |
| `OPERATING_EXPENSE` | Expense | Actual recorded game/platform costs, not a budget reserve |
| `OPENING_BALANCE_EQUITY` | Equity | Only for a separately approved historical opening-balance reconciliation |

These are account codes, not bank accounts. Deposit and payout journals must identify the verified source/destination through their source references and, when approved, a bank/provider subaccount dimension.

## Posting Matrix

All amounts are ETB at two decimal places unless a supported currency is added. Every row below is a balanced journal; a workflow may produce more than one journal, committed atomically when its actions are one transaction.

| Business event | Debit | Credit | Timing/source |
|---|---|---|---|
| Confirmed deposit | `BANK_CASH_ASSET` | `PLAYER_WALLET_LIABILITY` | Only after existing evidence, verification, and approval checks succeed |
| Withdrawal request | `PLAYER_WALLET_LIABILITY` | `WITHDRAWAL_PAYABLE` | When the request reserves player funds |
| Verified completed withdrawal | `WITHDRAWAL_PAYABLE` | `BANK_CASH_ASSET` | When the external payout is confirmed |
| Rejected unpaid withdrawal | `WITHDRAWAL_PAYABLE` | `PLAYER_WALLET_LIABILITY` | Reverses the reservation and restores the player's available balance |
| Ticket purchase funded by cash | `PLAYER_WALLET_LIABILITY` | `TICKET_SALES_REVENUE` | At purchase; use the actual transferable amount |
| Ticket purchase funded by promotion | `PLAYER_PROMOTIONAL_WALLET_LIABILITY` | `TICKET_SALES_REVENUE` | At purchase; use the actual promotional amount |
| Eligible prize entitlement | `PRIZE_EXPENSE` | `PRIZE_PAYABLE` | At entitlement creation; amount comes from authoritative winner-share logic |
| Prize paid into player wallet | `PRIZE_PAYABLE` | `PLAYER_WALLET_LIABILITY` | On the existing authorized wallet-credit action |
| Valid rejected/expired prize awaiting disposition | `PRIZE_EXPENSE` | `PRIZE_SUSPENSE` | Only with authoritative winner evidence and a recorded review/disposition |
| Approved suspense release to player | `PRIZE_SUSPENSE` | `PLAYER_WALLET_LIABILITY` | Only after an explicit authorized final decision |
| Approved suspense release to platform | `PRIZE_SUSPENSE` | Approved income/clearing account | Only after a separately authorized final decision; never automatic on rejection |
| Promotional award | `PROMOTIONAL_REWARD_EXPENSE` | `PLAYER_PROMOTIONAL_WALLET_LIABILITY` | At the same time as the existing approved campaign grant |
| Player-to-player transfer | Sender wallet liability | Recipient wallet liability | One balanced journal for the transfer, with both wallet-owner dimensions |
| Cancelled ticket refund | Reverse original ticket debit lines | Reverse original ticket revenue credit | Same original cash/promotional funding split |
| Approved positive/negative wallet adjustment | `WALLET_ADJUSTMENT_CLEARING` / player liability | Player liability / `WALLET_ADJUSTMENT_CLEARING` | Preserve existing maker/checker and posting-disabled controls |
| Actual operating cost paid | `OPERATING_EXPENSE` | Appropriate payable/cash account | Only when an actual cost movement is recorded; a reserve alone is not a payment |

The 70/30 example does not change this matrix or the current game economics. Do not book a fixed 30% platform share or alter configured prize/cost/retention rules.

## Claim and Prize Constraints

- Preserve the current player-submitted, server-validated claim workflow; do not generate or submit player claims automatically.
- Failed server validation is not evidence of an amount payable and must not create a prize liability.
- Eligible claim approval creates the prize entitlement and the current application credits its wallet in the same service transaction. The ledger records the expense/payable and payable-to-wallet stages atomically with that existing operation.
- A valid rejected claim or explicit expired-win disposition can remain in `PRIZE_SUSPENSE` until an explicit, audited final decision.
- A suspense balance must not be silently released or converted to platform revenue. Finance must approve the final-disposition account and permissions.

## Historical Backfill and Reconciliation

Backfill from `wallet_transactions`, withdrawal and transfer source records, ticket funding snapshots, prize claims/entitlements, reward grants, and existing deposit/adjustment journals. Preserve source identifiers and timestamps; use deterministic event keys and make reruns idempotent.

Before activation, produce a read-only report containing:

1. Debit and credit totals per currency and journal.
2. Trial balance by account and currency.
3. Per-player transferable and promotional wallet balances compared with their ledger liabilities.
4. Source-to-journal coverage, duplicate candidates, and missing/ambiguous historical evidence.
5. Explicit reconciliation adjustments, each with approver, reason, and supporting reference.

The read-only preview is available at `GET /api/v1/admin/finance/ledger/backfill/report` to staff with `FINANCE_LEDGER_BACKFILL_PREVIEW`. Creating a persisted plan requires both `FINANCE_LEDGER_BACKFILL_PREPARE` and preview permission. Approval requires `FINANCE_LEDGER_BACKFILL_APPROVE` plus a reconciliation-evidence reference; execution requires `FINANCE_LEDGER_BACKFILL_EXECUTE` and is additionally gated by `app.accounting.backfill-enabled=true` (default `false`). The workflow requires three distinct staff user IDs: Finance Officer A prepares, Finance Manager independently approves, and Finance Officer B executes. These comparisons use the persisted preparer, approver, and executor IDs, so combined role membership cannot bypass separation of duties.

`FINANCE_OFFICER` and `FINANCE_MANAGER` include normal `FINANCE_LEDGER_VIEW` access, but neither template includes exceptional backfill permissions. Finance Officers are eligible to request preview, preparation, and approved execution; Finance Managers are eligible to request independent approval. Exceptional permissions are individual direct staff grants, requested via `POST /api/v1/admin/roles/users/{userId}/ledger-permissions`, approved through the existing independent sensitive-access workflow, audited, included in token-version invalidation, and revocable. The requester, target, and approver must be distinct. Requests require explicit delegation and remain inactive until approval. The Admin finance view remains at `/finance/ledger` and the preview action is shown only to users with preview permission.

Flyway `V166__consolidate_ledger_backfill_access.sql` retires both generations of standalone ledger roles without assigning a Finance role to ledger-only users. It migrates only previously held exceptional permissions for accounts that already have the corresponding Finance role, invalidates affected tokens, stales pending requests that reference retired roles or permissions, and records immutable per-account impact and audit evidence. Ledger-only users retain no backfill access unless separately reviewed and approved; proposed Finance-role permission expansion is recorded for review and is never applied automatically.

Routine finance transaction approvals remain in `FINANCE_APPROVER`. Deposit, withdrawal, transfer, and prize-credit policy controls are isolated in `FINANCE_POLICY_MANAGER`, which does not include transaction approval permissions. Existing assignments affected by V160 are recorded in `staff_financial_permission_migration_impact`; inspect the sanitized count report in the migration README and explicitly authorize any replacement role assignments.

Do not run a backfill or schema migration against a protected QA/production database without the required DBA, Finance, Security, and Operations approvals. Synthetic test evidence is not bank evidence or production settlement.

## Admin Game Financial Performance Report

The Admin-only game performance report on `/reports` is an operational summary, not a ledger or commission statement. It filters sessions by actual start time, reports net tickets and ticket sales after cancelled-ticket refunds, and counts only settled prize entitlements. Required platform retention is shown as a funding threshold derived from the session's saved rules; it must not be interpreted as commission collected. Totals remain separated by currency.
