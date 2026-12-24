ALTER TABLE payment_gateway_daily_reconciliation_reports
    ADD COLUMN business_timezone VARCHAR(64) NOT NULL DEFAULT 'UTC' AFTER business_date,
    ADD COLUMN period_start_utc DATETIME(6) NULL AFTER business_timezone,
    ADD COLUMN period_end_utc DATETIME(6) NULL AFTER period_start_utc;

UPDATE payment_gateway_daily_reconciliation_reports
SET period_start_utc = CAST(CONCAT(business_date, ' 00:00:00') AS DATETIME(6)),
    period_end_utc = CAST(CONCAT(DATE_ADD(business_date, INTERVAL 1 DAY), ' 00:00:00') AS DATETIME(6));

ALTER TABLE payment_gateway_daily_reconciliation_reports
    MODIFY COLUMN period_start_utc DATETIME(6) NOT NULL,
    MODIFY COLUMN period_end_utc DATETIME(6) NOT NULL,
    DROP INDEX uk_payment_gateway_daily_reconciliation_date,
    ADD CONSTRAINT uk_payment_gateway_daily_reconciliation_period UNIQUE (business_date, business_timezone),
    DROP CHECK ck_payment_gateway_daily_reconciliation_status,
    ADD CONSTRAINT ck_payment_gateway_daily_reconciliation_status
        CHECK (status IN ('NO_PROVIDER_COVERAGE', 'INSUFFICIENT_PROVIDER_COVERAGE',
            'RECONCILED', 'DISCREPANCIES')),
    ADD CONSTRAINT ck_payment_gateway_daily_reconciliation_period
        CHECK (period_end_utc > period_start_utc);
