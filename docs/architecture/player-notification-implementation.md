# Centralized Player Notification Implementation

This document describes the current implementation in the `functional-review` working tree. Detailed event mappings and operations are maintained in the linked topic documents below. The latest retained readiness evidence is the [2026-12-26 notification production-readiness report](./notification-production-readiness-2026-12-26.md); its results are tied to that tested source and are not current certification.

## Architecture and storage

- The Spring Boot backend owns notification events, localized snapshots, recipients, delivery attempts, preferences, device tokens, rules, broadcasts, and game reminder schedules in MySQL.
- Flyway migrations V89–V98 add the schema in forward-only increments. Run them against a disposable MySQL 8 database before release; migration execution was not verified in the current QA environment.
- Domain services write notification outbox events through `NotificationEventService` in their existing transactions. A rollback removes the event with the business write. The scheduled workers only claim committed rows.
- MySQL unique keys, `FOR UPDATE SKIP LOCKED`, leases, restart recovery, bounded retries, and exponential backoff protect concurrent processing. External provider calls use an isolated bounded notification executor, separate from the game drawing scheduler.
- Persistent recipient read state is independent of channel delivery state. Existing Player App announcement routes and read rows remain supported; the Notification Center synchronizes the legacy records.

```mermaid
flowchart LR
    DOMAIN[Business service transaction] -->|event + source change| OUTBOX[(Notification outbox)]
    OUTBOX --> WORKER[Bounded dispatch workers]
    RULES[Admin rules and templates] --> WORKER
    PREFS[Player preferences and devices] --> WORKER
    WORKER --> INBOX[(Player notification inbox)]
    WORKER --> DELIVERY[(Channel delivery attempts)]
    INBOX --> REST[Player REST API]
    DELIVERY --> WS[Authenticated user WebSocket]
    DELIVERY --> FCM[Firebase Cloud Messaging]
    ADMIN[Admin operations] --> RULES
    PLAYER[Player app] --> REST
    PLAYER <-->|best-effort hint| WS
```

## Player APIs

Player APIs derive ownership from the authenticated player principal and use 404 behavior for IDs outside that player's inbox. Read actions are idempotent. Listing supports server pagination, stable sorting, category/read filters, UTC date bounds, localized snapshots, and unread counts.

- `GET /api/v1/me/notifications`
- `GET /api/v1/me/notifications/unread-count`
- `GET /api/v1/me/notifications/{id}`
- `PATCH /api/v1/me/notifications/{id}/read`
- `POST /api/v1/me/notifications/read-all`
- `GET /api/v1/me/notification-preferences`
- `PUT /api/v1/me/notification-preferences`
- `POST/DELETE /api/v1/me/notification-devices` for player-owned FCM token registration and removal.

## Implemented business integrations

- [Wallet and reward events](./wallet-notification-events.md): deposit and withdrawal transitions, committed refunds, transfers, approved adjustments, signup/referral/promotional rewards, and daily challenge points.
- [Game, claim, prize, and ticket events](./game-notification-events.md): server-validated win claims, claim decisions and expiry, committed ticket purchases/refunds, public game lifecycle, and session participants.
- [Account and support events](../player-account-support-notifications.md): existing account, verification, session-security, private-game membership, and support lifecycle triggers only.
- [Durable game reminders](../game-reminder-scheduler.md): persisted UTC schedules, configured intervals, bounded recipient paging, revalidation at send time, quiet hours, opt-out, restart recovery, and stale schedule invalidation.
- [Admin notification module](./notification-admin.md): Admin-only operational overview/history, versioned templates, category/channel rules, reminder settings, and eligible delivery retry. Existing Player App Content remains the announcement editor; a second broadcast store is not used.

Event names are tied to actual source transitions documented in those inventories. No artificial financial or game statuses were introduced. Next-game creation events are distinct from general availability, private audiences stay restricted, and a committed refund uses a combined outcome notification.

## Templates and languages

Templates support English (`en`), Amharic (`am`), and Tigrinya (`ti`). Existing `users.preferred_language` remains authoritative, with English fallback. Event-specific allowlists are enforced by `NotificationTemplateCatalog`; `NotificationTemplateRenderer` performs literal variable substitution only. It does not evaluate expressions or execute code.

Rendered notification and safe lock-screen push text are snapshotted when the event is created. Template edits therefore affect future notifications only. UTC instants are stored; the Player App formats dates in device-local time and uses its existing Ethiopian/Gregorian calendar preference. Financial, authentication, phone, internal review, and private administrative data are excluded from approved template variables and push copy.

Administrators maintain validated, immutable template versions through the audited Admin API. The Admin UI validates and previews versions before saving. See [notification-admin.md](./notification-admin.md) for API and current page coverage.

## Push and real-time behavior

- FCM is implemented as the PUSH `NotificationDeliverySender`. Credentials and token-protection keys are environment supplied; device tokens are encrypted at rest and fingerprinted. Invalid tokens are removed, provider failures are classified, and retries are bounded.
- Push is globally disabled by default. It can be enabled only with an environment-specific project, credential file, encryption/fingerprint keys, and deployment configuration. No Firebase credential file is included in the repository.
- In-app records remain authoritative. FCM acceptance is not equivalent to confirmed handset delivery; Admin metrics preserve that distinction. Firebase, Play Services, OS permission, and real-device behavior were not exercised in this review.
- Authenticated players subscribe to `/user/queue/notifications`. Routing uses the authenticated database player ID. Token expiry, revocation, account status, and replaced player sessions are rechecked. WebSocket hints are best-effort; Flutter reconciles from REST after reconnect/resume and deduplicates event IDs.
- Existing live-game WebSocket events, local number-call sounds, and winning alerts remain separate.
- The existing SMTP/Graph email infrastructure is present, but there is currently no notification EMAIL delivery sender; EMAIL preferences/rules must remain non-functional until that adapter and its tests are implemented.

See [FCM setup](../fcm-setup.md) for developer/deployment configuration and troubleshooting.

## Configuration and operations

`app.notifications.scheduled-dispatch-enabled` controls scheduled outbox/delivery work. `app.notifications.external-delivery-enabled` is the external-delivery kill switch. Worker batch size, poll delays, lease duration, retry limit, and executor bounds are configured under `app.notifications.*`. Test configuration disables both dispatch and external delivery.

The separate game reminder scheduler can be disabled globally and supports configurable intervals, eligible audience modes, per-room overrides, opt-in push, timezone-aware quiet hours, frequency limits, expiration, and bounded recovery. See the scheduler guide for replay/recovery steps. Do not replay expired reminders as a burst after downtime.

## Verification status

The latest retained component results and environment constraints are in the
[2026-12-26 notification production-readiness report](./notification-production-readiness-2026-12-26.md).
That report records a NO-GO and is evidence for its tested source baseline,
not a later connected-delivery or release certification.

## Known limitations and follow-up

- The Admin page links to the existing announcement editor. Draft/scheduled mass-broadcast authoring, audience preview/count, cancellation, and per-broadcast reports have not been added.
- Reminder settings are configurable through backend APIs. Some per-room override administration is not yet represented in the Admin UI.
- Push delivery is not verified against a non-production Firebase project/device; email notification delivery has no adapter.
- No representative 1k/10k/100k recipient load test has been run. DB migration/locking behavior, multi-instance delivery, scheduler lag, memory/pool impact, and live-game draw latency need measured QA results.
- Production rollout remains NO-GO until the isolated MySQL, full Admin, Playwright, and external Firebase checks in the production-readiness report pass.
