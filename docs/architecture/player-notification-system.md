# Centralized Player Notification System

> This was the initial architecture proposal. The implemented working-tree design, API surface, provider status, and current verification are summarized in [player-notification-implementation.md](./player-notification-implementation.md) and [notification-production-readiness.md](./notification-production-readiness.md). Historical “current state” and “gap” sections below describe the pre-implementation baseline and should not be read as the current implementation status.

**Status:** Architecture proposal; backend foundation implementation is tracked in [the implementation report](./player-notification-implementation.md).<br>
**Reviewed checkout:** `functional-review` (`origin/functional-review`) at the time of review.<br>
**Scope:** Spring Boot backend, MySQL/Flyway, Admin, Flutter Player, delivery operations, and CI/CD.

## Executive summary

Add a notification feature inside the existing Spring Boot application. Each supported business transition writes a compact, versioned event to a MySQL transactional outbox in the same transaction as its business change. A scheduled dispatcher claims outbox rows, evaluates versioned notification rules and player preferences, then creates durable player notifications and per-channel delivery work. The same durable notification feeds the authenticated WebSocket stream and the in-app inbox; FCM and optional email are independently retried channels. Game-state changes and financial statuses remain authoritative in their existing tables and services.

The current checkout is already on the requested `functional-review` branch. There are pre-existing untracked runtime artifacts (`.codex-localdata/`, `.local-appdata/`, and `bingo-backend/run.*.tmp`); this architecture-only change does not modify or rely on them. No applicable repository `AGENTS.md` was found (the only matches were inside the ignored Dart package cache).

## Current-state assessment

| Area | Verified state | Consequence |
| --- | --- | --- |
| Player messages | `PlayerAppContentService` reads and writes `player_announcements` and per-user `player_announcement_reads`; English and Amharic columns are used. `PlayerAppController` exposes `/api/v1/player-app/messages` and read marking. `AdminPlayerAppController` manages messages. | This is durable, authored content, not a per-player event inbox: no category, preference, deep link, expiry, delivery record, or fanout semantics. Preserve endpoints and behavior. |
| Mobile local notifications | `player_notifications.dart` wraps a method channel (`bingo_player/notifications`). `live_call_panel.dart` uses it for called-number / card / win alerts. `player_preferences.dart` persists a local enable flag and modes (`every_call`, `my_card`, `win`) in SharedPreferences. | Alerts are device-local and tied to an active game screen. They are not server-originated, cross-device, durable, or synced. Keep these game-call preferences separate from new server notification preferences. |
| Push | `bingo-player/pubspec.yaml` has no `firebase_messaging` or local-notifications plugin dependency; the inspected backend has no Firebase Admin integration. | FCM delivery, token lifecycle, Android notification channels, APNs setup, and push CI secrets are new work. |
| WebSocket | `GameWebSocketConfig` exposes `/ws`, `/topic` simple broker and `/app`; `GameWebSocketJwtChannelInterceptor` requires bearer JWT on CONNECT, checks player session/token version, and restricts subscriptions to `/topic/sessions` or authorized session draw topics. `GameWebSocketSecurityConfig` denies client MESSAGE and `/app/**`. `GameSessionStateBroadcastListener` sends session changes to the shared `/topic/sessions`. | There is no player-specific notification destination. Add only server-to-client `/user/queue/notifications`; retain strict inbound denial and existing session authorization. Existing simple broker is process-local, so DB/API is source of truth and WS is best effort in a single backend instance. |
| Persistence / migrations | MySQL plus Flyway; latest checked-in migration is V87. V38 creates announcements and read rows. Database and business events already use Spring transactions and SQL/JPA repositories. | Add forward-only V88+ migration(s); no edits to applied migrations, no status changes to “make notifications work.” |
| Jobs | `@EnableScheduling` is enabled. `GameScheduledJobs` uses configurable fixed-delay jobs and `ScheduledProcessHealthRegistry`; reporting jobs use the same scheduling model. | Add a separately configurable notification job with fixed-delay, bounded batch size, lease/retry policy and health observation; do not add another scheduler platform. |
| Email | Existing `JavaMailSender` is configured through `EmailProviderConfiguration` / `GraphMailSender`; existing account and support email listeners send mail. | Reuse this abstraction, render only approved templates, and make email opt-in by category where policy permits. SMTP/Graph send is a side effect and must occur outside the business transaction. |
| Localization | Flutter localization has `en`, `am`, `ti` ARB catalogs and locale-aware messages UI. Existing announcement storage contains `en` and `am` only. | Notification templates need all three locales with deterministic fallback (player locale → English); admin-authored broadcasts need translated fields or explicit fallback acknowledgement. |
| Admin | Existing Admin player-app page manages announcements and banners; financial, game, support and verification workflows are already separately authorized. | Add a notification operations page/API under ADMIN authorization. Keep audit actor, action, target and delivery state. Avoid adding notification controls to broad SUPPORT permissions by default. |
| Deployment / CI | Spring deployment workflows and mobile Android/iOS build workflows are separate. The repo currently has no notification/Firebase configuration in the inspected player dependencies. | Add secret-free Firebase wiring by environment, CI validation for required mobile config and backend credentials, and no service-account JSON checked into source or artifacts. |

