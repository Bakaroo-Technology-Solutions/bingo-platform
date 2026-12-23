alter table notification_events
    add column broadcast_cursor_user_id bigint not null default 0,
    add column broadcast_upper_user_id bigint null,
    add column broadcast_recipient_cursor_id bigint not null default 0,
    add column broadcast_progress_count bigint not null default 0,
    add column broadcast_fanout_complete boolean not null default false;

create index idx_notification_events_dispatch on notification_events(status, available_at, processing_claim_count, id);
create index idx_notification_deliveries_pending_age on notification_deliveries(status, created_at, id);
create index idx_notification_recipients_dispatch on notification_recipients(notification_id, id, user_id);
create index idx_game_reminder_audience_cursor on game_reminder_audience_cursors(audience, complete, scheduled_start_at, game_session_id);
