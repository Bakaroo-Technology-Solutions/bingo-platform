alter table saved_report_configurations
    add column visible_columns_json json null;

update saved_report_configurations
set visible_columns_json = json_array()
where visible_columns_json is null;

alter table saved_report_configurations
    modify column visible_columns_json json not null;

alter table scheduled_report_configurations
    add column visible_columns_json json null;

update scheduled_report_configurations
set visible_columns_json = json_array()
where visible_columns_json is null;

alter table scheduled_report_configurations
    modify column visible_columns_json json not null;