### Key gaps

1. Business changes, external side effects and user messaging have no shared durable event boundary. Existing after-commit Spring events (for example game state broadcasts and support mail) are process-local and can be lost during a crash.
2. There is no persistent player notification inbox/read state, user-scoped notification API, delivery preference model, device token registry, attempt log, or replay mechanism.
3. Existing local alert settings cannot express server notifications by category, sync across devices, or distinguish mandatory transactional alerts from optional game reminders and marketing broadcasts.
4. Existing broadcasts are announcements. They do not target a recipient snapshot, show delivery progress, carry a deep link/expiry, or guarantee that a newly published message reaches a player who is not currently polling.
5. Current WebSocket publishes game state globally to a topic after commit. It is authenticated at connection/subscription time, not a durable private notification channel; revoked credentials are handled by its revocation interceptor, which must be reused for the new destination.
6. No existing rule catalogue is available for operators to turn categories/channels on and off safely. Rule overrides need bounded, audited controls rather than arbitrary executable filters.

## Proposed architecture

```mermaid
flowchart LR
  B[Business service transaction] -->|business write + event insert| O[(notification_outbox)]
  J[@Scheduled dispatcher] -->|claim with lease| O
  J --> R[Rule + preference evaluation]
  R --> N[(player_notification inbox)]
  R --> D[(notification_delivery attempts)]
  D --> W[Authenticated user WebSocket]
  D --> F[Firebase Cloud Messaging]
  D --> E[Existing JavaMailSender]
  A[Player API] --> N
  P[Player app] --> A
  P <-->|JWT STOMP /user/queue/notifications| W
  ADM[Admin API / Admin UI] --> C[Broadcast campaign + audit]
  C --> O
```

### Event creation and transaction boundary

- Business service code emits an immutable `NotificationEvent`/outbox row through an injected `NotificationEventWriter` **inside the existing transaction**, after the existing state mutation has succeeded and only for a real state transition. The business service does not call FCM, email, or WebSocket inline.
- The outbox stores identifiers and a small allow-listed payload (for example entity ID, prior/new state enum, amount/currency only where needed, event time, schema version). It must not contain PINs, passwords, JWTs, bank account numbers, raw payment evidence, support message bodies, verification documents, or private invite secrets.
- Dispatchers use MySQL row claiming (`SELECT … FOR UPDATE SKIP LOCKED` where supported by the deployed MySQL version) plus `locked_until` and `locked_by`; process bounded pages and commit claims/results. A crash allows lease expiry and reclaim. Do not hold DB transactions open during network delivery.
- Unique event key prevents duplicate domain-event insertion on retries. Per-recipient uniqueness on `(event_id, user_id)` prevents duplicate inbox items; per-channel uniqueness prevents duplicate delivery-work creation. Delivery is **at least once** at the provider boundary: a crash after provider acceptance but before success persistence can cause a duplicate push/email. Use stable provider collapse/idempotency keys where available, and tolerate duplicate client arrival using notification UUID.
- Persist the in-app notification and channel work before attempting external sends. WebSocket is emitted after the inbox row commits; reconnecting clients recover missed events from the inbox API. A sent WebSocket frame is not treated as a provider receipt or read acknowledgement.
- For large broadcasts and broad “next game available” audiences, store a campaign/audience definition and expand recipients in bounded batches. Do not materialize or send a large audience within an admin request or game transaction.

### Rules, preferences and mandatory messages

- Seed a code-owned event catalogue with allowed categories, default priority/channels, expiry and localization keys. A DB rule row can disable an optional event/channel, set bounded reminder offsets/rate limits, or choose a template version. It cannot change the recipient selector, raise payload sensitivity, execute SQL/expressions, or suppress mandatory security/financial outcomes.
- Player preferences are server-synced per category and channel. Default: persistent in-app enabled for all eligible events; WebSocket mirrors new in-app items; push enabled only after explicit device permission/token registration; email disabled except mandatory account security if the existing product policy explicitly requires it. Transactional financial notices should remain in-app even when optional push/email is disabled. Legal/consent policy must decide whether any category is non-disableable before implementation.
- Store player locale from the existing profile preference where available; inspect `AuthService.updateMyPreferences` before mapping its field. Add a notification locale preference only if no existing supported locale field represents `en`/`am`/`ti`.
- Render templates on the server by `(event_type, locale, channel, version)`. Provide all current app locales (`en`, `am`, `ti`); fallback missing optional translation to English and record the fallback. Broadcast publication should reject missing required translations or require an explicit operator fallback confirmation.

### WebSocket and FCM behavior

- Add authenticated private destination `/user/queue/notifications`, with backend `convertAndSendToUser` keyed from the authenticated principal's stable user ID. The client sends no publish messages. Existing `GameWebSocketJwtChannelInterceptor` must authorize the subscription only for enabled PLAYER accounts (or an explicitly modeled staff use case); existing token expiry, active player-session check, revocation behavior and origin allowlist remain in force.
- Do not send full financial/support details over WS. Send `{notificationId, eventType, category, priority, createdAt, expiresAt}` plus only localized display text and a validated internal deep link. Fetch canonical detail from the API.
- Add Firebase Messaging to Flutter and Firebase Admin SDK to backend only when the repo’s supported Firebase project/app identities and service-account provisioning are confirmed. Register/unregister device tokens over player-authenticated API. Store token encrypted at rest if feasible with current secret management, never log it, de-duplicate per token hash, support multiple devices, invalidate provider “unregistered/invalid token” responses. Respect Android notification permission/channel and APNs state.
- Push is a pointer plus short localized text; it must not expose balance, deposit references, bank data, support content, verification status details or private-game membership on a locked screen. Tap validates the link and routes through app auth; no client-trusted action is encoded by the link.

