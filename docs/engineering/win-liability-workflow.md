# Win liability workflow

Eligible winning tickets are submitted as claims automatically by the backend. Players do not submit winning claims, and claim approval is the financial decision: an approved claim credits the verified prize amount directly to the player's transferable wallet balance in the same transaction.

## Claim creation and review

1. The backend derives eligible winners and split amounts from authoritative draw history and the session's `allowMultipleWinnersPerPrize` setting. It creates a claim for each eligible ticket and pattern without player action. Failed server validation is retained with its code, diagnostic, draw snapshot, and evidence as `FAILED_SERVER_VALIDATION`; it cannot be approved.
2. Admin and Support may view and investigate claims. The owner explicitly authorized Support to approve claims; an active Admin or Support may approve a server-validated pending claim, but may not review their own claim. Until the owner confirms otherwise, rejection is reserved to Admin. Rejections require a reason and retain reviewer identity and timestamp.
3. Approval validates the recorded win, creates and settles the entitlement, posts the financial journals, and credits the player's transferable wallet balance atomically. There is no separate settlement approval. Retries are idempotent, and promotional balance is unchanged.
4. The Player app displays automatically created claims and their review status. Players cannot submit, approve, reject, or recover claims. Their claim and prize history is scoped to the authenticated player.
5. Emergency prize-credit suspension blocks approval and wallet credit, not automatic claim creation or recovery. Claims stay pending until crediting resumes; suspension or delayed processing does not expire or forfeit an earned win.

## Role-operation matrix

| Operation | ADMIN | SUPPORT | PLAYER |
|---|---|---|---|
| View and investigate all claims | Yes | Yes | No |
| View own claim and prize history | Yes | Yes | Yes, own records only |
| Approve and credit a valid claim | Yes | Yes | No |
| Reject a claim | Yes | No, pending owner confirmation | No |
| Suspend or resume prize credits | Yes | No | No |
| Recover a historical prize credit | Yes, with reconciliation and audit | No | No |

All staff actions require an active account and a valid, unexpired, non-revoked session. Authorization is enforced by the backend independently of Admin UI navigation. Historical prize recovery is Admin-only, audited, transactional, and does not auto-approve claims or bypass reconciliation.

## Sweep, deadlines, and historical dispositions

The sweep creates missing automatic claims and marks processing complete only after verifying eligible winners and patterns. A closed session cannot be settled while automatic processing is incomplete or a winning obligation remains unresolved. Recovery is bounded and auditable; it creates claims only and never approves or credits prizes.

An expired or void disposition is retained for accounting and audit. An Admin may record an eligible historical expiration only after the claim deadline and completed automatic processing; system downtime or a missing automatic claim is not grounds to forfeit a prize. Expiration locks and rechecks the session and winning eligibility. Historical records are not silently reversed or rewritten.

The owner confirmed on December 6, 2026 that player reminders remain disabled; there is no general push or in-app notification scheduler for player accounts. The owner later explicitly authorized Support to approve valid claims. Support rejection remains Admin-only until separately confirmed.

`VOID` is persisted as a string entitlement status. Existing production `VOID` records and their historical meanings must be assessed from an auditable report before any data migration or bulk status change.

## Safety boundaries

The claimant cannot review their own claim. Server validation cannot be overridden. Claim review, prize entitlement updates, wallet transactions, and financial journals are transactional. Session settlement is blocked while failed validations await a staff decision, pending reviews or entitlements remain, automatic claim processing is incomplete, or eligible winning obligations lack an authorized disposition.

## Ticket-sales cutoff decision

On December 6, 2026, the owner chose to require ticket sales to close when a session starts. New rooms reject a false cutoff, and newly created manual or scheduled sessions always snapshot the cutoff as enabled. A legacy room with a saved false value remains readable; Admin room configuration presents the required value and saving it converts the room setting to true. Existing sessions retain their saved cutoff snapshot because that value is part of the session's historical terms. Session edits cannot change the stored cutoff.
