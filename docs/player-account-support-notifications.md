# Account, private game, support, and system notifications

Migration `V95__account_private_support_notification_events.sql` adds multilingual templates and channel defaults for the account, verification, security, private-game, and customer-support events wired in this phase. Templates are snapshotted by the existing notification outbox when the source transaction enqueues the event. Player language continues to come from the existing account language preference; unsupported translations fall back to English. No new account statuses or authentication behavior were introduced.

## Connected business events

| Event | Source transition | Recipient and delivery scope |
|---|---|---|
| `ACCOUNT_REGISTERED` | `AuthService.register` after player creation and wallet/reward setup | New player; in-app |
| `ACCOUNT_ACTIVATED`, `ACCOUNT_REACTIVATED`, `ACCOUNT_SUSPENDED`, `ACCOUNT_DISABLED` | Actual status change in `AdminPlayerAccountService.updatePlayerStatus`; same-status retries are ignored | Affected player; in-app, with generic push copy for status changes |
| `ACCOUNT_VERIFICATION_IN_PROGRESS`, `ACCOUNT_VERIFIED`, `ACCOUNT_VERIFICATION_NEEDS_INFORMATION`, `ACCOUNT_VERIFICATION_REJECTED` | `AdminPlayerVerificationService.recordPlayerVerification` after a valid review transition and review record | Player under review; in-app, with generic push where configured. Public rejection reasons use a small localized reason-code allowlist |
| `PIN_CHANGED` | Successful `AuthService.changeMyPin`, after token revocation is applied | Player; in-app and generic push. No PIN or credential is included |
| `PROFILE_UPDATED` | Successful `AuthService.updateMyProfile` | Player; in-app only. Changed profile values are not copied into the notification |
| `PLAYER_SESSION_REPLACED` | `AuthService.replacePlayerSession` only when an unexpired player session is actually replaced | Player; in-app and generic push. Login device identity is not available and no device identifier is emitted |
| `PRIVATE_GAME_INVITATION_RECEIVED` | Private-game creation or a host adding new selected invitees | Explicitly invited player IDs only; in-app and generic push |
| `PRIVATE_GAME_INVITATION_ACCEPTED` | Invited player joins while their invitation is pending | The private-game host only; in-app |
| `PRIVATE_GAME_STARTED` | Host starts a valid private game | Active ticket holders for that session, resolved by the outbox worker; in-app and generic push |
| `PRIVATE_GAME_CANCELLED` | Host cancels an eligible unstarted game without tickets | Host and invited/accepted players; in-app and generic push |
| `PRIVATE_GAME_DISABLED` | Admin/support disables a private room | Host and invited/accepted players; in-app and generic push |
| `SUPPORT_TICKET_CREATED` | Player support ticket creation commits | Requesting player; in-app |
| `SUPPORT_TICKET_ASSIGNED` | A support assignee is recorded | Requesting player; in-app. Assignee identity is not exposed |
| `SUPPORT_TICKET_REPLIED` | Staff adds a public reply | Requesting player; in-app and push. The message body is excluded |
| `SUPPORT_TICKET_WAITING_FOR_CUSTOMER` | Staff explicitly changes ticket status to waiting, apart from the reply flow | Requesting player; in-app and push |
| `SUPPORT_TICKET_RESOLVED`, `SUPPORT_TICKET_CLOSED` | First transition to the corresponding terminal support state | Requesting player; in-app and push. Resolution text is excluded |
| `SUPPORT_TICKET_REOPENED` | Player replies to a resolved ticket or staff moves a resolved ticket back to an open state | Requesting player; in-app |

The existing support email listener still sends its current emails for staff replies and resolution. The new event defaults explicitly disable email, so the notification outbox does not send duplicate email. Internal notes do not produce player notifications. Notification details include only the ticket number and a link to the requester-owned ticket.

Private-game notification events are generated inside the same transaction as the invitation, membership, session-state, or room-availability change. Invitee lists are validated by `PrivateGameService`; no public-audience fanout is used. The existing `GAME_AVAILABLE` message is replaced for private invites with the specific invitation event, preventing duplicate private game alerts.

## Events without a current trigger

These event names are registered with category and variable allowlists, but are deliberately not produced by this implementation:

| Event(s) | Current gap / next integration |
|---|---|
| `NEW_DEVICE_LOGIN` | Login requests have no trusted device-registration identity. Add a privacy-reviewed device enrollment and new-device detection workflow before emitting it. |
| `SUSPICIOUS_ACTIVITY_DETECTED` | No authoritative suspicious-activity detection workflow exists. Emit only from a future reviewed detection service, never from heuristic notification code. |
| `PRIVATE_GAME_INVITATION_DECLINED` | There is no decline operation in the private-game API. Add the business transition and authorization first. |
| `PRIVATE_GAME_STARTING_SOON` | The existing reminder scheduler handles registered ticket participants. A private-game specific reminder policy and recipient/opt-out decision are needed before using this event. |
| `SYSTEM_ANNOUNCEMENT` | Existing player announcements already enter the unified center through `ANNOUNCEMENT_PUBLISHED`; keep that compatibility path to avoid duplicate records. Use the future admin broadcast publisher for system-scoped notices. |
| `SCHEDULED_MAINTENANCE`, `SERVICE_INTERRUPTION`, `SERVICE_RESTORED`, `DEPOSIT_SERVICE_UNAVAILABLE`, `WITHDRAWAL_SERVICE_UNAVAILABLE`, `PRIZE_SETTLEMENT_PAUSED` | No operational status source or administrator publishing workflow currently exists. Add a permissioned, audited admin broadcast action or authoritative service-health event before publishing. |
| `APP_UPDATE_AVAILABLE`, `APP_UPDATE_REQUIRED` | APK upload validates and publishes a release, but there is no minimum-supported-version policy or player release-announcement workflow. A future admin publish action should select optional versus required and target version explicitly. |
| `TERMS_UPDATED` | No versioned terms publication/acceptance workflow was found. Integrate after terms versioning and publication are implemented. |

## Privacy and operation

- Push text for security and account-status events is generic; full details remain in the authenticated in-app inbox.
- No passwords, PINs, session/JWT values, device identifiers, internal support notes, administrative notes, or financial details are template variables.
- Account suspension/disable does not restore or bypass authorization. Such notices may remain unread until the account is eligible to authenticate again; delivery does not grant access.
- Notifications link only to app-owned routes (`/profile`, `/profile/verification`, `/games/sessions/{id}`, `/support/tickets/{id}`). The API continues to enforce ownership and private-game access.
- Event keys are based on entity IDs and actual transition/operation identity. Source services invoke the outbox writer in their transaction; a rollback removes both business changes and notification records.
- Support email behavior remains governed by `SupportTicketNotificationListener`; the new delivery-channel defaults prevent duplicate email.

Administrators can maintain localized content through the role-protected, audited Notifications > Templates UI. It creates validated template versions instead of editing historical notification snapshots and uses the `NotificationTemplateCatalog` variable allowlist. System-scoped broadcasts still require a future audited publishing workflow with explicit audience and expiration; the current Admin page reuses Player App Content announcements.
