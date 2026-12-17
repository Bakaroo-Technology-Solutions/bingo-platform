# Reporting Architecture

## Purpose and scope

This document describes the first reusable reporting layer in the existing Spring Boot backend. It builds on the [reporting assessment](REPORTING_GAP_ANALYSIS.md), [catalog](REPORT_CATALOG.md), [data dictionary](REPORT_DATA_DICTIONARY.md), and [financial definitions](FINANCIAL_REPORTING_DEFINITIONS.md).

The implementation adds a metadata registry and an authorized `/api/v1/admin/reporting` API. It registers the seven current Admin Reports families and includes a typed executor for game session activity. The existing report APIs remain unchanged. Other catalog entries link to their established endpoint and are not advertised as executable through the new framework until a domain handler has been added.

There is no arbitrary SQL, user-selected entity/table, or generic database query interface. No Flyway migration is added. The framework does not change financial or game behavior, scheduler jobs, wallet/ledger state, or account/payment workflows.

## Component architecture

```mermaid
flowchart LR
    UI[React Admin] -->|JWT, report request| API[ReportingController]
    API --> SEC[Spring Security and role checks]
    API --> REG[ReportRegistry]
    API --> EXEC[ReportExecutionService]
    EXEC --> VALID[Metadata allowlist validation]
    EXEC --> HANDLER[ReportHandler SPI]
    HANDLER --> SESSION[SessionActivityReportHandler]
    SESSION --> DOMAIN[AdminReadService]
    DOMAIN --> REPO[GameSessionRepository]
    REPO --> DB[(MySQL)]
    API --> CSV[ReportCsvExporter]
    REG --> META[Immutable ReportDefinition metadata]
    META --> API
```

`ReportRegistry` owns stable IDs, report metadata and report-specific role visibility. `ReportDefinition` describes category, columns/types, filters, date fields, summary metrics, visualizations, allowlisted sorting/grouping, exports, sensitive fields, drilldown, bounds and legacy endpoint. `ReportHandler` is the domain extension point; implementations delegate to existing domain services/repositories rather than aggregating unrelated business logic in a monolith.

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
    API->>Security: Authenticate and require ADMIN or SUPPORT
    API->>Registry: Resolve report visible to role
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

The current new executor is synchronous, read-only and limited to 30 seconds and 8 concurrent executions per backend instance by default (`app.reporting.max-concurrent-executions`). The session report uses a maximum 366-day range, 100 rows per page and a generated-at timestamp. The outer transaction is read-only with a 30-second timeout; the current session handler delegates to the existing service/repository query. The transaction supplies the database's configured transaction isolation; no cross-query snapshot guarantee beyond the active MySQL transaction is claimed.

## API contracts

All routes are under `/api/v1/admin/reporting` and require ADMIN or SUPPORT at the controller. Registry lookup applies report-specific roles and conceals hidden report IDs as not found.

| Method and route | Behavior |
|---|---|
| `GET /categories` | Distinct categories containing at least one report visible to caller. |
| `GET /reports` | Authorized report catalog, with metadata and execution/legacy endpoint capabilities. |
| `GET /reports/{reportId}` | Authorized report metadata. |
| `GET /reports/{reportId}/filters` | Filter definitions for the selected report. Dynamic lookup options can be added by a domain provider later. |
| `POST /reports/{reportId}/execute` | Synchronous page execution for reports with a registered handler. Request has `from`, `to`, optional `dateField`, IANA `timezone`, a string-valued filter map, `page`, `pageSize`, `sortBy`, `sortDirection`, and `groupBy`. |
| `POST /reports/{reportId}/export` | UTF-8 CSV for the current authorized result page where CSV is declared. CSV cells are quoted and formula-leading values neutralized. |

An execution response contains `reportId`, `generatedAt`, `reportingTimezone`, `page`, `pageSize`, `totalRows`, `executionTimeMillis`, `summary`, and `rows`. Page size defaults to 50 and is capped at the report definition's maximum (100 for the initial handler). Date bounds are instants (`from` inclusive, `to` exclusive); the reporting timezone is returned for client formatting/grouping. Calendar-date UI inputs must convert to UTC instants using the selected timezone before calling the API.

An unregistered handler returns `REPORT_EXECUTION_NOT_AVAILABLE`; the catalog still supplies the existing legacy endpoint. Unknown/unauthorized IDs are not found. Invalid bounds, filters, sort/group fields, timezone or page size use the existing `BadRequestException` error model. Capacity exhaustion returns HTTP 429.

Saved configurations, schedules and execution-history API contracts are deferred until ownership, retention and persistence requirements are approved. Suggested future routes are `GET/POST /saved-configurations`, `GET/POST /scheduled-reports`, and `GET /executions/{executionId}`; they are not implemented by this change.

## Registry and domain handlers

IDs are stable slugs (for example `game-session-activity`), independent of display text. Metadata is assembled at startup and immutable. Duplicate IDs or handlers fail application startup. Definitions declare permissions, columns, data type, filter type/values, date fields, sorting/grouping allowlists, export formats, maximum period/page size and execution timeout.

The registry covers the seven current Admin Reports. Handlers delegate to existing support, audit, session, game performance, verification, deposit and prize services/repositories. Date basis and filters are declared per report; unsupported date alternatives are excluded from metadata. Sortable values are explicit entity properties only. Grouping is not available for the initial reports. No report-specific write service is reachable from the handler interface.

