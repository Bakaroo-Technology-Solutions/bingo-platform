# Game, claim, prize, and ticket notification events

Game notifications use `NotificationEventService.enqueueTemplated` inside the transaction that commits their source transition. Recipient expansion is owner-only. V91 adds channel defaults and English, Amharic, and Tigrinya templates; the notification service snapshots rendered text so later template edits do not change existing notifications.

| Event | Source transition | Behavior |
| --- | --- | --- |
| `WINNING_TICKET_IDENTIFIED` | `BingoGameService.updateSessionState` when a session enters `CLOSED`; `GameWinnerService.winners` determines eligible tickets from saved cards and draw history | One in-app notice per ticket and pattern; links to ticket details. It says the ticket is identified, not that a claim is approved. |
| `WIN_CLAIM_SUBMITTED` | `BingoGameService.persistWinClaim` for a valid manual claim | In-app, link to claim. Only after authoritative server validation. |
| `AUTOMATIC_WIN_CLAIM_SUBMITTED` | Same method on the scheduled automatic claim path, after validation and claim persistence | In-app, link to claim; unique claim ID deduplicates retries. |
| `WIN_CLAIM_VALIDATION_FAILED` | Same method when a manual claim is persisted as `FAILED_SERVER_VALIDATION` | In-app and push; public-safe localized reason only. |
| `WIN_CLAIM_APPROVED` | `BingoGameService.reviewWinClaim` after entitlement settlement, wallet credit, and claim approval are persisted | One combined in-app and push notice confirming approval and credit; deep link to prize entitlement. No separate `PRIZE_CREDITED` notice is sent. |
| `WIN_CLAIM_REJECTED` | `BingoGameService.reviewWinClaim` after rejection and any applicable suspense ledger posting | In-app and push; uses a generic public reason and omits staff review notes. |
| `WIN_CLAIM_EXPIRED` | `BingoGameService.expireUnclaimedWin` after the staff-controlled expiration disposition and VOID entitlement commit | In-app and push. No automatic expiration or reminder was added. |
| `TICKET_PURCHASED` | Single and bulk purchase methods after wallet debit, ticket persistence, and ledger posting | One summarized in-app notice per purchase operation; single purchase links to the ticket, bulk purchase to game history. |
| `GAME_CANCELLED` | `GameRefundService.refund` after all canceled-session ticket refunds and ledger reversals are written | One combined in-app/push notice per affected player and canceled session, with the total refunded amount; links to game history. This avoids separate cancellation and refund notices. |

## Automatic session lifecycle

| Event | Trigger and audience |
| --- | --- |
| `GAME_AVAILABLE` | Admin-created public session persisted initially as `OPEN`; active players are expanded by the outbox worker. Private session creation uses the same event only for the host and explicit invitees. |
| `GAME_REGISTRATION_OPENED` | Public session changes from `DRAFT` to `OPEN`, through either admin edit path; active players. |
| `NEXT_GAME_AVAILABLE` | `RoomSessionCadenceService` successfully saves a subsequent recurring public session in `OPEN`; active players. New-session event keys use the session ID, and this path never also emits `GAME_AVAILABLE`. |
| `GAME_STARTED` | A manual state transition or the due-session sweep commits `STARTED`; participating ticket holders only. |
| `GAME_TICKET_SALES_CLOSED` | The same committed start transition, when the existing session cutoff setting closes sales; participating ticket holders only. |
| `GAME_RESCHEDULED` / `GAME_DELAYED` | Admin edits the scheduled start for a session that is still editable. A new time earlier than the saved time is rescheduled; a later time is delayed. Pending/processing reminder schedule rows are skipped. |
| `GAME_CANCELLED` | Existing cancellation/refund transaction completes. Each affected ticket holder receives one combined notice only after all refund and ledger reversal writes succeed. |
| `GAME_COMPLETED` | The game reaches `CLOSED`, either through the admin transition or authoritative live draw completion; participating ticket holders only. |
| `GAME_RESULTS_AVAILABLE` | The session reaches existing `SETTLED`; participating ticket holders only, linked to authorized session details. |

There is no separate game-delay command/state in the current domain. A later scheduled start is the supported observable delay signal. Live draw completion writes the outbox event but does not expand ticket holders synchronously. The isolated notification worker expands public active-player or session-ticket-holder audiences after commit, with `INSERT IGNORE` against the unique notification-recipient constraint. Number calling and WebSocket state broadcasts remain on their existing paths.

All new lifecycle templates are seeded in V93 for English, Amharic, and Tigrinya. V93 gives push defaults to start, reschedule/delay, cancellation, completion, and result events; other availability and registration events remain in-app by default. Push text is generic to avoid lock-screen details.

## Lifecycle limits

The current claim approval workflow creates and settles the prize entitlement and credits the wallet in the same transaction. There is no deferred settlement path, so approval and credit are deliberately represented by one `WIN_CLAIM_APPROVED` event. `PRIZE_CREDITED` is not emitted independently.

The enums include `WinClaimStatus.VOID`, but the inspected business code does not transition a claim to VOID. The existing expiry workflow uses `EXPIRED` and a VOID prize entitlement. No `WIN_CLAIM_VOIDED` event is generated.

Ticket purchase is atomic: a single or bulk operation either commits all tickets or rolls back. It has no partial-success result or durable failed-purchase record. Thus `TICKET_PURCHASE_PARTIALLY_COMPLETED` and `TICKET_PURCHASE_FAILED` are not generated. An exception or uncertain client/network result is not treated as a confirmed failure. Game cancellation refunds ticket purchases in one transaction; tickets have no separate cancellation lifecycle, so only the combined `GAME_CANCELLED` refund notice is generated, not separate `TICKET_REFUNDED` and `TICKET_CANCELLED` notices.

The Player App's local winning alerts and live draw sound events remain unchanged. Notifications are emitted for authoritative game/claim transitions, never for every called number.

## Validation

Unit coverage exercises safe template rendering for game events in all supported languages. MySQL integration coverage asserts purchase deduplication, manual and automatic claims, validation failure, concurrent approval, expiry, cancellation refunds, owner-specific event creation, and rollback atomicity. The MySQL integration suite requires the guarded isolated test database `bingo_qa_maven_test`.

The current clean backend build compiled production and test sources. Notification renderer, scheduler policy, claim-security, device-token, delivery-worker, preference, realtime publisher, and Admin notification unit suites passed. MySQL integration tests could not initialize because `BINGO_MAVEN_MYSQL_URL` is unset. See the [production-readiness report](./notification-production-readiness.md) for test totals and limitations.