### Upcoming game reminders and availability

- `GameScheduledJobs` currently starts due sessions and advances live draws at a default one-second fixed delay; `RoomSessionCadenceService` creates future OPEN sessions from room cadence. Add a separate reminder sweep with configurable fixed delay and reminder offsets (initial defaults such as 24h and 1h require product approval/configuration), not work inside the game draw sweep.
- Upcoming reminders target players with an active ticket for the session first. If reminders are intended before ticket purchase, add explicit room-follow preferences and a bounded eligible-room audience. A reminder becomes stale at session start/cancel/expiry; dispatcher checks current session state immediately before channel delivery and suppresses stale reminders.
- “Next game available” is created only after a new future session persists and commits. Avoid spamming all users: default recipient is players who opted into the room or played/purchased in that room within a configurable lookback. Include a unique `(room_id, session_id, user_id, event_type)` key and per-user/category cooldown.
- Time values are stored UTC. Render local date/time using app locale and room/user zone as explicitly selected; use `BingoRoom.timezone` for room schedules. Never infer a device timezone from an untrusted notification payload.

## Database design (new V88+ migration proposal)

Use InnoDB, UTC timestamps, foreign keys where lifecycle permits, explicit indexes, and conservative retention. Exact widths/JSON column choice follow repository SQL conventions and production MySQL version.

| Table | Purpose / important columns | Constraints and notes |
| --- | --- | --- |
| `notification_outbox` | `id`, `event_key`, `event_type`, `schema_version`, `aggregate_type/id`, `occurred_at`, `payload_json`, `status`, `attempt_count`, `available_at`, `locked_by/until`, `processed_at`, `last_error_code` | Unique `event_key`; indexes `(status, available_at, id)` and `(locked_until)`; sanitized payload; no provider calls in originating transaction. |
| `player_notifications` | UUID/ID, `user_id`, `outbox_id` or `campaign_recipient_id`, `event_type`, `category`, `priority`, `title/body` localization keys + rendered or locale-neutral payload, validated `deep_link`, `created_at`, `expires_at`, `read_at`, `archived_at` | Unique `(outbox_id,user_id)` for event-derived notifications; inbox index `(user_id,created_at,id)` and unread query index. Do not duplicate sensitive source records. |
| `notification_deliveries` | `notification_id`, `channel` (`WEBSOCKET`, `FCM`, `EMAIL`), `status`, `attempt_count`, `available_at`, `locked_until`, `sent_at`, provider message ID, safe `last_error_code`, `last_error_at` | Unique `(notification_id,channel)`; retry index. Keep provider response bodies/tokens out of diagnostics. In-app persistence is not a delivery row. |
| `player_notification_preferences` | `user_id`, `category`, `channel`, `enabled`, `updated_at` | Unique `(user_id,category,channel)`; defaults from rules when row absent; user cannot change admin-controlled event rules. |
| `player_notification_devices` | `id`, `user_id`, `platform`, token ciphertext, token hash, app version, permission state, `last_seen_at`, `invalidated_at`, timestamps | Unique active token hash; no token in API response/log/audit. Revoke on logout/account invalidation as product decides. |
| `notification_rules` | `event_type`, `channel`, enabled, default priority, template version, `expires_after_seconds`, retry policy key, bounded config JSON, updated actor/time | Seeded catalogue; constrained code validation. Audit each admin-visible rule change. |
| `notification_templates` | `event_type`, `locale`, `channel`, `version`, title/body template, active status, actor/time | Unique event/locale/channel/version. Strict placeholder allowlist and length validation; no executable template expressions. |
| `notification_campaigns` | `id`, localized content, category, validated internal deep link, audience mode/filters, status/schedule window, created/published actor, timestamps | Audited lifecycle and idempotent publish. Immutable published content or explicit version history. |
| `notification_campaign_recipients` | campaign, `user_id`, expansion state / notification ID | Unique `(campaign_id,user_id)`; paged expansion and counts; audience snapshot supports audit and repeat safety. |
| `notification_event_audit` (optional if existing audit pattern is reusable) | rule changes, campaign lifecycle, manual retry/cancel, actor, time, reason | Prefer the platform’s existing audited operation framework where it can represent non-financial notification actions. |

Retention should distinguish inbox (product policy), outbox payload (short operational retention after processing), delivery metadata (long enough for support/operations), and Firebase tokens (until invalid/expired). Purge is a separately bounded scheduled cleanup; preserve campaign and administrative audit records per the established audit-retention policy.

## API contracts

All routes below are proposed under `/api/v1`; all player APIs require the existing PLAYER JWT and derive `user_id` from `BingoUserPrincipal`, never from caller-supplied ownership IDs. Use the existing validation, pagination and error envelope conventions.

