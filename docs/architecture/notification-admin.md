# Notification Management Admin

The Admin Notification Center is permission-filtered in `AppRouter`; backend
methods default-deny and require effective staff permissions. Viewing requires
`NOTIFICATION_VIEW`, template changes require `NOTIFICATION_TEMPLATE_MANAGE`,
rule and reminder changes require `NOTIFICATION_RULE_MANAGE`, and retries
require `NOTIFICATION_RETRY`. Navigation visibility is not an authorization
boundary. Notification and recipient details are queried from the central
MySQL notification tables; administrative changes to templates, channel
rules, delivery retries and game reminder configuration are audit logged.

## Admin endpoints

- `GET /api/v1/admin/notifications/overview`: persisted counts, category/channel volumes and delivery semantics. Scheduler and push health report `UNKNOWN` until a health signal is available.
- `GET /api/v1/admin/notifications/history`: server pagination and filters for player ID, event type, category, channel, priority, delivery status, read status and UTC date bounds.
- `GET /api/v1/admin/notifications/history/{notificationId}?playerId=...`: localized content and delivery detail, scoped to one recipient.
- `GET /api/v1/admin/notifications/templates` and `POST /api/v1/admin/notifications/templates/{eventType}/{locale}`: read and create immutable versions in English, Amharic or Tigrinya. The renderer validates catalog variables, safe content and push copy before a version is stored.
- `PUT /api/v1/admin/notifications/templates/{id}/active`: set template active state.
- `GET /api/v1/admin/notifications/rules` and `PUT /api/v1/admin/notifications/rules/{category}/{channel}`: update existing category/channel rules. Essential in-app financial, prize, claim, account and security records cannot be disabled.
- `GET/PUT /api/v1/admin/game-reminders` and `GET/PUT /api/v1/admin/game-reminders/rooms/{roomId}`: existing durable reminder scheduler configuration and room overrides.
- `GET /api/v1/admin/notifications/failed-deliveries` and `POST /api/v1/admin/notifications/deliveries/{id}/retry`: inspect and requeue eligible failed delivery rows without recreating their event.

Provider `SENT` counts mean submission accepted by the provider, not confirmed handset delivery. The acceptance rate uses terminal PUSH/EMAIL attempts only. In-app read status remains separate.

## Existing announcements

The Broadcasts tab links to Player App Content > Messages and announcements. This preserves the current announcement records, banner behavior and per-player read history instead of creating a competing announcement store.

## Follow-up work

The current announcement workflow does not expose scheduled broadcast publishing, audience preview/count, cancellation or per-broadcast delivery reports. The Admin page links to its existing editor until those capabilities have a backend lifecycle and audited API. Template editing currently creates validated new language versions; editing older rows in place is not supported. Notification rules remain the existing category/channel switches, rather than event-recipient rule authoring. Reminder settings are editable globally; room overrides remain available through their existing API but are not yet enumerated in the UI. Operational health remains unknown when backend telemetry is unavailable.
