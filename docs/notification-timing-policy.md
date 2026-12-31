# Notification timing policy

Channel eligibility is evaluated independently from timing. Admin event defaults, Admin category rules, Player category preferences, global push preference, provider availability, and the device's current permission/token must all allow a push before it is sent. Timing rules never enable a disabled channel. Mandatory financial and security inbox history is durable and is not hidden or deleted by optional delivery settings.

## Decision matrix

| Notification category / priority | Quiet hours | Frequency limit | Notes |
| --- | --- | --- | --- |
| Deposit, withdrawal, claim, prize, wallet, ticket, security (any priority) | Bypass | Bypass | Immediate when the relevant external channel is enabled; in-app financial/security history remains durable regardless of channel settings. |
| Account security events | Bypass | Bypass | Includes `PLAYER_SECURITY_EVENT` and recognized security event types even when categorized as ACCOUNT. |
| HIGH or CRITICAL (any category) | Bypass | Bypass | Priority is an explicit urgency override; ordinary channel eligibility still applies. |
| Support and general account messages (LOW/NORMAL) | Apply Player quiet hours | None | Configurable timing comes from the Player's quiet-hour setting. |
| Game reminders, private game events, announcements, rewards (LOW/NORMAL) | Apply Player quiet hours | Apply Player interval | The configured frequency interval is checked separately for each exact category and channel. |
| Other optional categories (LOW/NORMAL) | Apply Player quiet hours | None | No category frequency bucket unless classified above. |
| Any expired notification | No delivery | No delivery | Expiration takes precedence over timing and retry. |

Quiet-hour boundaries are evaluated in the Player's stored IANA timezone (for example, `America/Los_Angeles`), including daylight-saving transitions. If a legacy row contains an invalid timezone, delivery calculation falls back to UTC; preference updates validate timezone IDs.

The Player frequency preference remains one interval applied separately to each frequency-limited category. A successful game reminder therefore cannot delay an announcement, reward, or financial notification. Game reminders also retain their existing Admin reminder schedule, quiet hours, frequency limit, room override, audience, and explicit public opt-in checks; mutable Admin reminder quiet/frequency settings are rechecked immediately before provider delivery. Public opt-in does not override any Admin event or category setting. Provider permission and token validity remain enforced immediately before push delivery.

Template rows do not define priority; priority is assigned to each notification event by its producer. Existing event producers use HIGH for urgent game/claim and completed financial state changes, NORMAL for routine updates and campaigns, and CRITICAL remains available for exceptional urgent events. The timing policy treats both HIGH and CRITICAL as immediate regardless of category.

## Push delivery eligibility

Optional push eligibility is checked when work is created and again
immediately before provider delivery. Every applicable condition is
conjunctive; a queued delivery is not a promise that it will be sent.

| Decision | General push | Game reminder push | Public game discovery push |
| --- | --- | --- | --- |
| External delivery | Must be enabled | Must be enabled | Must be enabled |
| Provider | Configured and available | Configured and available | Configured and available |
| Admin category/channel rule | Category PUSH rule must be enabled | GAME PUSH rule must be enabled | GAME PUSH rule must be enabled |
| Admin event/channel default | Event PUSH default must be enabled | `GAME_UPCOMING_REMINDER` PUSH default must be enabled; public opt-in cannot override it | Event PUSH default must be enabled |
| Reminder feature setting | Not applicable | Reminder settings and push must be enabled; the configured interval must remain active | Not applicable |
| Room override | Not applicable | Room must be active, reminders enabled, and audience mode must permit the recipient | Not applicable |
| Player global setting | Global push must be enabled | Global push must be enabled | Global push must be enabled |
| Player category/event setting | Matching category PUSH preference must be enabled | GAME/PUSH preference must be enabled; public opt-in does not replace it | Dedicated public-game reminder opt-in must be enabled; it is separate from the GAME category preference |
| Audience | Recipient must be in the event audience | Ticket holder or private-game member; public nonparticipants require public opt-in, public audience mode, and any applicable room subscription | Applies to `NEXT_GAME_AVAILABLE`, `GAME_AVAILABLE`, and `GAME_REGISTRATION_OPENED` public events |
| Account and session | Active player account and current player session | Active PLAYER account, current session, OPEN game, current schedule/version/start time, valid room/interval/audience, and unexpired reminder | Active player account and current player session |
| Device | At least one active Android token; recheck token before FCM | Same | Same |

A missing or false optional-delivery setting fails closed. Private-game
nonmembers are never eligible, regardless of public opt-in. Cancelled,
started, or rescheduled sessions invalidate old queued reminders. Changing
Admin rules, Player preferences, account status, membership, game state,
device permission, or token after enqueue takes effect at the final check.
Inbox history is retained independently of optional push delivery.

General push preferences and the dedicated public-game opt-in are separate.
For scheduled reminders, public opt-in only selects a nonparticipant into the
audience; it does not enable global push, the GAME/PUSH preference, or any
Admin control. Public discovery opt-in is rechecked at delivery and likewise
cannot override global or Admin settings.

FCM delivery is at-least-once: a provider may accept a request while its
response times out, so a retry can produce a duplicate push. The backend does
not claim exactly-once provider delivery.
