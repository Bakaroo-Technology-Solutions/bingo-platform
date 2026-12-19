set @ticket_sales_column_exists = (
    select count(*)
    from information_schema.columns
    where table_schema = database()
      and table_name = 'scheduled_session_start_policy'
      and column_name = 'minimum_ticket_sales_percentage'
);

set @ticket_sales_constraint_exists = (
    select count(*)
    from information_schema.table_constraints
    where constraint_schema = database()
      and table_name = 'scheduled_session_start_policy'
      and constraint_name = 'ck_scheduled_session_start_policy_ticket_sales'
      and constraint_type = 'CHECK'
);

set @ticket_sales_migration_sql = case
    when @ticket_sales_column_exists = 0 then
        'alter table scheduled_session_start_policy add column minimum_ticket_sales_percentage tinyint not null default 80, add constraint ck_scheduled_session_start_policy_ticket_sales check (minimum_ticket_sales_percentage between 0 and 100)'
    when @ticket_sales_constraint_exists = 0 then
        'alter table scheduled_session_start_policy add constraint ck_scheduled_session_start_policy_ticket_sales check (minimum_ticket_sales_percentage between 0 and 100)'
    else 'select 1'
end;

prepare ticket_sales_migration_stmt from @ticket_sales_migration_sql;
execute ticket_sales_migration_stmt;
deallocate prepare ticket_sales_migration_stmt;
