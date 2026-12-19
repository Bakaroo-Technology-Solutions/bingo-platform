alter table player_app_settings
    add column player_session_duration_hours int not null default 72;
