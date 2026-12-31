# Reporting Architecture

## Purpose and scope

This document describes the reusable reporting layer in the existing Spring Boot backend. Its inventory and source semantics are maintained in the [report catalog](REPORT_CATALOG.md), [data dictionary](REPORT_DATA_DICTIONARY.md), and [financial definitions](FINANCIAL_REPORTING_DEFINITIONS.md).

The implementation adds a metadata registry and permission-checked
`/api/v1/admin/reporting` APIs. Seven current Admin Reports families have
bounded domain handlers; the financial-journal-integrity diagnostic remains
available through its existing endpoint and is not executable through the
shared report executor. Other catalog entries link to their established
endpoints and are not advertised as executable until a handler is added.

There is no arbitrary SQL, user-selected entity/table, or generic database
query interface. Owner-scoped saved configurations, schedules, and execution
records are persisted in the existing reporting tables created by Flyway
V85 and extended by V86/V88. Reporting does not change financial or game
business state; its scheduled work uses Spring scheduling and does not replace
the game scheduler.

## Component architecture

```mermaid
flowchart LR
    UI[React Admin] -->|JWT, report request| API[ReportingController]
    API --> SEC[Spring Security and effective-permission checks]
    API --> REG[ReportRegistry]
    API --> EXEC[ReportExecutionService]
    EXEC --> VALID[Metadata allowlist validation]
    EXEC --> HANDLER[ReportHandler SPI]
    HANDLER --> DOMAIN[Existing domain service or repository]
    DOMAIN --> REPO[Bounded report query]
    REPO --> DB[(MySQL)]
    API --> CSV[ReportCsvExporter]
    REG --> META[Immutable ReportDefinition metadata]
    META --> API
```

`ReportRegistry` owns stable IDs, report metadata and report-specific permission visibility. `ReportDefinition` describes category, columns/types, filters, date fields, summary metrics, visualizations, allowlisted sorting/grouping, exports, sensitive fields, drilldown, bounds and legacy endpoint. `ReportHandler` is the domain extension point; implementations delegate to existing domain services/repositories rather than aggregating unrelated business logic in a monolith.

## Report execution lifecycle

```mermaid
sequenceDiagram
    actor Admin
    participant API as ReportingController
    participant Security as Spring Security
    participant Registry as ReportRegistry
    participant Exec as ReportExecutionService
    participant Handler as ReportHandler
    participant Domain as Existing domain service/repository
    Admin->>API: POST /reports/{id}/execute
    API->>Security: Authenticate and require the endpoint permission
    API->>Registry: Resolve report visible to effective permissions
    Registry-->>API: Definition or not-found
    API->>Exec: Typed request + authenticated principal
    Exec->>Registry: Resolve authorized definition
    Exec->>Exec: Validate date range, timezone, filters, sorting, grouping, page
    Exec->>Exec: Acquire bounded in-process execution slot
    Exec->>Handler: Execute read-only report
    Handler->>Domain: Delegate to existing optimized query
    Domain-->>Handler: Bounded page and count
    Handler-->>Exec: Rows and summary
    Exec-->>API: Rows, summary, generated time, timezone, duration
    API-->>Admin: JSON page (or bounded CSV page)
```

The shared executor is read-only and limited to 30 seconds and 8 concurrent
executions per backend instance by default
(`app.reporting.max-concurrent-executions`). Definitions cap report ranges at
366 days and pages at 100 rows. Synchronous execution uses a read-only
transaction with a 30-second timeout; handlers delegate to the corresponding
domain service/repository query. The transaction supplies the database's
configured isolation; no cross-query snapshot guarantee beyond the active
MySQL transaction is claimed.

## API contracts

All routes are under `/api/v1/admin/reporting` and use permission-based
authorization. Catalog/metadata access allows `REPORT_VIEW` or
`REPORT_SCHEDULE_MANAGE`; direct and saved-report execution requires
`REPORT_VIEW`; exports and scheduled-artifact downloads require
`REPORT_EXPORT`; saved-configuration CRUD and schedule management require
`REPORT_SCHEDULE_MANAGE`. The registry additionally applies each report's
declared domain permissions and conceals unavailable or unauthorized report
IDs as not found. A legacy role name or visible Admin route does not grant
access by itself.

