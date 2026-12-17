alter table scheduled_report_executions
    add column configuration_snapshot_json json null,
    add column format_snapshot varchar(10) null,
    add column visible_columns_snapshot_json json null;

update scheduled_report_executions e
join scheduled_report_configurations s on s.id=e.schedule_id
set e.configuration_snapshot_json=s.configuration_json,
    e.format_snapshot=s.preferred_format,
    e.visible_columns_snapshot_json=s.visible_columns_json
where e.configuration_snapshot_json is null;

update scheduled_report_executions
set configuration_snapshot_json=json_object('from',coalesce(reporting_from,created_at),'to',coalesce(reporting_to,created_at),'timezone',reporting_timezone,
        'filters',json_object(),'page',0,'pageSize',100,'sortDirection','ASC'),
    format_snapshot=coalesce(generated_file_format,'CSV'),
    visible_columns_snapshot_json=coalesce((select s.visible_columns_json from scheduled_report_configurations s
        where s.id=scheduled_report_executions.schedule_id),json_array())
where configuration_snapshot_json is null;

alter table scheduled_report_executions
    modify column configuration_snapshot_json json not null,
    modify column format_snapshot varchar(10) not null,
    modify column visible_columns_snapshot_json json not null;
