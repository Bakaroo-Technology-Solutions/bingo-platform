# Win liability workflow

There is no approved automatic-entitlement policy in the repository. A win does not become payable until the player submits a server-validated claim and staff approves it. Wallet settlement is a separate, auditable action.

## Player and staff steps

1. The backend derives eligible winners and split amounts from authoritative draw history and the session's `allowMultipleWinnersPerPrize` setting. Current wins in `DRAWING` sessions are provisional; `CLOSED` sessions provide final wins eligible for claim or disposition. The Admin unclaimed-wins report shows both with distinct result states. Players can see their own current wins while drawing and their closed-session claim deadline.
2. A player submits one claim per winning ticket and pattern, including while prize settlement is paused. A server validation failure is retained as `FAILED_SERVER_VALIDATION` with its code, diagnostic, draw snapshot, and evidence. It cannot be approved.
3. Staff review the evidence. For a failed validation, staff must reject with a reason; the review identity, decision, reason, and time are recorded. The Admin workflow does not offer approval for these claims. The player is directed to Support.
4. For a valid claim, one eligible Admin's approval creates a `PENDING` entitlement with the authoritative amount; the claimant cannot review their own claim. A different staff identity must settle it. Prize settlement remains blocked while either settlement gate is paused, while claim submission and review remain available. Wallet credit, ledger entry, settlement reference, and entitlement state commit atomically; retries with the same reference are idempotent.
5. After the claim deadline, an unclaimed winner remains a session liability. Admins see it in the unclaimed-wins report. An Admin may record an expired-win disposition with a required reason; this creates an `EXPIRED` claim and a `VOID` entitlement, records who and when, and does not credit a wallet. Session settlement remains blocked until each liability is claimed/reviewed or explicitly disposed.

`VOID` already exists in the persisted entitlement model and is stored as a string. The supported transition added here is only `PENDING -> VOID` for the audited expired-unclaimed-win disposition. There is no read access to deployed database rows in this change, so existing production `VOID` records and their historical meanings still require environment-level reconciliation before any data migration or bulk status change.

## Reminder and sweep behavior

The Player live claim panel displays the absolute deadline beside eligible closed-session wins. The Player game-history view retains claim status, amount, deadline, and next action after submission, and the ownership-scoped prize view distinguishes `PENDING`, `SETTLED`, `EXPIRED` (through its claim), and `VOID` dispositions. The Admin report includes provisional current wins from `DRAWING` and actionable closed-session wins. The backend sweep periodically counts overdue unclaimed wins in `CLOSED` sessions and emits a sanitized operational warning for staff triage. The owner confirmed on December 6, 2026 that player reminders remain disabled; there is no general push or in-app notification scheduler for player accounts.

The sweep is reporting-only. The owner confirmed on December 6, 2026 that expiry remains a reasoned, staff-only Admin disposition after the deadline and that claim review remains one eligible Admin review. The recorded product policy does not authorize automatic entitlement creation, claim submission on behalf of a player, automatic expiry disposition, reminders, or any other automated change to financial liability. Expiry retries return the existing disposition; locking and terminal claim checks prevent a second claim or entitlement from being created.

## Safety boundaries

The expiry action locks the session and rechecks state, deadline, and winning eligibility before creating the disposition. Both expiry disposition and settlement are transactional. `SETTLED` is blocked while the claim window is open, failed validations await a staff decision, pending reviews or entitlements remain, or unclaimed eligible wins lack a disposition.

## Ticket-sales cutoff decision

On December 6, 2026, the owner chose to require ticket sales to close when a session starts. New rooms reject a false cutoff, and newly created manual or scheduled sessions always snapshot the cutoff as enabled. A legacy room with a saved false value remains readable; Admin room configuration presents the required value and saving it converts the room setting to true. Existing sessions retain their saved cutoff snapshot because that value is part of the session's historical terms. Session edits cannot change the stored cutoff.
