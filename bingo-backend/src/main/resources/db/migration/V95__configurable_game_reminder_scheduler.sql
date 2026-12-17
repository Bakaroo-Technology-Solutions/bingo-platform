create table game_reminder_settings (
    id tinyint not null primary key,
    enabled boolean not null default true,
    recipient_mode varchar(32) not null default 'REGISTERED_PARTICIPANTS',
    in_app_enabled boolean not null default true,
    push_enabled boolean not null default false,
    quiet_hours_enabled boolean not null default false,
    quiet_start time null,
    quiet_end time null,
    quiet_timezone varchar(80) not null default 'UTC',
    frequency_limit_hours int not null default 1,
    expiration_minutes int not null default 10,
    scheduling_range_days int not null default 30,
    materialize_cursor_session_id bigint not null default 0,
    updated_at timestamp(6) not null,
    updated_by_user_id bigint null,
    constraint ck_game_reminder_settings_singleton check (id = 1),
    constraint ck_game_reminder_settings_mode check (recipient_mode in ('REGISTERED_PARTICIPANTS','REGISTERED_AND_OPTED_IN_PUBLIC')),
    constraint ck_game_reminder_settings_frequency check (frequency_limit_hours between 0 and 168),
    constraint ck_game_reminder_settings_expiry check (expiration_minutes between 1 and 1440),
    constraint ck_game_reminder_settings_range check (scheduling_range_days between 1 and 365),
    constraint fk_game_reminder_settings_actor foreign key(updated_by_user_id) references users(id)
);

create table game_reminder_intervals (
    minutes_before int not null primary key,
    enabled boolean not null default false,
    updated_at timestamp(6) not null,
    constraint ck_game_reminder_interval_range check (minutes_before between 1 and 1440)
);

create table game_reminder_room_overrides (
    room_id bigint not null primary key,
    enabled boolean null,
    recipient_mode varchar(32) null,
    updated_at timestamp(6) not null,
    updated_by_user_id bigint null,
    constraint fk_game_reminder_override_room foreign key(room_id) references bingo_rooms(id) on delete cascade,
    constraint fk_game_reminder_override_actor foreign key(updated_by_user_id) references users(id),
    constraint ck_game_reminder_override_mode check (recipient_mode is null or recipient_mode in ('REGISTERED_PARTICIPANTS','REGISTERED_AND_OPTED_IN_PUBLIC'))
);

create table player_game_reminder_preferences (
    user_id bigint not null,
    enabled boolean not null default false,
    updated_at timestamp(6) not null,
    primary key(user_id),
    constraint fk_player_game_reminder_preference_user foreign key(user_id) references users(id) on delete cascade,
    constraint ck_player_game_reminder_preference_enabled check (enabled in (0,1))
);

create table player_game_room_subscriptions (
    user_id bigint not null,
    room_id bigint not null,
    enabled boolean not null default true,
    updated_at timestamp(6) not null,
    primary key(user_id, room_id),
    constraint fk_player_game_room_subscription_user foreign key(user_id) references users(id) on delete cascade,
    constraint fk_player_game_room_subscription_room foreign key(room_id) references bingo_rooms(id) on delete cascade
);

create table game_reminder_player_locks (
    user_id bigint not null primary key,
    updated_at timestamp(6) not null,
    constraint fk_game_reminder_player_lock_user foreign key(user_id) references users(id) on delete cascade
);

create table game_reminder_audience_cursors (
    game_session_id bigint not null,
    session_version bigint not null,
    scheduled_start_at timestamp(6) not null,
    reminder_offset_seconds int not null,
    audience varchar(16) not null,
    last_user_id bigint not null default 0,
    complete boolean not null default false,
    updated_at timestamp(6) not null,
    primary key(game_session_id,session_version,scheduled_start_at,reminder_offset_seconds,audience),
    constraint ck_game_reminder_cursor_audience check(audience in ('REGISTERED','PUBLIC')),
    constraint fk_game_reminder_cursor_session foreign key(game_session_id) references bingo_sessions(id) on delete cascade
);

alter table game_notification_schedules
    add column scheduled_start_at_snapshot timestamp(6) null,
    add column session_version bigint not null default 0,
    add column notification_type varchar(40) not null default 'GAME_UPCOMING_REMINDER',
    add column attempt_count int not null default 0,
    add column next_attempt_at timestamp(6) null,
    add column lease_until timestamp(6) null,
    add column lease_owner varchar(36) null,
    add column last_error_code varchar(80) null,
    add column updated_at timestamp(6) null;

update game_notification_schedules s
join bingo_sessions g on g.id = s.game_session_id
set s.scheduled_start_at_snapshot = g.scheduled_start_at,
    s.session_version = g.version,
    s.next_attempt_at = s.scheduled_at,
    s.updated_at = s.created_at;

update game_notification_schedules set status='PENDING',lease_until=null,lease_owner=null
where status='PROCESSING';

alter table game_notification_schedules
    modify scheduled_start_at_snapshot timestamp(6) not null,
    modify next_attempt_at timestamp(6) not null,
    modify updated_at timestamp(6) not null,
    drop index uk_game_notification_schedule,
    add constraint uk_game_notification_schedule unique(game_session_id, session_version, scheduled_start_at_snapshot, reminder_offset_seconds, notification_type, user_id),
    add index idx_game_notification_schedule_claim(status, next_attempt_at, lease_until, id);

alter table notifications add column group_key varchar(120) null;
create index idx_notifications_group on notifications(group_key,created_at);

insert into game_reminder_settings(id, enabled, recipient_mode, in_app_enabled, push_enabled, quiet_hours_enabled,
    quiet_start, quiet_end, quiet_timezone, frequency_limit_hours, expiration_minutes, scheduling_range_days, updated_at)
values (1, true, 'REGISTERED_PARTICIPANTS', true, false, false, null, null, 'UTC', 1, 10, 30, utc_timestamp(6));

insert into game_reminder_intervals(minutes_before, enabled, updated_at) values
(60,false,utc_timestamp(6)),(30,false,utc_timestamp(6)),(15,false,utc_timestamp(6)),
(10,true,utc_timestamp(6)),(5,false,utc_timestamp(6)),(1,false,utc_timestamp(6));

insert into notification_event_channel_defaults(event_type,channel,enabled,updated_at) values
('GAME_UPCOMING_REMINDER','IN_APP',true,utc_timestamp(6)),
('GAME_UPCOMING_REMINDER','PUSH',false,utc_timestamp(6)),
('GAME_UPCOMING_REMINDER','EMAIL',false,utc_timestamp(6));

update notification_templates set body_template=case locale
    when 'am' then 'በ{roomName} ውስጥ {gameName} ጨዋታ በ{minutesRemaining} ደቂቃ ውስጥ ይጀምራል፤ የመጀመሪያ ሰዓት {scheduledStartTime}።'
    when 'ti' then '{gameName} ኣብ {roomName} ድሕሪ {minutesRemaining} ደቓይቕ ክጅምር እዩ፤ ሰዓት {scheduledStartTime}።'
    else '{gameName} in {roomName} starts in {minutesRemaining} minutes at {scheduledStartTime}.' end,
    updated_at=utc_timestamp(6)
where event_type='GAME_UPCOMING_REMINDER' and active=true;