| Method / route | Contract |
| --- | --- |
| `GET /player/notifications?cursor=&limit=&category=&unreadOnly=` | Cursor-paginated newest-first inbox; localized title/body selected by player locale; includes id, type, category, priority, created/expires, read flag and safe deep link. Excludes expired/archived rows by default. |
| `GET /player/notifications/unread-count` | Current player's unread non-expired count. |
| `POST /player/notifications/{id}/read` | Idempotently marks only caller-owned notification read; no arbitrary user ID. |
| `POST /player/notifications/read-all` | Idempotently marks caller's currently visible eligible notifications read; bounded cursor/limit if scale requires. |
| `GET/PUT /player/notification-preferences` | Read/update allow-listed category/channel booleans with optimistic version or idempotent update; reject attempts to override mandatory policy. |
| `POST /player/notification-devices` | Authenticated registration `{platform, token, appVersion, locale}`; validate lengths/enums, return device ID and permission state, never echo token. |
| `DELETE /player/notification-devices/{id}` | Revoke only caller-owned device registration. |
| `POST /player/notification-devices/{id}/heartbeat` (optional) | Update last-seen/app version without sending secrets; rate limited. |
| Existing `/player-app/messages` routes | Remain backward compatible. If admin chooses “also notify players,” create a separate explicit campaign from an announcement; do not silently convert every carousel/banner edit into a push. |
| `GET/POST/PUT /admin/notifications/campaigns[/{id}]`, `POST .../{id}/publish`, `POST .../{id}/cancel` | Require `STAFF_IDENTITY` and `NOTIFICATION_BROADCAST_MANAGE`; authoring, review, audience mode, scheduling and lifecycle are audited. |
| `GET /admin/notifications/campaigns/{id}/deliveries` | Requires `STAFF_IDENTITY` and notification-view permission; return paged aggregate counts and safe per-channel outcomes, never tokens, email addresses, provider bodies, or unrelated player data. |
| `GET/PUT /admin/notifications/rules` | Requires `STAFF_IDENTITY` and `NOTIFICATION_RULE_MANAGE`; allow-listed rule configuration is audited and validated against the code-owned catalogue. |
| `GET /admin/notifications/health` and `POST /admin/notifications/deliveries/{id}/retry` (optional) | Require their notification-view or `NOTIFICATION_RETRY` permissions; manual retry is audited and cannot bypass opt-out or expiry. |

WebSocket STOMP stays on `/ws`. Clients authenticate with existing `Authorization: Bearer …` CONNECT header and SUBSCRIBE `/user/queue/notifications`. Frames are hints; API fetch reconciles current inbox. REST remains the offline/replay contract.

## Notification event inventory

Priorities: **critical** (security/funds/session action), **high** (personal outcome/time-sensitive), **normal** (routine), **low** (optional engagement). Channels list means default eligible channels; `WS` mirrors every persisted notification only while online. Player preferences may disable optional push/email; in-app remains the canonical record for transactional events. Expiry is the latest time a notification remains actionable/relevant; unread inbox retention is separate.

