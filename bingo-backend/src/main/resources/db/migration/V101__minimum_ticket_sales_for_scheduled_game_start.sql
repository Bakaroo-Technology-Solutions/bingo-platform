alter table scheduled_session_start_policy
    add column minimum_ticket_sales_percentage tinyint not null default 80,
    add constraint ck_scheduled_session_start_policy_ticket_sales
        check (minimum_ticket_sales_percentage between 0 and 100);
