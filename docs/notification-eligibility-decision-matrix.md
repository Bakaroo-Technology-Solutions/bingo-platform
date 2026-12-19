# Notification eligibility decision matrix

This matrix describes the checks made for each optional external push. Eligibility is evaluated when work is created and is re-evaluated immediately before provider delivery. A queued delivery is not a promise that it will be sent.

| Decision | General push | Game reminder push |
| --- | --- | --- |
| External delivery setting | Must be enabled | Must be enabled |
| Provider | Configured and available | Configured and available |
| Admin category/channel rule | Category PUSH rule must be enabled | GAME PUSH rule must be enabled |
| Admin event/channel default | Event PUSH default must be enabled | `GAME_UPCOMING_REMINDER` PUSH default must be enabled; public opt-in cannot override it |
| Reminder feature setting | Not applicable | `game_reminder_settings.enabled` and `push_enabled` must both be on; configured interval must still be active |
| Room override | Not applicable | Room must be active and reminders enabled; its audience mode must permit the recipient |
| Player general push setting | `player_notification_settings.push_enabled` must be on | Must be on, independently of public game opt-in |
| Player category setting | Matching category PUSH preference must be on | GAME/PUSH preference must be on; public opt-in does not replace it |
| Audience | Recipient must be in the event audience | Ticket holder or private-game member; a public nonparticipant needs public opt-in, public audience mode, and any applicable room subscription |
| Account status | Active player account | Active account with PLAYER role |
| Event validity | Notification must not be expired | Session must remain OPEN with its queued version and start time; room, interval, and schedule must remain eligible; reminder must not be expired |
| Device | At least one active Android token for the current player session; token is rechecked before FCM call | Same |

All applicable rows are conjunctive. A false or missing optional external-delivery setting fails closed. The provider can accept a request while its response times out; retry is therefore at-least-once and may result in duplicate push delivery. The backend does not claim exactly-once FCM delivery.

## Game reminder audiences

| Recipient and game | Eligible audience condition |
| --- | --- |
| Public game ticket holder | Current ticket, active player, configured reminder audience, and all push controls above |
| Public game nonparticipant | Explicit public reminder opt-in, public audience enabled globally and for the room, room subscription if the player has subscription rows, and all push controls above |
| Private game ticket holder or member | Current ticket or current `private_game_members` membership, and all push controls above |
| Private game nonmember | Never eligible, regardless of public opt-in |
| Cancelled, started, or rescheduled session | Not eligible for the old queued reminder |
| Expired reminder or revoked/expired device session | Not eligible |

Changing Admin rules, event defaults, reminder settings, room overrides, Player preferences, account status, game state, membership, or device permission after enqueue takes effect at the final delivery check. Existing inbox history is retained; these controls govern optional delivery, not deletion of records.

General push settings and the dedicated public game reminder opt-in remain separate. Turning on the public opt-in only selects the player as a possible public-game audience member; it does not turn on global push, GAME/PUSH, or any Admin control.
