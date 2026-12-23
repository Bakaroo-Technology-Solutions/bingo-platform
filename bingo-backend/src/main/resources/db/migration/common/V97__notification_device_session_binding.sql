alter table notification_device_tokens
    add column session_id varchar(36) null after user_id;

update notification_device_tokens set active = false where session_id is null;

create index idx_notification_device_session on notification_device_tokens(user_id, session_id, active);

alter table notification_device_tokens
    add constraint uk_notification_device_user_session_platform unique(user_id, session_id, platform);
