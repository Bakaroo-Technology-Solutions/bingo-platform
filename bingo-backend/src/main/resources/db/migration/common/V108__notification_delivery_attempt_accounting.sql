alter table notification_events add column processing_claim_count int not null default 0;
-- Event attempt_count was also incremented only as a claim budget; retain and backfill it.
update notification_events set processing_claim_count=attempt_count;

alter table notification_deliveries
    add column processing_claim_count int not null default 0,
    add column provider_attempt_count int not null default 0,
    add column provider_failure_count int not null default 0,
    add column deferral_count int not null default 0,
    add column retry_attempt_baseline int not null default 0;

-- Existing attempt_count represented claims, not confirmed provider invocations.
-- Preserve it unchanged as legacy data and initialize the new claim counter from it.
update notification_deliveries set processing_claim_count=attempt_count;

alter table notification_deliveries drop check ck_notification_deliveries_status;
alter table notification_deliveries add constraint ck_notification_deliveries_status
    check(status in ('PENDING','PROCESSING','DEFERRED','RETRYING','SENT','FAILED','SKIPPED','EXPIRED'));
alter table notification_deliveries
    add constraint ck_notification_delivery_counters check (
        processing_claim_count >= 0 and provider_attempt_count >= 0 and
        provider_failure_count >= 0 and deferral_count >= 0 and retry_attempt_baseline >= 0 and
        retry_attempt_baseline <= provider_attempt_count);

create index idx_notification_deliveries_retry on notification_deliveries(status, available_at, provider_attempt_count);
