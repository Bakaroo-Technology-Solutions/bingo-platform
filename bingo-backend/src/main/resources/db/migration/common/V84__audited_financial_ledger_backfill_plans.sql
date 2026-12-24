create table financial_ledger_backfill_plans (
    id varchar(36) not null,
    plan_version int not null,
    selected_scope varchar(40) not null,
    source_cutoff timestamp(6) not null,
    candidate_identities_json longtext not null,
    validation_results_json longtext not null,
    source_fingerprint char(64) not null,
    status varchar(20) not null,
    previewed_by_user_id bigint not null,
    created_at timestamp(6) not null,
    approver_user_id bigint null,
    approved_at timestamp(6) null,
    reconciliation_evidence_reference varchar(255) null,
    executor_user_id bigint null,
    executed_at timestamp(6) null,
    outcome varchar(20) null,
    resulting_journal_ids_json longtext null,
    result_report_json longtext null,
    constraint pk_financial_ledger_backfill_plans primary key (id),
    constraint fk_ledger_backfill_preview_user foreign key (previewed_by_user_id) references users (id),
    constraint fk_ledger_backfill_approver foreign key (approver_user_id) references users (id),
    constraint fk_ledger_backfill_executor foreign key (executor_user_id) references users (id),
    constraint ck_ledger_backfill_plan_status check (status in ('PREVIEWED','APPROVED','APPLIED','STALE'))
);

create table financial_ledger_backfill_mutex (
    id int not null,
    constraint pk_financial_ledger_backfill_mutex primary key (id)
);

insert into financial_ledger_backfill_mutex (id) values (1);
