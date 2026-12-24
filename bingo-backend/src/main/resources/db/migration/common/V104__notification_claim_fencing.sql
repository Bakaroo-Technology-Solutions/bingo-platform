alter table notification_events
    add column claim_token char(36) null,
    add column claim_generation bigint not null default 0;

alter table notification_deliveries
    add column claim_token char(36) null,
    add column claim_generation bigint not null default 0;

create index idx_notification_events_claim_token on notification_events(claim_token);
create index idx_notification_deliveries_claim_token on notification_deliveries(claim_token);