Other report families continue through their legacy controllers with existing authorization and semantics. Their metadata marks them `executable=false` through the central executor, rather than silently pretending the new generic route can run them.

## Data access and performance

- Domain handlers delegate to existing service/repository methods or use report-specific projections. Do not load full entities/collections and aggregate in Java.
- All filter keys, date fields, sort keys, group keys and export columns come from registry allowlists. Values are validated before reaching repositories. No raw SQL or column names come from a request.
- Queries use database-side date/status filters, aggregation and paging. Use projections to avoid fetching sensitive columns not required by a report.
- Bound date range, page size and concurrency. Handlers honor database-side paging and totals queries. CSV export traverses stable pages up to 100,000 rows and fails if the filtered total changes during export.
- Add indexes only after examining actual query plans and production-like selectivity. This first framework adds no indexes because its handler reuses an existing query and no demonstrated plan issue justified schema work.
- Expensive queries should receive database statement timeouts and/or use bounded asynchronous execution only after concrete workloads justify it. An HTTP transaction timeout does not replace a database query timeout.

## Dates, calendars and money

Storage and request execution bounds use UTC `Instant`. The request carries an IANA timezone; current JSON rows preserve their date-time instants and include the timezone for presentation. The session handler filters by `scheduledStartAt` according to its existing repository query. Gregorian/Ethiopian display preference remains a client concern; it does not change stored instants or query boundaries. DST-safe day/week/month/year bucketing must use timezone-aware database/application functions when grouping is implemented. Scheduled reports must use an explicitly stored business timezone, never a browser timezone.

Money-valued fields retain existing `BigDecimal`/decimal response semantics, have currency columns where applicable, and remain grouped by currency. The framework does not invent conversion rates or financial definitions. Financial reports must follow [Financial Reporting Definitions](FINANCIAL_REPORTING_DEFINITIONS.md), label snapshot estimates and distinguish workflow amounts from posted/settled values.

## Security and sensitive data

- The controller requires authenticated ADMIN or SUPPORT. The registry then applies each report's finer role set; ADMIN-only audit, game-financial and prize reports are hidden from SUPPORT.
- Direct execution and metadata calls use the same visibility check. Client-side navigation is not a security boundary.
- Metadata declares sensitive columns/fields and drilldown templates. Domain handlers should return only columns approved for that report and role. The initial session report has no player-level columns.
- CSV generation is limited to explicitly supported formats/columns, quotes values and prefixes formula-leading cells. New handlers must define masking before export is enabled.
- Successful shared report execution and CSV export record report ID, date range, filter names, row count and format where applicable. Filter values are excluded from these audit metadata entries.
- Saved configurations and history, when implemented, must be owner/role scoped; scheduled-report management must have an explicit ADMIN permission and audit trail.

## Export architecture

`ReportCsvExporter` consumes the already authorized bounded result and metadata column allowlist. It emits UTF-8 quoted rows, redacts fields marked sensitive and neutralizes spreadsheet formula prefixes. Export endpoint re-runs the same validated execution service and permission checks, traversing pages with a 100,000 row cap. No export format is advertised for unimplemented report handlers.

## Scheduler integration and asynchronous execution

Existing recurring game jobs remain in `feature/game/service/GameScheduledJobs.java` and continue using Spring `@Scheduled`; this implementation does not alter, migrate or replace them. There is no report schedule persistence or durable report execution history added.

When a real scheduled-report requirement arrives, use existing Spring scheduling and backend ownership. Persist only the report definition ID, validated configuration, owner/recipients, explicit timezone, next/last execution, status and idempotency key needed for restart recovery. Protect multi-instance execution with a MySQL lease/unique run key and use bounded retries with explicit terminal status. Avoid in-memory-only locks for cluster safety. Do not add Quartz/Spring Batch or another component. Similarly, add an execution table only when asynchronous run status/history has a retention and access requirement; synchronous metadata/run timestamp does not justify one today.

## Database and migration decision

No migration is required for the in-memory registry or synchronous executor. Saved reports, schedules, durable asynchronous status/history, cross-instance leases, or persisted snapshots would require a separately reviewed Flyway migration with retention, ownership, indexing, PII and backfill decisions. No report should write business records.

## Testing strategy

The backend unit tests cover role-filtered registry visibility, direct controller authorization, handler dispatch, range/filter/sort/page validation, CSV formula neutralization and sensitive-field redaction, export limits, financial integrity query auditing and game-report sorting. Admin component tests cover catalog search/selection, execution errors and unavailable reports; Playwright tests cover English/Amharic mobile report execution and export. The MySQL financial integrity integration test is added but requires configured database credentials to run. Grouping, timezone-specific aggregation, and report-specific reconciliation tests remain future work where the current handlers do not provide those features.

## Trade-offs and next steps

The registry creates a stable contract without forcing all 44 catalog families into one migration. Existing reports retain compatibility and their own role checks. Seven reports are executable through the shared API; the Admin Reports page loads authorized metadata and provides search, category selection, favorites/recent reports, metadata-driven filters, URL-backed configurations, timezone-aware dates, server paging/sorting, column visibility and backend CSV export. Remaining catalog families are clearly marked unavailable where they lack handlers or source data. Limitations include no report grouping, no saved configurations beyond favorites/bookmarkable URLs, no scheduled report configuration, and no persistent execution history or async recovery.
