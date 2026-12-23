create table notification_events (
    id bigint not null auto_increment primary key,
    event_key varchar(180) not null,
    event_type varchar(80) not null,
    category varchar(32) not null,
    priority varchar(16) not null,
    payload_json json not null,
    status varchar(16) not null default 'PENDING',
    attempt_count int not null default 0,
    available_at timestamp(6) not null,
    locked_by varchar(100),
    locked_until timestamp(6),
    last_error_code varchar(80),
    occurred_at timestamp(6) not null,
    processed_at timestamp(6),
    constraint uk_notification_events_key unique (event_key),
    constraint ck_notification_events_status check (status in ('PENDING', 'PROCESSING', 'SENT', 'FAILED', 'SKIPPED', 'EXPIRED')),
    constraint ck_notification_events_attempts check (attempt_count >= 0)
);

create index idx_notification_events_claim on notification_events(status, available_at, id);
create index idx_notification_events_lease on notification_events(status, locked_until);

create table notifications (
    id bigint not null auto_increment primary key,
    event_id bigint,
    legacy_announcement_id bigint,
    category varchar(32) not null,
    priority varchar(16) not null,
    title_en varchar(160) not null,
    title_am varchar(160),
    title_ti varchar(160),
    body_en varchar(2000) not null,
    body_am varchar(2000),
    body_ti varchar(2000),
    deep_link varchar(500),
    created_at timestamp(6) not null,
    expires_at timestamp(6),
    constraint uk_notifications_event unique (event_id),
    constraint uk_notifications_legacy_announcement unique (legacy_announcement_id),
    constraint fk_notifications_event foreign key (event_id) references notification_events(id) on delete cascade,
    constraint fk_notifications_announcement foreign key (legacy_announcement_id) references player_announcements(id) on delete cascade,
    constraint ck_notifications_category check (category in ('DEPOSIT', 'WITHDRAWAL', 'WIN_CLAIM', 'PRIZE', 'WALLET', 'TICKET', 'GAME', 'PRIVATE_GAME', 'REWARD', 'ACCOUNT', 'SECURITY', 'SUPPORT', 'ANNOUNCEMENT', 'SYSTEM')),
    constraint ck_notifications_priority check (priority in ('LOW', 'NORMAL', 'HIGH', 'CRITICAL'))
);

create index idx_notifications_created on notifications(created_at, id);
create index idx_notifications_expiry on notifications(expires_at);

create table notification_recipients (
    id bigint not null auto_increment primary key,
    notification_id bigint not null,
    user_id bigint not null,
    read_at timestamp(6),
    created_at timestamp(6) not null,
    constraint uk_notification_recipients_user unique (notification_id, user_id),
    constraint fk_notification_recipients_notification foreign key (notification_id) references notifications(id) on delete cascade,
    constraint fk_notification_recipients_user foreign key (user_id) references users(id) on delete cascade
);

create index idx_notification_recipients_inbox on notification_recipients(user_id, created_at desc, id desc);
create index idx_notification_recipients_unread on notification_recipients(user_id, read_at, notification_id);

create table notification_templates (
    id bigint not null auto_increment primary key,
    template_key varchar(80) not null,
    locale varchar(8) not null,
    title_template varchar(160) not null,
    body_template varchar(2000) not null,
    active boolean not null default true,
    version int not null default 1,
    updated_at timestamp(6) not null,
    constraint uk_notification_templates_key_locale_version unique(template_key, locale, version),
    constraint ck_notification_templates_locale check(locale in ('en', 'am', 'ti'))
);

create index idx_notification_templates_active on notification_templates(template_key, locale, active);

create table notification_rules (
    id bigint not null auto_increment primary key,
    category varchar(32) not null,
    channel varchar(16) not null,
    enabled boolean not null default true,
    updated_at timestamp(6) not null,
    constraint uk_notification_rules_category_channel unique(category, channel),
    constraint ck_notification_rules_category check(category in ('DEPOSIT', 'WITHDRAWAL', 'WIN_CLAIM', 'PRIZE', 'WALLET', 'TICKET', 'GAME', 'PRIVATE_GAME', 'REWARD', 'ACCOUNT', 'SECURITY', 'SUPPORT', 'ANNOUNCEMENT', 'SYSTEM')),
    constraint ck_notification_rules_channel check(channel in ('IN_APP', 'PUSH', 'EMAIL'))
);

create table notification_preferences (
    user_id bigint not null,
    category varchar(32) not null,
    channel varchar(16) not null,
    enabled boolean not null,
    updated_at timestamp(6) not null,
    primary key(user_id, category, channel),
    constraint fk_notification_preferences_user foreign key(user_id) references users(id) on delete cascade,
    constraint ck_notification_preferences_category check(category in ('DEPOSIT', 'WITHDRAWAL', 'WIN_CLAIM', 'PRIZE', 'WALLET', 'TICKET', 'GAME', 'PRIVATE_GAME', 'REWARD', 'ACCOUNT', 'SECURITY', 'SUPPORT', 'ANNOUNCEMENT', 'SYSTEM')),
    constraint ck_notification_preferences_channel check(channel in ('IN_APP', 'PUSH', 'EMAIL'))
);

