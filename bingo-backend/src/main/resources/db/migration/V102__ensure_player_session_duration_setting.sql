set @player_session_duration_column_exists = (
    select count(*)
    from information_schema.columns
    where table_schema = database()
      and table_name = 'player_app_settings'
      and column_name = 'player_session_duration_hours'
);

set @player_session_duration_migration_sql = if(
    @player_session_duration_column_exists = 0,
    'alter table player_app_settings add column player_session_duration_hours int not null default 72',
    'select 1'
);

prepare player_session_duration_migration_stmt from @player_session_duration_migration_sql;
execute player_session_duration_migration_stmt;
deallocate prepare player_session_duration_migration_stmt;
