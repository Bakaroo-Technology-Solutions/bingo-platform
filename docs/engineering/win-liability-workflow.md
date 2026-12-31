# Win liability workflow

The backend automatically discovers eligible winning tickets and persists claims; players do not submit winning claims. Claim discovery is not approval or settlement. A separate permission-controlled approval may create the entitlement and credit the verified prize amount to the player's transferable wallet balance in the same transaction when the persisted prize-credit control allows it.

## Funding, prize pools, and ties

- Session ticket-sales revenue is calculated from every sold ticket's frozen
  session price, regardless of whether the purchase used transferable or
  promotional balance. This is gross ticket-sales value, not verified cash
  receipt or proof of solvency.
- A public-session pattern pool is derived from its configured amount and the
  sold-ticket-to-capacity ratio, capped at session capacity and rounded to
  cents. A private-game pool is calculated from ticket sales, the configured
  payout percentage, required retention, the cost reserve, and the minimum
  one-cent share for each potential winner.
- Eligible winners are determined from the earliest draw sequence that
  completes the pattern. When multiple winners are allowed, tickets completing
  on that same sequence share the pool in whole cents; remainder cents go in
  ascending ticket-ID order. A valid claim rejected by staff remains in the
  same-sequence split denominator so review order cannot increase another
  claimant's share.
- The funding summary compares ticket-sales value with prize liability, cost
  reserve, and required retention. The private-game start path recalculates its
  pool and rejects an underfunded result. Public-session starts currently
  require tickets and valid prize configuration (scheduled starts also apply
  their configured ticket-sales threshold), but do not enforce the summary's
  `funded` result as a general start gate. Do not describe that summary as a
  universal funding gate or as evidence of cash backing; any broader public
  session funding policy requires an explicit owner decision and implementation.
- Session claim windows and economic terms are snapshotted. A delayed or
  pending in-window claim remains reviewable after the deadline; the session
  cannot be finalized until the window expires, automatic processing and
  reconciliation complete, and all obligations are resolved.
- Cancellation refunds are supported only before the first draw and return
  each ticket's original transferable/promotional split. Cancellation after a
  draw is rejected; this is not a recovery path for an interrupted game.

## Claim creation and review

1. The backend derives eligible winners and split amounts from authoritative draw history and the session's `allowMultipleWinnersPerPrize` setting. It creates a claim for each eligible ticket and pattern without player action. Failed server validation is retained with its code, diagnostic, draw snapshot, and evidence as `FAILED_SERVER_VALIDATION`; it cannot be approved.
2. Staff claim review is permission-based. `GAME_CLAIM_REVIEW` is mapped to `GAME_OPERATOR`, `FINANCE_OFFICER`, `FINANCE_MANAGER`, and `CUSTOMER_SUPPORT`; a reviewer may not review their own claim. Rejections require a reason and retain reviewer identity and timestamp.
3. `GAME_CLAIM_APPROVE` and `GAME_CLAIM_REJECT` are currently mapped to `FINANCE_MANAGER`. Approval validates the recorded win, creates and settles the entitlement, posts the financial journals, and credits the player's transferable wallet balance atomically when the persisted prize-credit control permits it. Retries are idempotent, and promotional balance is unchanged.
4. The Player app displays automatically created claims and their review status. Players cannot submit, approve, reject, or recover claims. Their claim and prize history is scoped to the authenticated player.
5. Emergency prize-credit suspension blocks claim approval and any wallet credit, not automatic claim creation. Claims stay pending until crediting resumes; suspension or delayed processing does not expire or forfeit an earned win. A legacy recovery that would credit a wallet must still pass the current control and audited reconciliation checks.

## Role-operation matrix

| Operation | Current permission or principal | Current standard role mapping |
|---|---|---|
| View and investigate claims | `GAME_CLAIM_REVIEW` | `GAME_OPERATOR`, `FINANCE_OFFICER`, `FINANCE_MANAGER`, `CUSTOMER_SUPPORT` |
| View own claim and prize history | Authenticated player principal; owner-scoped API | `PLAYER` |
| Approve and credit a valid claim | `GAME_CLAIM_APPROVE` | `FINANCE_MANAGER` |
| Reject a claim | `GAME_CLAIM_REJECT` | `FINANCE_MANAGER` |
| Suspend or resume prize credits | `FINANCE_PRIZE_CREDIT_CONTROL` | `FINANCE_MANAGER` |
| Recover a historical prize credit | `GAME_CLAIM_RECOVERY`, with reconciliation and audit | `SYSTEM_ADMIN` |

All staff actions require an active staff identity and a valid, unexpired,
non-revoked session. Effective permissions come from active assigned staff
roles; Admin UI navigation is not an authorization boundary. Historical prize
recovery is permission-gated, audited, transactional, and does not auto-approve
claims or bypass reconciliation. See the [staff RBAC implementation guide](../security/staff-rbac-readiness.md).

### Product-policy discrepancy: Support approval

A historical owner note records intent to let Support approve valid claims.
The current `CUSTOMER_SUPPORT` template grants claim review but not
`GAME_CLAIM_APPROVE`; the runtime maps approval to `FINANCE_MANAGER`. Treat
Support approval as **not implemented** until the product/security owners
resolve whether the policy or role mapping should change. This document does
not authorize a permission change. The same source-backed mapping currently
places rejection with `FINANCE_MANAGER`; any different Support rejection
policy also requires owner confirmation.

## Sweep, deadlines, and historical dispositions

The sweep creates missing automatic claims and marks processing complete only after verifying eligible winners and patterns. A closed session cannot be settled while automatic processing is incomplete or a winning obligation remains unresolved. Recovery is bounded and auditable; it creates claims only and never approves or credits prizes. The dedicated claim worker's evaluation checkpoints and retry behavior are documented in [automatic claim processing performance](./automatic-claim-performance.md).

An expired or void disposition is retained for accounting and audit. An Admin may record an eligible historical expiration only after the claim deadline and completed automatic processing; system downtime or a missing automatic claim is not grounds to forfeit a prize. Expiration locks and rechecks the session and winning eligibility. Historical records are not silently reversed or rewritten.

The December 6, 2026 owner note records that player reminders were to remain
disabled. It predates the current notification implementation: the backend
now has notification dispatch and a separate game-reminder scheduler, each
with configuration controls. Keep the product decision distinct from the
presence or effective setting of those jobs; do not describe the scheduler as
absent or claim current delivery is enabled/disabled from this historical
note. See the [scheduled-process inventory](../scheduled-processes.md) and
[notification implementation](../architecture/player-notification-implementation.md).

`VOID` is persisted as a string entitlement status. Existing production `VOID` records and their historical meanings must be assessed from an auditable report before any data migration or bulk status change.

## Safety boundaries

The claimant cannot review their own claim. Server validation cannot be overridden. Claim review, prize entitlement updates, wallet transactions, and financial journals are transactional. Session settlement is blocked while failed validations await a staff decision, pending reviews or entitlements remain, automatic claim processing is incomplete, or eligible winning obligations lack an authorized disposition.

## Ticket-sales cutoff decision

On December 6, 2026, the owner chose to require ticket sales to close when a session starts. New rooms reject a false cutoff, and newly created manual or scheduled sessions always snapshot the cutoff as enabled. A legacy room with a saved false value remains readable; Admin room configuration presents the required value and saving it converts the room setting to true. Existing sessions retain their saved cutoff snapshot because that value is part of the session's historical terms. Session edits cannot change the stored cutoff.
