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
