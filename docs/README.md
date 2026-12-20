# Documentation

Account preferences include a persisted `preferredCalendar` value (`AUTO`, `ETHIOPIAN`, or `GREGORIAN`) returned by authenticated profile APIs. `AUTO` resolves to Ethiopian for Amharic or Tigrigna profile languages and Gregorian otherwise. Ethiopian display dates retain the platform's Ethiopia wall-time convention; API and export date representations remain canonical Gregorian/ISO. English, Amharic, and Tigrinya/Tigrigna are supported Player and signed-in Admin language choices. Locale key parity and selected money-flow fallback checks run in component tests; device rendering still requires a separate emulator or device check.

Start with the root [README](../README.md) for prerequisites and local quick start.

## Architecture and business rules

- [Business-domain inventory and historical coverage](qa/master-business-domain-inventory.md)
- [Community features and rules](community-features.md)
- [Backend API, OpenAPI, and live-draw contract](../bingo-backend/README.md)
- [Reporting architecture](engineering/REPORTING_ARCHITECTURE.md)
- [Reporting and analytics assessment](engineering/REPORTING_GAP_ANALYSIS.md), [report catalog](engineering/REPORT_CATALOG.md), [data dictionary](engineering/REPORT_DATA_DICTIONARY.md), [financial definitions](engineering/FINANCIAL_REPORTING_DEFINITIONS.md), and [implementation roadmap](engineering/REPORT_IMPLEMENTATION_ROADMAP.md)

## Development and client guides

- [Admin](../bingo-admin/README.md), [Player](../bingo-player/README.md),
  and [website](../bingo-website/README.md)

## Deployment and operations

- [Production deployment](../deployment/README.md)
- [One-time Admin bootstrap](../deployment/aws/ADMIN_BOOTSTRAP.md)
- [Mobile package and store release](../deployment/mobile/README.md)
- [Local QA schema upgrade and recovery runbook](qa/local-bingo-qa-schema-upgrade-runbook.md)
- [Flyway deployment preflight](engineering/flyway-deployment-preflight.md)
- [Historical win-claim reconciliation report and recovery procedure](historical-claim-reconciliation.md)

## Testing and release controls

- [QA index](qa/README.md)
- [Guarded real E2E runbook](qa/platform-e2e-runbook.md)
- [Current E2E scenario matrix](qa/platform-e2e-scenario-matrix.md)
- [Current blockers and approvals](qa/qa-blockers-and-approvals.md)
- [Financial controls and reconciliation](qa/financial-reconciliation.md)
