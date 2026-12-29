# QA Documentation

Use the maintained guides for current policy and the dated evidence for the
specific run or release decision it supports. Historical test results are not
current certification.

## Current guidance

- [Authoritative platform release-readiness decision — 2026-12-26](platform-release-readiness-2026-12-26.md) — current overall NO-GO, source/artifact identity, component gates, blockers, and approval checklist.
- [Guarded real E2E runbook](platform-e2e-runbook.md) — prerequisites, runner
  commands, isolation, safety gates, and completion criteria.
- [Current scenario matrix](platform-e2e-scenario-matrix.md) — stable cross-client
  scenario IDs and the latest recorded run status.
- [Business-domain inventory and historical coverage](master-business-domain-inventory.md)
  — implementation map and the consolidated D01–D39 evidence levels.
- [Current blockers and approvals](qa-blockers-and-approvals.md) — unresolved
  product, finance, security, database, operations, and release gates.
- [Financial controls and reconciliation](financial-reconciliation.md) —
  financial boundaries, verification, posting, and release evidence.
- [Local QA V22→V40 schema upgrade and recovery runbook](local-bingo-qa-schema-upgrade-runbook.md) —
  supersedes the V23-only instructions; prepared for review, not authorization.
- [Persistent QA test-data registry](test-data-registry.md) — runner-readable
  record of retained test identities and state. Preserve its path and format;
  never add credentials or remove existing records through documentation work.

## Retained release evidence

The following six dated QA records remain linked because release decisions and
reviews depend on them:

- [Release checklist](release-checklist.md) and [release blockers](release-blockers.md)
- [Production-readiness report](production-readiness-report.md) and
  [QA execution results](qa-execution-plan-and-results.md)
- [Defect remediation matrix](defect-remediation-matrix.md) and
  [final independent review](final-independent-qa-review.md)

Additional retained run-specific evidence is under `docs/qa/evidence/`,
including the latest platform run report. Do not treat any historical PASS as
current certification, discard evidence supporting an open blocker or release
decision, or expose secrets in evidence.

- [Payment Gateway acceptance — 2026-12-26](payment-gateway-acceptance-2026-12-26.md)
- [Authorized company-device acceptance checklist](payment-gateway-physical-device-checklist-2026-12-26.md)
- [Final five-component functional testing — 2026-12-26](platform-final-functional-testing-2026-12-26.md)
- [AI QA agents setup and execution guide](QA_AGENTS_README.md)