| Method and route | Behavior |
|---|---|
| `GET /categories` | Distinct categories containing at least one report visible to caller. |
| `GET /reports` | Authorized report catalog, with metadata and execution/legacy endpoint capabilities. |
| `GET /reports/{reportId}` | Authorized report metadata. |
| `GET /reports/{reportId}/filters` | Filter definitions for the selected report. Dynamic lookup options can be added by a domain provider later. |
| `POST /reports/{reportId}/execute` | Synchronous page execution for reports with a registered handler. Request has `from`, `to`, optional `dateField`, IANA `timezone`, a string-valued filter map, `page`, `pageSize`, `sortBy`, `sortDirection`, and `groupBy`. |
| `POST /reports/{reportId}/export?format=CSV\|XLSX\|PDF\|PRINT` | Bounded authorized export in a format declared by the report definition. CSV cells are quoted and formula-leading values neutralized; sensitive fields follow the definition's export rules. |
| `GET/POST /saved-configurations`, `PUT/DELETE /saved-configurations/{id}`, `POST /saved-configurations/{id}/duplicate`, `POST /saved-configurations/{id}/execute` | Owner-scoped saved report configuration CRUD, duplicate, and authorized execution. |
| `GET/POST /schedules`, `PUT/DELETE /schedules/{id}`, `PUT /schedules/{id}/enabled`, `POST /schedules/{id}/run`, `GET /schedules/{id}/executions` | Owner-scoped daily/weekly/monthly schedules, explicit enable/disable, manual queueing, and execution history. Schedule management requires `REPORT_SCHEDULE_MANAGE`. |
| `GET /executions/{executionId}/download` | Downloads an unexpired generated artifact for a schedule owned by the caller; requires `REPORT_EXPORT`. |

An execution response contains `reportId`, `generatedAt`, `reportingTimezone`, `page`, `pageSize`, `totalRows`, `executionTimeMillis`, `summary`, and `rows`. Page size defaults to 50 and is capped at the report definition's maximum (100 for the initial handler). Date bounds are instants (`from` inclusive, `to` exclusive); the reporting timezone is returned for client formatting/grouping. Calendar-date UI inputs must convert to UTC instants using the selected timezone before calling the API.

An unavailable handler returns `REPORT_EXECUTION_NOT_AVAILABLE`; the catalog
still supplies the existing legacy endpoint. Unknown or unauthorized IDs are
not found. Invalid bounds, filters, sort/group fields, timezone or page size
use the existing `BadRequestException` error model. Capacity exhaustion
returns HTTP 429.

## Registry and domain handlers

IDs are stable slugs (for example `game-session-activity`), independent of display text. Metadata is assembled at startup and immutable. Duplicate IDs or handlers fail application startup. Definitions declare permissions, columns, data type, filter type/values, date fields, sorting/grouping allowlists, export formats, maximum period/page size and execution timeout.

The registry covers the seven executable Admin Reports. Handlers delegate to
existing support, audit, session, game-performance, verification, deposit,
and prize services/repositories. Date basis and filters are declared per
report; unsupported date alternatives are excluded from metadata. Sortable
values are explicit entity properties only. Grouping is not available in the
current definitions. No report-specific write service is reachable from the
handler interface.

Other report families continue through their legacy controllers with existing authorization and semantics. Their metadata marks them `executable=false` through the central executor, rather than silently pretending the new generic route can run them.

## Data access and performance

- Domain handlers delegate to existing service/repository methods or use report-specific projections. Do not load full entities/collections and aggregate in Java.
- All filter keys, date fields, sort keys, group keys and export columns come from registry allowlists. Values are validated before reaching repositories. No raw SQL or column names come from a request.
- Queries use database-side date/status filters, aggregation and paging. Use projections to avoid fetching sensitive columns not required by a report.
- Bound date range, page size and concurrency. Handlers honor database-side paging and totals queries. CSV export traverses stable pages up to 100,000 rows and fails if the filtered total changes during export.
- Add indexes only after examining actual query plans and production-like selectivity; use the existing Flyway migration review path for any justified schema change.
- Expensive queries should receive database statement timeouts and/or use bounded asynchronous execution only after concrete workloads justify it. An HTTP transaction timeout does not replace a database query timeout.

## Dates, calendars and money

Storage and request execution bounds use UTC `Instant`. The request carries an IANA timezone; current JSON rows preserve their date-time instants and include the timezone for presentation. The session handler filters by `scheduledStartAt` according to its existing repository query. Gregorian/Ethiopian display preference remains a client concern; it does not change stored instants or query boundaries. DST-safe day/week/month/year bucketing must use timezone-aware database/application functions when grouping is implemented. Scheduled reports must use an explicitly stored business timezone, never a browser timezone.