| Event type | Source and trigger (actual source method / transition) | Recipient; category; priority | Default channels | Idempotency / deep link / expiry | Localization and privacy |
| --- | --- | --- | --- | --- | --- |
| `DEPOSIT_RECEIVED` | `WalletService.submitDeposit` after a new claim has been accepted and persisted; not on idempotent replay | Claim owner; wallet; normal | In-app, WS; optional push/email | `deposit:{id}:created`; `/wallet/deposits/{id}`; expire 30d | `en/am/ti`; no payment ref, evidence, or account details in push. |
| `DEPOSIT_APPROVED` | `DepositFinancialService.approve` then maker-checker `confirmApproval` when posting succeeds and status actually transitions | Claim owner; wallet; high | In-app, WS, push; optional email | `deposit:{id}:posted`; `/wallet`; expire 90d | Localized amount/currency may be shown in authenticated inbox; push should omit amount/balance. Do not notify at first-approver stage if funds are not yet posted. |
| `DEPOSIT_REJECTED` | `DepositFinancialService.reject` after successful final rejection | Claim owner; wallet; high | In-app, WS, push; optional email | `deposit:{id}:rejected:{transitionVersion}`; `/wallet/deposits/{id}`; 90d | Explain approved user-safe reason only; never disclose internal review evidence/notes. |
| `WITHDRAWAL_SUBMITTED` | `WithdrawalService.submit` after accepted request and reservation | Requesting player; wallet; normal | In-app, WS; optional push/email | `withdrawal:{id}:submitted`; `/wallet/withdrawals/{id}`; 30d | No payout destination details in push/email subject. |
| `WITHDRAWAL_COMPLETED` | `WithdrawalService.submitCompletion` / `complete` only when completion is committed | Requesting player; wallet; high | In-app, WS, push; optional email | `withdrawal:{id}:completed`; `/wallet/withdrawals/{id}`; 90d | No transfer reference or bank details. |
| `WITHDRAWAL_REJECTED` | `WithdrawalService.reject` after final rejection/refund transition | Requesting player; wallet; high | In-app, WS, push; optional email | `withdrawal:{id}:rejected:{transitionVersion}`; `/wallet/withdrawals/{id}`; 90d | Safe reason code only; keep internal review note private. |
| `TRANSFER_RECEIVED` | `WalletTransferService` successful player transfer commit; notify recipient (and optionally sender with separate event) | Recipient player; wallet; high | In-app, WS, push; optional email | `transfer:{id}:received:{recipientId}`; `/wallet/transfers/{id}`; 90d | Use app-safe display name only; never expose phone/account identifier or sender metadata not already authorized. |
| `TRANSFER_SENT` | `WalletTransferService` successful transfer commit | Sender; wallet; normal | In-app, WS; optional push/email | `transfer:{id}:sent:{senderId}`; `/wallet/transfers/{id}`; 90d | Omit destination identifiers; avoid duplicate if transfer state is later reversed (new compensating event only if supported). |
| `WALLET_ADJUSTMENT_POSTED` | `WalletAdjustmentService` actual player balance ledger posting (credit/debit) after approval/commit; not draft/review | Affected player; wallet; high | In-app, WS, push; optional email | adjustment/ledger transaction ID + transition; `/wallet`; 90d | Do not reveal operator identity or internal note; show generic approved reason only. |
| `SIGNUP_REWARD_GRANTED` | `SignupRewardService` grant/posting commit; distinguish eligible grant from actually posted amount | Reward recipient; rewards; normal | In-app, WS; optional push | grant ID + grant status; `/wallet/rewards`; 90d | No referral device/fraud signals. Confirm if pending grants should be surfaced separately. |
| `SESSION_TICKET_PURCHASED` | `BingoGameService.purchaseTicket` / `purchaseTickets` after ticket and debit transaction commit | Purchasing player; game; normal | In-app, WS; optional push | ticket purchase idempotency/transaction ID; `/games/sessions/{id}`; 30d | No ticket grid in push. Suppress if product deems receipt-like event redundant with wallet history. |
| `GAME_UPCOMING_REMINDER` | New notification reminder sweep over future OPEN session at configured offset; only currently eligible ticket holder or opted-in room follower | Eligible player; game; high | In-app, WS, push; optional email only if explicitly chosen | `(sessionId,userId,offset)`; `/games/sessions/{id}`; expires at scheduled start/cancel | Localized relative time and room/session name; recheck session state and ticket eligibility before sending. |
| `GAME_SESSION_SCHEDULE_CHANGED` | `BingoGameService.updateSession` when scheduled start or player-relevant session details change after tickets exist | Ticket holders; game; high | In-app, WS, push; optional email | session ID + persisted change version; `/games/sessions/{id}`; expire at new start/cancel | Do not notify on admin edits to internal-only fields; send only after commit and replace/suppress obsolete reminders. |
| `GAME_SESSION_STARTED` | `BingoGameService.startDueScheduledSessions` called from `GameScheduledJobs.runLiveDrawSweep`; state transition OPEN→active/live | Players with tickets for session; game; high | In-app, WS, push | `session:{id}:started`; `/games/sessions/{id}`; 24h | No ticket/player list. State is authoritative; reminder to open app only. |
| `GAME_WIN_READY` | `BingoGameService.submitWinClaim` or `submitAutomaticWinClaimsForSweep`, with winner determination from `GameWinnerService.winners`; only when an eligible claim becomes actionable | Winning ticket owner; game; critical | In-app, WS, push; optional email | claim ID + eligibility transition; `/games/sessions/{id}/claims`; expire at claim deadline | Avoid announcing identity/prize publicly; include private actionable prompt. Respect existing claim timing and game rules. |
| `GAME_PRIZE_CLAIMED_OR_SETTLED` | `BingoGameService.reviewWinClaim` when the final claim/entitlement or ledger posting commits | Claim owner; game; high | In-app, WS, push; optional email | claim/ledger ID + final transition; `/games/history`; 90d | Avoid card data and other winner details. Ensure not emitted on provisional claims. |
| `GAME_SESSION_CANCELLED_REFUND` | Session cancellation transition and `GameRefundService.refund` within owning game transaction; notify only ticket holders with actual refund ledger entry | Affected ticket owner; game/wallet; high | In-app, WS, push; optional email | session/ticket refund ledger id; `/wallet` or session; 90d | State amount only in authenticated detail; no other players' ticket/payout data. |
| `NEXT_GAME_AVAILABLE` | `RoomSessionCadenceService.ensureNextSession` / `scheduleAfterSuccessfulCompletion` after new future session commit | Room followers or opted-in recently active room players; game; normal | In-app, WS; optional push | `room:{roomId}:session:{sessionId}:available:{userId}`; `/games/rooms/{roomId}`; expires at session start/cancel | Requires recipient policy/room-follow model; avoid broad all-player fanout. Do not emit on idempotent “already exists.” |
| `PRIVATE_GAME_INVITATION` | `PrivateGameService.create` after invitation recipients persist | Each invited player; social; high | In-app, WS, push; optional email | invitation ID + recipient; `/community/private-games/invitations/{id}`; invitation expiry | Verify current invitation permission/response model; expose only inviter-safe name and game summary, never invite secret. |
| `PRIVATE_GAME_INVITATION_ACCEPTED_OR_DECLINED` | `PrivateGameService.acceptInvitation` / `declineInvitation` after invitation response transitions | Inviter/authorized host; social; normal | In-app, WS; optional push | invitation ID + response version; private-game detail; 30d | No disclosure outside authorized group. Notify inviter only if product confirms. |
| `SUPPORT_REPLY_RECEIVED` | `SupportService.addAdminReply` after commit; internal notes excluded | Player ticket requester; support; normal | In-app, WS; optional email | ticket ID + public message ID; `/support/tickets/{id}`; 90d | Never copy reply body into push; preview only if explicitly classified public and privacy reviewed. Existing email listener is currently process-local; outbox should supersede only after parity tests. |
| `SUPPORT_TICKET_STATUS_CHANGED` | `SupportService.updateStatus` when the player-visible status changes | Ticket requester; support; low/normal | In-app, WS; optional email | ticket ID + new state/version; `/support/tickets/{id}`; 90d | No staff-only notes or assignment details. |
| `PLAYER_VERIFICATION_UPDATED` | `AdminPlayerVerificationService.recordPlayerVerification` only when review result changes | Verified player; account; high | In-app, WS; optional email | player ID + review ID/state; `/profile/verification`; 90d | Say action/outcome at approved level; never attach documents, sensitive identifiers, reviewer notes, or fraud signals. Confirm whether this is currently player-facing. |
| `ACCOUNT_STATUS_CHANGED` | `AdminPlayerAccountService.updatePlayerStatus` after actual status transition (suspended/reactivated) | Affected player; security; critical | In-app, WS if session remains valid, email if verified address available | user ID + status transition/version; `/account/status`; no expiry while relevant (archive policy) | Email/locked-screen copy generic; no internal reason or staff note. Suppress delivery to disabled account where access is revoked but retain audit and allowed email policy. |
| `PLAYER_SECURITY_EVENT` | `AuthService.changeMyPin`, logout/session replacement or password/PIN security event only if product wants alert; exclude every login | Same player; security; high | In-app and email only for explicitly configured security events; push optional | security event ID + action; `/profile/security`; 30d | Never send credentials, token, IP/device fingerprint unless separately privacy-approved; account status/token revocation must not depend on send outcome. |
| `ADMIN_BROADCAST` | Explicit `PlayerAppContentService`/new campaign publish action with admin actor, valid schedule and recipient snapshot | Campaign-selected eligible players; announcement; normal (critical only for service outage approved flow) | In-app, WS, optional push/email by campaign and preference | campaign ID + user ID + publication version; validated internal link; campaign end/expiry | `en/am/ti` content, no sensitive audience leakage. Require preview, audience estimate, explicit confirmation, audit, rate/frequency caps, and no financial/service impersonation. |