create table notification_deliveries (
    id bigint not null auto_increment primary key,
    recipient_id bigint not null,
    channel varchar(16) not null,
    status varchar(16) not null default 'PENDING',
    attempt_count int not null default 0,
    available_at timestamp(6) not null,
    locked_by varchar(100),
    locked_until timestamp(6),
    sent_at timestamp(6),
    last_error_code varchar(80),
    last_error_at timestamp(6),
    created_at timestamp(6) not null,
    constraint uk_notification_deliveries_recipient_channel unique(recipient_id, channel),
    constraint fk_notification_deliveries_recipient foreign key(recipient_id) references notification_recipients(id) on delete cascade,
    constraint ck_notification_deliveries_channel check(channel in ('IN_APP', 'PUSH', 'EMAIL')),
    constraint ck_notification_deliveries_status check(status in ('PENDING', 'PROCESSING', 'SENT', 'FAILED', 'SKIPPED', 'EXPIRED')),
    constraint ck_notification_deliveries_attempts check(attempt_count >= 0)
);

create index idx_notification_deliveries_claim on notification_deliveries(status, available_at, id);
create index idx_notification_deliveries_lease on notification_deliveries(status, locked_until);

create table notification_device_tokens (
    id bigint not null auto_increment primary key,
    user_id bigint not null,
    platform varchar(16) not null,
    token_hash char(64) not null,
    token_ciphertext text not null,
    active boolean not null default true,
    last_seen_at timestamp(6) not null,
    created_at timestamp(6) not null,
    updated_at timestamp(6) not null,
    constraint uk_notification_device_token_hash unique(token_hash),
    constraint fk_notification_device_tokens_user foreign key(user_id) references users(id) on delete cascade,
    constraint ck_notification_device_platform check(platform in ('ANDROID', 'IOS'))
);

create index idx_notification_device_tokens_user on notification_device_tokens(user_id, active);

create table notification_broadcasts (
    id bigint not null auto_increment primary key,
    title_en varchar(160) not null,
    title_am varchar(160),
    title_ti varchar(160),
    body_en varchar(2000) not null,
    body_am varchar(2000),
    body_ti varchar(2000),
    category varchar(32) not null default 'ANNOUNCEMENT',
    deep_link varchar(500),
    status varchar(16) not null default 'DRAFT',
    scheduled_at timestamp(6),
    expires_at timestamp(6),
    created_by_user_id bigint not null,
    created_at timestamp(6) not null,
    published_at timestamp(6),
    constraint fk_notification_broadcasts_actor foreign key(created_by_user_id) references users(id),
    constraint ck_notification_broadcasts_status check(status in ('DRAFT', 'SCHEDULED', 'PUBLISHED', 'CANCELLED')),
    constraint ck_notification_broadcasts_category check(category in ('DEPOSIT', 'WITHDRAWAL', 'WIN_CLAIM', 'PRIZE', 'WALLET', 'TICKET', 'GAME', 'PRIVATE_GAME', 'REWARD', 'ACCOUNT', 'SECURITY', 'SUPPORT', 'ANNOUNCEMENT', 'SYSTEM'))
);

create index idx_notification_broadcasts_schedule on notification_broadcasts(status, scheduled_at);

create table game_notification_schedules (
    id bigint not null auto_increment primary key,
    game_session_id bigint not null,
    user_id bigint not null,
    reminder_offset_seconds int not null,
    scheduled_at timestamp(6) not null,
    status varchar(16) not null default 'PENDING',
    created_at timestamp(6) not null,
    constraint uk_game_notification_schedule unique(game_session_id, user_id, reminder_offset_seconds),
    constraint fk_game_notification_schedules_session foreign key(game_session_id) references bingo_sessions(id) on delete cascade,
    constraint fk_game_notification_schedules_user foreign key(user_id) references users(id) on delete cascade,
    constraint ck_game_notification_schedule_offset check(reminder_offset_seconds > 0),
    constraint ck_game_notification_schedule_status check(status in ('PENDING', 'PROCESSING', 'SENT', 'FAILED', 'SKIPPED', 'EXPIRED'))
);

create index idx_game_notification_schedule_due on game_notification_schedules(status, scheduled_at, id);

insert into notifications(
    legacy_announcement_id, category, priority, title_en, title_am, body_en, body_am,
    deep_link, created_at, expires_at
)
select a.id, 'ANNOUNCEMENT', 'NORMAL', a.title_en, a.title_am, a.body_en, a.body_am,
       '/messages', a.created_at, null
from player_announcements a
where a.published = true;

insert into notification_recipients(notification_id, user_id, read_at, created_at)
select n.id, ur.user_id, ar.read_at, n.created_at
from notifications n
join user_roles ur on ur.role = 'PLAYER'
left join player_announcement_reads ar
  on ar.announcement_id = n.legacy_announcement_id and ar.user_id = ur.user_id
where n.legacy_announcement_id is not null;

insert into notification_rules(category, channel, enabled, updated_at)
select categories.category, channels.channel,
       case when channels.channel = 'IN_APP' then true else false end,
       current_timestamp(6)
from (
    select 'DEPOSIT' category union all select 'WITHDRAWAL' union all select 'WIN_CLAIM'
    union all select 'PRIZE' union all select 'WALLET' union all select 'TICKET'
    union all select 'GAME' union all select 'PRIVATE_GAME' union all select 'REWARD'
    union all select 'ACCOUNT' union all select 'SECURITY' union all select 'SUPPORT'
    union all select 'ANNOUNCEMENT' union all select 'SYSTEM'
) categories
cross join (
    select 'IN_APP' channel union all select 'PUSH' union all select 'EMAIL'
) channels;
