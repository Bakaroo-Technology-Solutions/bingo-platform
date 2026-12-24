create table scheduled_process_controls (
    process_key varchar(64) not null,
    enabled boolean not null,
    version bigint not null default 1,
    updated_by_user_id bigint null,
    updated_at timestamp(6) not null,
    update_reason varchar(500) not null,
    constraint pk_scheduled_process_controls primary key (process_key),
    constraint fk_scheduled_process_control_actor foreign key (updated_by_user_id) references users (id),
    constraint ck_scheduled_process_control_key check (process_key = 'report-artifact-cleanup')
);

insert into scheduled_process_controls(process_key, enabled, version, updated_at, update_reason)
values ('report-artifact-cleanup', true, 1, utc_timestamp(6), 'Default enabled by migration');
