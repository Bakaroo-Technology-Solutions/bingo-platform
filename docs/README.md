# Documentation

This index separates maintained implementation and operations guidance from
dated QA evidence. A dated assessment or test result is evidence for its
recorded source baseline, not current certification.

Account preferences include a persisted `preferredCalendar` value (`AUTO`, `ETHIOPIAN`, or `GREGORIAN`) returned by authenticated profile APIs. `AUTO` resolves to Ethiopian for Amharic or Tigrigna profile languages and Gregorian otherwise. Ethiopian display dates retain the platform's Ethiopia wall-time convention; API and export date representations remain canonical Gregorian/ISO. English, Amharic, and Tigrinya/Tigrigna are supported Player and signed-in Admin language choices. Locale key parity and selected money-flow fallback checks run in component tests; device rendering still requires a separate emulator or device check.

Start with the root [README](../README.md) for prerequisites and local quick start.

## Architecture and business rules

- [Business-domain inventory and historical coverage](qa/master-business-domain-inventory.md)
- [Community features and rules](community-features.md)
- [Backend API, OpenAPI, and live-draw contract](../bingo-backend/README.md)
- [Reporting architecture](engineering/REPORTING_ARCHITECTURE.md)
- [Report catalog](engineering/REPORT_CATALOG.md), [reporting architecture](engineering/REPORTING_ARCHITECTURE.md), [data dictionary](engineering/REPORT_DATA_DICTIONARY.md), [financial definitions](engineering/FINANCIAL_REPORTING_DEFINITIONS.md), and [dated reporting readiness findings](engineering/REPORTING_PRODUCTION_READINESS.md)

## Payments and financial controls

- [Deposit lifecycle and financial integrity](architecture/deposit-financial-integrity.md)
- [Telebirr SMS Gateway architecture](architecture/telebirr-sms-gateway.md)
- [Payment Gateway component guide](../bingo-payment-gateway/README.md) and [local/production operations runbook](runbooks/payment-gateway-local-and-production.md)
- [Double-entry ledger and backfill controls](finance-ledger.md)
- [Win-claim liability and prize-credit workflow](engineering/win-liability-workflow.md)

The Payment Gateway forwards unverified Telebirr SMS evidence; it does not
approve deposits or post wallet credit. Check the linked implementation
documents for current provider availability and verification boundaries.

## Notifications, scheduling, and authorization

- [Current notification implementation](architecture/player-notification-implementation.md)
- [Backend scheduled-process inventory](scheduled-processes.md) and [game-job operations](runbooks/scheduled-jobs.md)
- [Staff RBAC implementation and readiness](security/staff-rbac-readiness.md)
- [Admin authorization matrix](admin-authorization-matrix.md)

## Development and client guides

- [Admin](../bingo-admin/README.md), [Player](../bingo-player/README.md),
  and [website](../bingo-website/README.md)

## Deployment and operations

- [Canonical deployment guide](../deployment-guide.md)
- [Production deployment](../deployment/README.md)
- [One-time Admin bootstrap](../deployment/aws/ADMIN_BOOTSTRAP.md)
- [Mobile package and store release](../deployment/mobile/README.md)
- [Historical V22→V40 local QA schema rehearsal (superseded)](qa/local-bingo-qa-schema-upgrade-runbook.md)
- [Flyway deployment preflight](engineering/flyway-deployment-preflight.md)
- [Historical win-claim reconciliation report and recovery procedure](historical-claim-reconciliation.md)

## Testing and release controls

- [QA index](qa/README.md)
- [Guarded real E2E runbook](qa/platform-e2e-runbook.md)
- [Current E2E scenario matrix](qa/platform-e2e-scenario-matrix.md)
- [Historical blocker and approval snapshot — 2026-11-13](qa/qa-blockers-and-approvals.md)
- [Financial controls and reconciliation](qa/financial-reconciliation.md)