Money-valued fields retain existing `BigDecimal`/decimal response semantics, have currency columns where applicable, and remain grouped by currency. The framework does not invent conversion rates or financial definitions. Financial reports must follow [Financial Reporting Definitions](FINANCIAL_REPORTING_DEFINITIONS.md), label snapshot estimates and distinguish workflow amounts from posted/settled values.

## Security and sensitive data

- Controllers default-deny and require the endpoint's effective staff
  permission. The registry then applies each report's declared permission set;
  for example, audit reports require `ADMIN_AUDIT_VIEW`, game financial
  reporting requires `FINANCE_LEDGER_VIEW`, and prize reporting requires
  `GAME_CLAIM_REVIEW`.
- Direct execution and metadata calls use the same visibility check. Client-side navigation is not a security boundary.
- Metadata declares sensitive columns/fields and drilldown templates. Domain handlers should return only columns approved for that report and role. The initial session report has no player-level columns.
- CSV generation is limited to explicitly supported formats/columns, quotes values and prefixes formula-leading cells. New handlers must define masking before export is enabled.
- Successful shared report execution and CSV export record report ID, date range, filter names, row count and format where applicable. Filter values are excluded from these audit metadata entries.
- Saved configurations and history must be owner/permission scoped; scheduled-report management uses `REPORT_SCHEDULE_MANAGE` and an audit trail.
- **Open risk:** current source redacts metadata-marked sensitive fields in exporters, but the shared JSON execution response returns handler rows without a role-aware sensitive-field projection. Keep affected sensitive data out of handlers until that projection is implemented and tested; the dated [reporting readiness review](REPORTING_PRODUCTION_READINESS.md) preserves the original finding and run evidence.

## Export architecture

`ReportCsvExporter` consumes the already authorized bounded result and metadata column allowlist. It emits UTF-8 quoted rows, redacts fields marked sensitive and neutralizes spreadsheet formula prefixes. Export endpoint re-runs the same validated execution service and permission checks, traversing pages with a 100,000 row cap. No export format is advertised for unimplemented report handlers.

## Scheduler integration and asynchronous execution

`ReportSchedulingJobs` is a backend-owned Spring poller controlled by
`app.reporting.schedules-enabled` and the global scheduling controls. It
claims due schedules and pending runs with database locks/`SKIP LOCKED`,
dispatches bounded work to the reporting executor, and recovers stale
`RUNNING` executions after 30 minutes. Failed runs retry after 30 seconds up
to three attempts; executor rejections release a run for later polling.
Execution configuration, timezone, format, and visible-column snapshots are
persisted with each run. Owner authorization is recalculated from active
staff-role permissions at execution time; revoked access marks the run failed.

Generated artifacts are stored with the execution record, size-limited by
`app.reporting.max-artifact-bytes` (25 MiB default), and expire after
`app.reporting.artifact-retention-days` (30 days by default, bounded to
1–365). The separate report-artifact cleanup process clears expired file
contents and can be controlled through the audited Admin scheduled-process
control. Existing game jobs remain separate; see the
[backend scheduled-process inventory](../scheduled-processes.md).

## Database and migration decision

The reporting metadata registry is assembled in memory, while saved
configurations, schedules, execution history, configuration snapshots, and
export artifacts use the reporting tables introduced in V85 and extended by
V86/V88. Any further schema change requires a separately reviewed Flyway
migration with retention, ownership, indexing, PII, and backfill decisions.
Report execution remains read-only with respect to business records.

## Testing strategy

The backend unit tests cover permission-filtered registry visibility, direct controller authorization, handler dispatch, range/filter/sort/page validation, CSV formula neutralization and sensitive-field redaction, export limits, financial integrity query auditing and game-report sorting. Admin component tests cover catalog search/selection, execution errors and unavailable reports; Playwright tests cover English/Amharic mobile report execution and export. The MySQL financial integrity integration test is added but requires configured database credentials to run. Grouping, timezone-specific aggregation, and report-specific reconciliation tests remain future work where the current handlers do not provide those features.

## Trade-offs and next steps

The registry creates a stable contract without forcing all 44 catalog families
into one executor. Existing reports retain compatibility and their permission
checks. Seven reports are executable through the shared API; remaining catalog
families are marked unavailable where they lack handlers or source data.
Persisted owner-scoped saved reports and schedules include execution history
and bounded downloadable artifacts. Current limitations include no report
grouping, no general analytics query builder, and no guarantee of a
cross-query database snapshot.
