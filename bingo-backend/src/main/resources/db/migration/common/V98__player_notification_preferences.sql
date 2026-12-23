create table player_notification_settings (
    user_id bigint not null primary key,
    push_enabled boolean not null default false,
    timezone varchar(64) not null default 'UTC',
    quiet_hours_enabled boolean not null default false,
    quiet_start time null,
    quiet_end time null,
    frequency_limit_hours tinyint not null default 0,
    updated_at timestamp(6) not null,
    constraint fk_player_notification_settings_user foreign key(user_id) references users(id) on delete cascade,
    constraint ck_player_notification_settings_frequency check(frequency_limit_hours between 0 and 24),
    constraint ck_player_notification_settings_quiet check(quiet_hours_enabled=0 or (quiet_start is not null and quiet_end is not null and quiet_start<>quiet_end))
);

-- Existing players remain opted out of optional remote delivery until they choose otherwise.
insert into player_notification_settings(user_id, push_enabled, timezone, quiet_hours_enabled, frequency_limit_hours, updated_at)
select id, false, 'UTC', false, 0, current_timestamp(6) from users;

-- Preferences from prior versions defaulted to true in the UI. Store explicit safe opt-outs.
insert ignore into notification_preferences(user_id, category, channel, enabled, updated_at)
select u.id, c.category, 'PUSH', false, current_timestamp(6)
from users u
cross join (
  select 'DEPOSIT' category union all select 'WITHDRAWAL' union all select 'WIN_CLAIM' union all select 'PRIZE'
  union all select 'WALLET' union all select 'TICKET' union all select 'GAME' union all select 'PRIVATE_GAME'
  union all select 'REWARD' union all select 'ACCOUNT' union all select 'SECURITY' union all select 'SUPPORT'
  union all select 'ANNOUNCEMENT' union all select 'SYSTEM'
) c;