**Implementation validation notes:** the precise deposit creation entry point and ticket purchase/claim settlement method names must be pinned to the service code before adding event writes. `WalletService` should be inspected for any distinct player-visible wallet transitions, but notification emission belongs in the transactional operation that actually posts the ledger entry, not a read/summary method. Event inventory intentionally excludes individual live draw calls: `live_call_panel.dart` already provides a player-controlled local alert mode, and sending every ball through persistent inbox/push would be noisy and operationally expensive. If server push of game calls is later desired, it should be a separate opt-in transient channel, not this durable event inbox.

## File-level implementation plan

No code changes are made in this planning phase. Expected files/classes when authorized to implement:

### Backend

- New `feature/notification` package: `NotificationEventWriter`, event enum/schema/payload validation, `NotificationOutboxRepository`, `NotificationDispatcher`, `NotificationRuleService`, `NotificationTemplateRenderer`, `PlayerNotificationService`, `NotificationDeliveryWorker`, channel adapters (`WebSocketNotificationSender`, `FcmNotificationSender`, `EmailNotificationSender`), preference/device services, controllers, DTOs, and entities/repositories consistent with existing architecture.
- `src/main/resources/db/migration/V89__central_player_notifications.sql` plus later narrowly scoped migrations for token/template/rule/campaign refinements; all schema changes forward-only.
- Existing source hooks: `PlayerAppContentService`/`AdminPlayerAppController` for explicit campaign bridge; `DepositFinancialService`, `WalletService`, `WithdrawalService`, `WalletTransferService`, `WalletAdjustmentService`, `SignupRewardService`; `BingoGameService`, `GameWinnerService`, `GameRefundService`, `RoomSessionCadenceService`, `GameLiveDrawService` only where state transition is owned; `PrivateGameService`; `SupportService`; `AdminPlayerAccountService`; `AdminPlayerVerificationService`; `AuthService` only for preference/device-independent security events. Prefer event writer helper after persistence and use unique event keys. Preserve all existing return types/status/ledger order.
- New `NotificationScheduledJobs` with separately configurable `app.notifications.enabled`, fixed-delay poll, bounded batch, lease/retry/backoff and process health; scheduled reminder and cleanup tasks separately configurable. Review `application.yml`, `application-dev.yml`, `application-qa.yml`, `application-prod.yml`, and `ScheduledProcessHealthRegistry`.
- `GameWebSocketConfig`, `GameWebSocketJwtChannelInterceptor`, `GameWebSocketRevocationChannelInterceptor`, `GameWebSocketSecurityConfig`: add the authenticated per-user queue without relaxing current authentication, inbound restrictions, or game subscription checks.
- `SecurityConfig`: ensure player routes are PLAYER-only and campaign/rules/delivery operations use staff identity plus explicit permissions; no accidental broad `/api/v1/admin/**` support grant for broadcasts.
- `common/email` existing `JavaMailSender` abstraction: channel adapter reuses provider config and never bypasses send safeguards.
- Backend configuration/dependency files `pom.xml` and env examples: optional FCM Admin SDK/config only after credential strategy is settled; disabled-by-default local/dev behavior and sanitized startup health.
- Backend tests: event atomicity/rollback, idempotency, duplicate concurrent dispatch, lease recovery, retries, preference filtering, ownership and role security, template locales/fallback, bad token invalidation, email provider failure, broadcast paging/cancel, reminder stale suppression, database upgrade and performance query plans.

