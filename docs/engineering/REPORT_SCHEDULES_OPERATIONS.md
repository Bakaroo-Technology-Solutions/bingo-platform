# Saved and scheduled reporting operations

Saved report configurations and scheduled report execution run inside `bingo-backend`. Flyway migration `V85` stores owner-scoped configurations, schedules, execution history and private generated artifacts in MySQL. No external scheduler, batch framework, public file bucket or email delivery is used.

## Access and API

All management routes require an active `ADMIN` role and configurations are private to their creator. Report visibility is checked on create, execution and download. Downloads are audited without recording report contents or filter values.

The existing Admin Reports screen includes the management panel for saved configurations and schedules. It supports configuration create/name edit/duplicate/delete/execute; schedule create/edit/enable/disable/manual run/delete; execution history; and authorized artifact downloads. Schedule creation starts disabled. The panel reads management metadata only for Admin users.

- `GET/POST /api/v1/admin/reporting/saved-configurations`
- `PUT/DELETE /api/v1/admin/reporting/saved-configurations/{id}`
- `POST /api/v1/admin/reporting/saved-configurations/{id}/duplicate`
- `POST /api/v1/admin/reporting/saved-configurations/{id}/execute`
- `GET/POST /api/v1/admin/reporting/schedules`
- `PUT/DELETE /api/v1/admin/reporting/schedules/{id}`
- `PUT /api/v1/admin/reporting/schedules/{id}/enabled?enabled=true|false`
- `POST /api/v1/admin/reporting/schedules/{id}/run`
- `GET /api/v1/admin/reporting/schedules/{id}/executions`
- `GET /api/v1/admin/reporting/executions/{executionId}/download`

Each schedule is disabled unless an administrator explicitly enables it. Supported cadences are daily, weekly and monthly; weekly day numbers use ISO-8601 (Monday=1). Monthly execution days are limited to 1–28 to avoid month-end ambiguity. DST gaps move to the next valid local time and overlaps use Java's earlier offset. Schedules store an explicit IANA timezone.

Supported relative windows are `PREVIOUS_DAY`, `PREVIOUS_WEEK`, `PREVIOUS_MONTH`, `MONTH_TO_DATE`, `YEAR_TO_DATE`, `LAST_7_DAYS`, `LAST_30_DAYS` and `FIXED_RANGE`. Fixed ranges retain their instants but use the schedule timezone for report metadata.

## Execution and recovery

The poller uses MySQL `FOR UPDATE SKIP LOCKED` claims, so two backend instances cannot claim the same due schedule/run. It does not alter existing game jobs. Exports run on a dedicated executor (one core worker, two maximum, queue of ten); schedule polling only claims work when executor capacity is available. Overlapping work for one schedule is deferred. Failures retry at most three total attempts, with a 30-second retry delay. Runs left active for 30 minutes are recovered as retryable or terminal after application restart. Artifacts are stored in non-public MySQL `LONGBLOB` columns, limited to 25 MB, and expire after 30 days.

Reporting jobs are isolated from game and payment write paths, but they still use the same MySQL server and read replicas are not configured. The shared report execution service retains its existing bounded date range, 100,000-row export limit and read-only 30-second transaction. Monitor the `report-export-*` worker pool, database query load and artifact table growth. Set `app.reporting.schedules-enabled=false` to stop the reporting poller without changing game scheduling.

## Current report/format coverage

Saved/scheduled execution is available only for reports with a registered handler and formats declared by that report. Current shared handlers advertise CSV, XLSX, PDF and PRINT. XLSX uses inline strings for text (so spreadsheet formulas are never evaluated), preserves decimal text in numeric cells, and masks sensitive columns. PDF generation is intentionally limited to 10,000 rows; it uses built-in Helvetica and replaces non-ASCII characters. PRINT returns escaped, masked HTML. CSV neutralizes spreadsheet formulas and quotes cells. Each format contains the report definition name/description, reporting period, timezone, generation/data-as-of timestamps, filters and summary values.

No suggested daily financial, reconciliation, pending-withdrawal, integrity-exception or audit templates are auto-created because those report sources are not all available through the shared executor. Sensitive reports are never emailed or automatically distributed. Sharing, cancellation, custom weekday/month-day selectors in the Admin form, and wider report templates remain follow-up work. API access is available under the admin reporting routes above.
