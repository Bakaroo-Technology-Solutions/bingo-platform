# Documentation

This index separates maintained implementation and operations guidance from
dated QA evidence. A dated assessment or test result is evidence for its
recorded source baseline, not current certification.

Account preferences include a persisted `preferredCalendar` value (`AUTO`, `ETHIOPIAN`, or `GREGORIAN`) returned by authenticated profile APIs. `AUTO` resolves to Ethiopian for Amharic or Tigrigna profile languages and Gregorian otherwise. Ethiopian display dates retain the platform's Ethiopia wall-time convention; API and export date representations remain canonical Gregorian/ISO. English, Amharic, and Tigrinya/Tigrigna are supported Player and signed-in Admin language choices. Locale key parity and selected money-flow fallback checks run in component tests; device rendering still requires a separate emulator or device check.

Start with the root [README](../README.md) for prerequisites and local quick start.

## Platform architecture and game lifecycle

- [Business-domain inventory and historical coverage](qa/master-business-domain-inventory.md)
- [Backend API, OpenAPI, and live-draw contract](../bingo-backend/README.md)
- [Community features and rules](community-features.md)
- [Game administration and operations policy](security/game-admin-and-operations.md)

## Payment Gateway and financial integrity

- [Payment Gateway component guide](../bingo-payment-gateway/README.md)
- [Gateway architecture and untrusted SMS boundary](architecture/telebirr-sms-gateway.md)
- [Gateway local/production operations](runbooks/payment-gateway-local-and-production.md)
- [Deposit lifecycle and financial integrity](architecture/deposit-financial-integrity.md)
- [Double-entry ledger and backfill controls](finance-ledger.md)
- [Win-claim liability and prize-credit workflow](engineering/win-liability-workflow.md)
- [Withdrawal policy and review](engineering/withdrawal-policy-and-review.md)
- [Financial controls and QA reconciliation](qa/financial-reconciliation.md)

The Payment Gateway forwards unverified payment evidence; it does not approve
deposits or post wallet credit. Provider availability and settlement controls
must follow the current implementation and approval boundaries in the linked
documents.

## Authentication and authorization

- [Admin authorization matrix](admin-authorization-matrix.md)
- [Authentication implementation and review](security/authentication-review.md)
- [Staff RBAC implementation and readiness](security/staff-rbac-readiness.md)
- [Staff endpoint-to-permission inventory](security/authorization-endpoint-inventory-2026-12-26.md)
- [Staff RBAC migration recovery](security/staff-rbac-migration-recovery.md)
- [Staff MFA requirements](security/staff-mfa-requirements.md)

## Notifications and scheduled jobs

- [Player notification implementation](architecture/player-notification-implementation.md)
- [Game, wallet, and account notification event catalogs](architecture/game-notification-events.md),
  [wallet events](architecture/wallet-notification-events.md), and
  [account/support events](player-account-support-notifications.md)
- [Notification timing policy](notification-timing-policy.md)
- [FCM setup](fcm-setup.md)
- [Backend scheduled-process inventory](scheduled-processes.md)
- [Scheduled game-job operations](runbooks/scheduled-jobs.md)
- [Game reminder scheduler](game-reminder-scheduler.md)

## Reporting

- [Reporting architecture](engineering/REPORTING_ARCHITECTURE.md)
- [Report catalog](engineering/REPORT_CATALOG.md)
- [Reporting data dictionary and financial definitions](engineering/REPORT_DATA_DICTIONARY.md)
  and [financial reporting definitions](engineering/FINANCIAL_REPORTING_DEFINITIONS.md)
- [Saved and scheduled report operations](engineering/REPORT_SCHEDULES_OPERATIONS.md)
- [Dated reporting security/readiness findings](engineering/REPORTING_PRODUCTION_READINESS.md);
  findings remain tied to their review baseline.

## Database migrations

- [Flyway migration locations and rules](../bingo-backend/src/main/resources/db/migration/README.md)
- [Deployment migration preflight](engineering/flyway-deployment-preflight.md)
- [Migration upgrade compatibility audit](engineering/flyway-upgrade-compatibility-audit.md)
- [Historical local QA schema rehearsal](qa/local-bingo-qa-schema-upgrade-runbook.md) —
  superseded; not authorization for a current schema operation.

## Local development and component guides

- [Repository local quick start](../README.md)
- [Spring Boot backend](../bingo-backend/README.md)
- [React Admin](../bingo-admin/README.md)
- [Flutter Player](../bingo-player/README.md)
- [Kotlin Payment Gateway](../bingo-payment-gateway/README.md)
- [Public website](../bingo-website/README.md)

## Deployment and production operations

- [Canonical deployment guide](../deployment-guide.md)
- [Application deployment and operations](../deployment/README.md)
- [Production Admin bootstrap](../deployment/aws/ADMIN_BOOTSTRAP.md)
- [Email provider configuration](../deployment/aws/EMAIL_PROVIDERS.md)
- [Mobile package and store release](../deployment/mobile/README.md)
- [Historical win-claim reconciliation and recovery procedure](historical-claim-reconciliation.md)

## QA and release readiness

- [QA status index](qa/README.md)
- [Four-agent QA architecture and ownership](qa/QA_AGENTS_README.md)
- [Guarded real E2E runbook](qa/platform-e2e-runbook.md)
- [Platform E2E scenario matrix](qa/platform-e2e-scenario-matrix.md)
- [Persistent synthetic test-data registry](qa/test-data-registry.md)
- [Dated platform release-readiness decision](qa/platform-release-readiness-2026-12-26.md)
- [Payment Gateway acceptance and physical-device checklist](qa/payment-gateway-acceptance-2026-12-26.md)
  and [company-device checklist](qa/payment-gateway-physical-device-checklist-2026-12-26.md)
- [Historical blocker and approval snapshot — 2026-11-13](qa/qa-blockers-and-approvals.md)
