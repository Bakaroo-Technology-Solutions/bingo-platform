# Game reminder scheduler

## Scheduling behavior

`GameReminderScheduledJobs` polls every 30 seconds by default and submits cycles to the bounded `notificationExecutor`. It does not use the game drawing executor or call live draw methods. Each cycle materializes a bounded page of eligible `OPEN` sessions, using `bingo_sessions.scheduled_start_at` as the authoritative UTC start, then claims up to 200 due rows. The materialization cursor wraps so sessions beyond the first page and sessions changed after a prior scan are revisited.

Default settings enable only the 10 minute reminder for ticket holders, delivered in-app. Push and public reminders start disabled. The default recovery window is 10 minutes: a reminder that became due during a short outage can be delivered once, while older missed reminders expire. Each outbox event expires at game start. Event keys include session, schedule version, start instant, interval, and player; the schedule table has a matching unique constraint. A reschedule invalidates prior pending schedules through the existing notification event service; the changed session version produces new identities.

At dispatch, the scheduler rechecks `OPEN` state, current start and version, active room and player, player role, ticket/private-game membership or public opt-in, room subscription and private-room rules. Cancelled, started, rescheduled, unauthorized, unsubscribed, disabled-room and quiet-hour reminders are skipped. Private game members as well as ticket holders are considered registered participants. Quiet hours use the administrator-configured IANA timezone, including daylight saving transitions. Reminder start times are rendered in the room's timezone; stored values remain UTC. Per-player frequency limits apply only to game reminder notifications. Each reminder exposes `groupKey=game-reminder:{sessionId}` so clients can group intervals for the same game.

Push delivery performs a second eligibility check immediately before FCM. It combines the Admin event PUSH default with the Admin GAME/PUSH category rule, global reminder PUSH switch, current interval and room audience controls, Player global push and GAME/PUSH preferences, active game audience, expiry, active player session and valid device token. Public opt-in only selects public nonparticipants as possible recipients; it never overrides any Admin switch or the separate global/category Player push settings. See the [notification timing policy](notification-timing-policy.md#push-delivery-eligibility) for the full eligibility matrix.

Ticket-holder recipients are selected in SQL. Optional public recipients require the player's explicit public-reminder opt-in. Room subscriptions narrow that player's public audience; once a player has room subscription rows, only enabled rooms are selected. Public fanout is never used for private sessions. Audience materialization uses persistent keyset cursors in pages of 500 recipients, capped at 100 pages per cycle; opting in resets unfinished public cursors so eligible players can be discovered. Notification event creation uses the existing transactional outbox, and external provider retries remain in the delivery worker.

## Configuration APIs

All admin routes require `ADMIN`:

- `GET /api/v1/admin/game-reminders`
- `PUT /api/v1/admin/game-reminders`
- `GET /api/v1/admin/game-reminders/rooms/{roomId}`
- `PUT /api/v1/admin/game-reminders/rooms/{roomId}`

The global `PUT` replaces the active interval set. Intervals are whole minutes from 1 through 1,440; duplicates are rejected. It also controls global enablement, audience mode, in-app/push channels, quiet hours and timezone, frequency limit, expiry, and maximum scheduling range. Room overrides can disable reminders or select a recipient mode; null recipient mode inherits the global mode.

Player opt-in routes require `PLAYER`:

- `PUT /api/v1/me/game-reminders/public-opt-in` with `{ "enabled": true|false }`
- `PUT /api/v1/me/game-reminders/rooms/{roomId}` with `{ "enabled": true|false }`

These preferences are separate from the existing language and notification-category preferences.

## Operations and recovery

`APP_NOTIFICATIONS_SCHEDULED_DISPATCH_ENABLED=false` disables scheduled notification processing, including reminder materialization and dispatch. `APP_NOTIFICATIONS_EXTERNAL_DELIVERY_ENABLED=false` disables external push/email provider delivery while retaining the in-app outbox path. The scheduler heartbeat is exposed through `ScheduledProcessHealthRegistry` and the admin system-health response as `GAME_REMINDER_SCHEDULER`.

Schedules are persistent. Multiple instances claim rows with an atomic status/lease update and unique lease owner. Expired leases are recovered after restart; attempts are bounded to three with 15 and 30 second backoff. Provider failures do not recreate reminders: the outbox event is unique and delivery retries are tracked independently. Inspect `game_notification_schedules` for `FAILED`, `EXPIRED`, `SKIPPED`, `last_error_code`, and attempts; inspect `notification_deliveries` for provider delivery outcomes. Correct the underlying configuration or database/provider issue before manually retrying failed work. Do not reset old reminder rows to pending after their start-time expiry.

Migration `V95__configurable_game_reminder_scheduler.sql` adds global and room configuration, explicit opt-in/subscription data, versioned schedule identity, leases, and retry fields. It does not alter financial or game state.

## Validation and current limitations

Pure policy tests cover interval bounds, recovery expiry, timezone quiet hours, opt-out, private access, cancellation, and stale schedule versions. MySQL integration coverage still requires the configured `BINGO_MAVEN_MYSQL_URL`. The reminder worker uses database-side `INSERT ... SELECT` fanout for ticket holders and opted-in public recipients, while limiting session materialization and dispatch batches.

Migration `V89__central_player_notifications.sql` declares the schedule FK against the repository's `bingo_sessions` table. Migration `V95__configurable_game_reminder_scheduler.sql` also drops and recreates the constraint against `bingo_sessions` for databases that recorded the earlier draft form. The develop branch's V88 migration snapshots scheduled reports; notification migrations therefore start at V89. If any separate database has already recorded an earlier notification migration checksum, do not replace that applied migration there; reconcile it through a forward-only migration after inspecting that database's Flyway history.
