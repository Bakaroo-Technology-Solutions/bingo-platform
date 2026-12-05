# Financial Controls and Reconciliation

**Release state:** NO-GO for production financial posting and complete
reconciliation. Synthetic QA evidence is not bank evidence, real settlement,
or release certification.

## Ledger boundaries

- `wallets` and `wallet_transactions` track player wallet state. Do not use
  them as a bank-statement ledger.
- Deposit, wallet-adjustment, transfer, ticket-sale, payout, and
  reversal flows require distinct references and reconciliation. Never infer
  that one transaction type authorizes another.

## Deposits and wallet adjustments

- A deposit submission is an uncredited claim. A player receipt, provider
  instructions, or Admin note is not proof of settlement.
- The claim keeps the conversion-rate snapshot used at submission; later
  configuration changes must not rewrite it. Telebirr references are handled
  as manual claims; no provider settlement integration is implied.
- Verification requires trusted statement evidence matched to the claim's
  receiving account, normalized unique reference, ETB currency, exact submitted
  cash amount, nonfuture transaction date, and `SETTLED` state. Reversed,
  unsettled, duplicate, wrong-account, and mismatched entries become
  exceptions, not credits.
- Recording the statement entry, verifying the claim, and approving the
  wallet credit require three different active staff identities for real bank
  evidence. Approval rechecks the evidence and commits the claim, journal,
  wallet transaction, and balance update atomically with idempotent
  retry/concurrency protection. The forward migration restores database-level
  separation checks; it stops when an old non-synthetic posting cannot be
  linked to a distinct statement recorder. Synthetic posting remains restricted
  to explicit local/test simulation.
- There is no recorded owner approval for who may see a full player or bank
  reference. Until that policy is approved, claim responses retain the
  existing narrow visibility rule (only the role eligible to verify an
  unverified claim in its current state receives the full claim reference),
  other claim responses are masked, and statement-entry search always returns
  masked references. Search is claim-scoped and available only to the staff
  eligible to verify that claim. Do not expand these rules without the owner
  decision.
- Pre-V60 claims with no receiving-account binding can be remediated by an
  administrator only while unposted and unverified, with a required reference
  to reviewed supporting evidence. The action is idempotent and audited; it
  never changes the claim amount, currency, reference, or historical status.
- Rejected claims continue reserving their normalized reference. A new claim
  with the same normalized reference is rejected by the database uniqueness
  constraint, even when the earlier claim was rejected.
- A wallet adjustment requires a nonzero ETB amount, reason, supporting
  reference, distinct maker/checker identities, and a negative-balance guard.
  The legacy one-step adjustment path is disabled. Neither workflow is
  production-authorized by its implementation or QA simulation.

## Win-claim review and prize entitlements

- Server validation establishes whether a submitted claim is eligible for
  review; Admin approval records the claim decision and creates a pending prize
  entitlement. Approval alone does not credit a Player wallet.
- Wallet-path settlement is a separate Admin action guarded by the payout
  policy, authoritative winner-share checks, entitlement/session locks, and a
  settlement reference. A repeated settlement with that same entitlement and
  reference replays the existing result; a different reference cannot settle
  it again.
- Cash entitlements remain pending/unresolved in the Admin and Player
  workflows. There is no Admin or Player cash settlement path; the Admin UI
  must not display a pending cash entitlement as paid.
- Current Admin wallet settlement records the wallet balance movement and its
  `PRIZE_CREDIT` transaction. It does not write a balanced general-ledger
  journal in the current implementation. The payout policy remains fail-closed;
  do not treat that operational transaction as double-entry accounting or
  enable production payouts until Finance approves the accounting design and
  the corresponding journal is implemented and reconciled.

## Environment and approval boundaries

- Deposit, adjustment, and other financial simulation/posting flags are
  false by default and disabled in production. Never enable them to satisfy
  coverage in persistent QA or production.
- QA simulation is limited to explicit opt-in, approved local QA/test profiles,
  and verified local schemas. Synthetic journals are labeled and are not
  revenue, bank receipt, or real settlement.
- Production funding, deposits, wallet adjustments, transfers, ticket sales,
  rewards, prizes, external payments, and payout require
  documented Finance/accounting, Product, Security, and Operations approvals
  appropriate to that flow. See [current blockers](qa-blockers-and-approvals.md).

## Required reconciliation before release

Use synthetic accounts and a separately approved disposable environment.
Capture immutable, read-only before/after snapshots and reconcile each source
record, approval, journal line, wallet transaction, balance, and audit
event. Verify exact-once replay, concurrency, rollback/no partial writes,
currency/rounding, reversal treatment, and unchanged unrelated financial and
historical data. The configured 10-ticket limit must be measured under
concurrency; a setting alone is not evidence.

No complete end-to-end financial lifecycle or 1,000-player capacity run has
been demonstrated. Do not infer a production GO decision from component tests,
synthetic runs, or historical PASS results.
