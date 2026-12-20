# Notification broadcast scalability

## Processing model

Outbox fanout uses `notification_events` as the durable broadcast job record. It captures an upper user-ID bound, materializes at most one keyset page at a time, and persists both the audience cursor and the delivery cursor. Each page inserts recipients and the three channel-delivery rows in batches and commits in its own transaction. Existing unique keys on `(notification_id,user_id)` and `(recipient_id,channel)` make page replay idempotent. A restart resumes from the committed cursors after the event lease expires.

Announcement publication now enqueues the active-player audience instead of synchronously inserting one recipient row per player in the publishing transaction. Explicit recipient lists still deduplicate in memory and use a database batch insert, with the existing 500-player API bound.

Game reminder materialization retains its durable audience cursors, limits one materialization transaction to ten 500-player pages, and no longer advances the session cursor past an unfinished session. Due reminder rows include interval eligibility in their initial query; frequency locks and previous-reminder checks are acquired/read in batches. Game reminder jobs use a separate single-thread bounded executor from outbox and provider delivery; live game draw scheduling remains on its own executors.

## Operational metrics

Micrometer gauges are refreshed every 15 seconds by default:

- `bingo.notifications.outbox.pending`
- `bingo.notifications.deliveries.pending`
- `bingo.notifications.deliveries.oldest.pending.age.seconds`
- `bingo.notifications.broadcast.progress.recipients`
- `bingo.notifications.broadcasts.active`
- `bingo.notifications.processing.throughput.per.second`
- `bingo.notifications.delivery.retries`, `bingo.notifications.outbox.retries`
- `bingo.notifications.deliveries.failed`, `bingo.notifications.deliveries.expired`
- `bingo.notifications.executor.active`, `.pool.size`, `.queue.size`
- `bingo.notifications.game.reminder.executor.active`, `.pool.size`

## Synthetic load harness and measurements

`NotificationBroadcastLoadTest` creates only synthetic users in the disposable MySQL catalog enforced by `MySqlIntegrationTest`, uses a fake push sender, and covers 1,000, 10,000, and 50,000 players. It prints fanout and end-to-end time, MySQL `Com_select`/`Com_insert`/`Com_update` deltas, InnoDB inserted-row delta, before/after running-thread counts, heap delta, fake-provider sends, and a game-reminder materialization latency probe while fanout is active. The test is opt-in:

```powershell
$env:BINGO_NOTIFICATION_PERF_TESTS = 'true'
mvn -Dtest=NotificationBroadcastLoadTest test
```

The harness was added in this change but has **not produced valid measurements in this workspace**: Maven compilation fails inside the installed JDK compiler while closing `spring-boot-starter-jackson-4.1.1.jar` with a Windows `AccessDeniedException`, before tests start. No performance figures are fabricated; run the command in the isolated MySQL test environment and append its `NOTIFICATION_PERF` output here before using this as a capacity benchmark. MySQL global status deltas are server-wide; run without other workload for clean attribution.

| Synthetic players | Fanout time | Total time | Select / insert / update delta | InnoDB rows inserted | Heap delta | Reminder probe |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1,000 | Not measured | Not measured | Not measured | Not measured | Not measured | Not measured |
| 10,000 | Not measured | Not measured | Not measured | Not measured | Not measured | Not measured |
| 50,000 | Not measured | Not measured | Not measured | Not measured | Not measured | Not measured |

## Initial production configuration

Start with a 500-recipient page, two provider/outbox workers with a zero-capacity handoff queue, and a separate one-thread game-reminder executor. Keep claim batch size at 20 and lease duration at 60 seconds; the outbox renews its lease once per committed page. The game-reminder materializer caps itself at 10 audience pages per transaction and due dispatch remains capped at 200 records. Increase the broadcast page only after measuring database lock time, InnoDB write pressure, heap headroom, and game-reminder probe latency on production-like data.

The controls are `APP_NOTIFICATIONS_BROADCAST_PAGE_SIZE`, `APP_NOTIFICATIONS_EXECUTOR_CORE_SIZE`, `APP_NOTIFICATIONS_EXECUTOR_MAX_SIZE`, `APP_NOTIFICATIONS_GAME_REMINDER_EXECUTOR_CORE_SIZE`, and `APP_NOTIFICATIONS_GAME_REMINDER_EXECUTOR_MAX_SIZE`. Both executors use direct handoff; polling stops claiming work when all workers are occupied.