### Player app

- `bingo-player/pubspec.yaml`, platform Android Gradle/manifest/resources and iOS Runner entitlements/plist/project: add Firebase Messaging, generated per-environment Firebase config and notification channel setup only after production Firebase app identifiers are provisioned. CI should inject config or validate checked-in public Firebase app config; service credentials remain server-side secrets.
- `player_notifications.dart`: keep local game-call MethodChannel API; add a distinct push initialization/token/permission/deep-link integration and tap routing, avoiding duplicate local display when foreground websocket/inbox already presents the same notification.
- `player_preferences.dart` plus profile/preferences screen: add server-loaded category/channel preferences and optimistic save/revert; preserve `notificationsEnabled` and `notificationMode` as game-call-only settings with migration/no reset.
- New notification API models/providers/repository, inbox screen/unread badge, read/mark-all state, cursor refresh and deep-link router. Extend existing `messages_screen.dart` only to link to or coexist with notification inbox; do not break `PlayerAnnouncement` model/API.
- STOMP client integration (existing game WebSocket client) to subscribe privately while authenticated, dedupe by notification ID, reconcile through REST and disconnect/clear state on logout/session replacement.
- `bingo-player/lib/l10n/app_{en,am,ti}.arb`: inbox categories, preferences, empty/error states, channel/permission explanation, fallback-safe system templates. Use current locale conventions.

### Admin, operations and delivery pipeline

- `bingo-admin/src/features/playerApp/PlayerAppPage.tsx` may link to a separate `notifications` feature; add campaign compose/preview/audience/cadence page, localization validation, publish confirmation, lifecycle and aggregate delivery status. Add API client, route/navigation, RBAC-gated actions and unit/component tests.
- Backend actuator/admin health aggregation: queue depth, oldest pending age, retry/failure/dead-letter counts, FCM invalid token rate, email failure count, scheduled job last success. Never include recipients, tokens, message body or provider secrets.
- `.github/workflows/pr-validation-pipeline.yml`, `validate-application-deployment.yml`, mobile CI and deploy workflows: compile/test Flyway, validate config placeholders, build Android/iOS flavors, verify Firebase app config matches environment, verify secrets are present only for deployments that enable FCM. No secret values in logs/artifacts.
- Deployment runbooks / environment examples: Firebase service identity setup, rotation, token privacy/retention, email policy, retry replay, emergency disable switch, database indices/backups and provider outage response.

## Implementation phases

1. **Product and policy decisions:** mandatory vs optional categories, default reminder offsets, room follower eligibility, verification/security message policy, broadcast permissions and approval model, inbox retention, email consent, FCM projects/environments, and Firebase service identity. Confirm translations and whether push permission is requested at onboarding or just-in-time.
2. **Foundation and migration:** add schema, event catalogue, outbox writer, idempotency keys, bounded claimant/lease and rule/template seed data. Add transaction rollback and upgrade tests. No external channel enabled.
3. **Persistent inbox/preferences:** player REST endpoints, locale selection, UI inbox/read state and sync preferences. Bridge one low-risk event and prove replay/ownership/security; preserve announcements and local game-call preferences.
4. **Business event coverage:** wallet, game, community, support, account and verification hooks in incremental groups. Add deep-link destinations and event-specific tests; verify no duplicate triggers from retries, repeated approvals or periodic jobs.
5. **WebSocket:** authenticated user queue frames and Player subscription/reconciliation; verify user isolation, expiry/revocation, reconnect recovery and no client publish route.
6. **FCM and optional email:** provision environment-specific Firebase, token API and platform handling; implement preferences, safe push payload and provider errors. Enable by environment/category behind kill switches; migrate any existing account/support email only after parity and idempotency evidence.
7. **Scheduled reminders and next-game availability:** implement eligibility queries, per-room preferences if approved, configurable offset sweeps, stale checks, cooldown and race tests. Track job health.
8. **Admin campaigns/rules and operational rollout:** audited compose/preview/publish, paged recipient expansion, rule constraints, monitoring dashboards/runbooks, feature flags and staged rollout by environment.

## Risks and mitigations

