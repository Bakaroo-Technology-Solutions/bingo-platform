# Win liability workflow

There is no approved automatic-entitlement policy in the repository. A win does not become payable until the player submits a server-validated claim and staff approves it. Wallet settlement is a separate, auditable action.

## Player and staff steps

1. The backend derives eligible winners and split amounts from the completed draw and the session's `allowMultipleWinnersPerPrize` setting. Player ticket and claim views show the prize amount, claim deadline, status, and next action where available.
2. A player submits one claim per winning ticket and pattern. A server validation failure is retained as `FAILED_SERVER_VALIDATION` with its code, diagnostic, draw snapshot, and evidence. It cannot be approved.
3. Staff review the evidence. For a failed validation, staff must reject with a reason; the review identity, decision, reason, and time are recorded. The Admin workflow does not offer approval for these claims. The player is directed to Support.
4. For a valid claim, staff approval creates a `PENDING` entitlement with the authoritative amount. A different staff identity must settle it. Wallet credit, ledger entry, settlement reference, and entitlement state commit atomically; retries with the same reference are idempotent.
5. After the claim deadline, an unclaimed winner remains a session liability. Admins see it in the unclaimed-wins report. An Admin may record an expired-win disposition with a required reason; this creates an `EXPIRED` claim and a `VOID` entitlement, records who and when, and does not credit a wallet. Session settlement remains blocked until each liability is claimed/reviewed or explicitly disposed.

`VOID` already exists in the persisted entitlement model and is stored as a string. The supported transition added here is only `PENDING -> VOID` for the audited expired-unclaimed-win disposition. There is no read access to deployed database rows in this change, so existing production `VOID` records and their historical meanings still require environment-level reconciliation before any data migration or bulk status change.

## Reminder and sweep behavior

The Player live claim panel displays the absolute deadline beside eligible wins. The Player game-history view retains claim status, amount, deadline, and next action after submission, and the ownership-scoped prize view distinguishes `PENDING`, `SETTLED`, `EXPIRED` (through its claim), and `VOID` dispositions. The backend sweep periodically counts overdue unclaimed wins in `CLOSED` sessions and emits a sanitized operational warning for staff triage. There is no general push or in-app notification scheduler for player accounts, so there is no background delivery when a player is away from the app.

The sweep is reporting-only. The recorded product policy does not authorize automatic entitlement creation, claim submission on behalf of a player, expiry disposition, or any other change to financial liability. An owner decision is required before any of those actions can be automated.

## Safety boundaries

The expiry action locks the session and rechecks state, deadline, and winning eligibility before creating the disposition. Both expiry disposition and settlement are transactional. `SETTLED` is blocked while the claim window is open, failed validations await a staff decision, pending reviews or entitlements remain, or unclaimed eligible wins lack a disposition.