| Risk | Mitigation |
| --- | --- |
| Financial/game transaction latency or changed semantics | Insert only small outbox row in existing transaction; no provider I/O; do not alter status/ledger workflow; event insert rollback follows business commit. Load test hot aggregates. |
| Duplicate or lost notifications | Unique event, recipient and channel keys; leases, retry schedule, API reconciliation; document provider-boundary at-least-once semantics and client dedupe. |
| One backend process crash or multi-instance duplicate workers | MySQL claim locks + expiring leases and unique keys; no in-memory queue as source of truth. Simple WebSocket broker remains best effort; replay via inbox. |
| Duplicate or misleading financial message | Emit only after final persisted posting/transition; transition version and ledger ID; no user-facing message from admin approval draft or failed transaction. |
| PII leakage via lock screen, logs, WebSocket or push provider | Minimal generic payloads, allow-listed template fields, structured safe error codes, encrypted/no-log tokens, API authorization before details, privacy review. |
| Firebase/APNs outage, invalid config or tokens | Channel isolation, exponential retry with jitter/cap, terminal invalid token handling, per-environment kill switch, health alert; in-app inbox remains available. |
| Email delivery duplication/failure | Reuse `JavaMailSender`, send outside transaction, delivery attempts tracked; avoid replacing existing support/admin mail until equivalence is proved. |
| Broadcast abuse or accidental mass send | Explicit `NOTIFICATION_BROADCAST_MANAGE` permission, localized preview, audience size, publish confirmation, immutable audit, rate/frequency caps, cancel-before-expansion and no automatic send on announcement edit. |
| Notification fatigue | Preferences, opt-in push, room interest, dedupe, per-category cooldown and event prioritization; no per-ball durable notifications. |
| Localization mismatch or unsafe template input | Versioned templates with allow-listed placeholders, all supported locales, explicit fallback visibility, formatting/escaping tests. |
| Reminder sent after schedule changes/cancellation | Re-read session state/eligible ticket immediately before enqueue/send, expire at start, invalidate pending work on state transition. |
| Migration/table growth | Query/index review, bounded cleanup, payload minimization and distinct retention for inbox/outbox/delivery/audit; monitor row growth and slow queries. |
| Push-specific dependency/CI drift across mobile platforms | Environment matrix, platform CI builds, Firebase config validation, staged internal distribution, never commit private service credentials. |

## Testing and acceptance strategy

- **Transaction/outbox:** integration tests prove business write + outbox are atomic, rollback emits no event, outbox insert failure aborts only the same business transaction (explicitly review acceptable behavior per event), and duplicate request/idempotency replay does not create a second event.
- **Worker reliability:** concurrent MySQL workers do not claim the same work; crashed lease is reclaimed; bounded batch and backoff work; poison row reaches terminal/dead state with safe alert; expired events are suppressed; cleanup is bounded.
- **Privacy and authorization:** player A cannot list/read/mark player B's items or register/delete B's devices; support cannot publish broadcasts/change rules; revoked/suspended/player-session tokens cannot remain subscribed; all client STOMP MESSAGE and `/app/**` remain denied.
- **Business event matrix:** each event has positive and negative tests for trigger/no-trigger, recipient(s), final status, unique key, category, channel preference, expiry and safe payload. Include maker-checker deposit, withdrawal reject/refund, transfer bilateral parties, adjustment posting, signup reward, private invitation response, support public reply vs internal note, verification and account status.
- **Scheduled/game:** two-offset reminder de-duplication; cancellation/reschedule/start racing worker; session cadence creates exactly one availability event; eligibility/rate limits; room/user time zones and DST boundaries; daily status sweep never duplicates notifications.
- **Channels:** WebSocket recipient isolation and reconnect replay; FCM payload/tap/permission/invalid-token handling on Android and iOS internal builds; email templates, consent/preferences and provider timeout/retry. Use provider fakes in unit/CI; no production send in tests.
- **Localization/UI:** English/Amharic/Tigrinya rendering and fallback, RTL/layout if applicable, screen reader labels, deep link auth gates, unread count/read-all, offline reconnect/dedupe, device permission denied, and legacy local-call preference unchanged.
- **Database/deployment:** upgrade from V87 with data preserved, fresh schema, migration guard, query plans for inbox/outbox/fanout, rollback/deploy compatibility, secrets absent from logs/artifacts, feature disabled with missing provider config.
- **Operational acceptance:** dashboards show oldest outbox age, queued/retry/dead counts and channel failure trends; alerts verified; runbook exercises provider outage, disable/reenable, manual audited retry, token rotation and retention cleanup.

## Open product decisions before implementation

1. Are financial/security notices non-disableable in-app, and which may use email without opt-in under the product's consent rules?
2. Should upcoming reminders go only to ticket holders or also to explicit room followers? What offsets and quiet hours apply?
3. Who may publish player-wide/segmented broadcasts, and is a second-person approval needed above an audience threshold?
4. Should announcement publishing have an explicit “send as notification” option, or should campaigns remain entirely separate?
5. Which existing verification and security changes are intended to be player-visible?
6. Which Firebase projects/bundle IDs/package IDs and secret-provisioning process are approved for dev, QA, staging and production?
7. What are inbox, delivery-attempt, outbox-payload and device-token retention periods, and what is the support/audit access policy?

