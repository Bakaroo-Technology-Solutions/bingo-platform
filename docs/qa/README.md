# QA Documentation

Use the maintained guides for current policy and the dated evidence for the
specific run or release decision it supports. Historical test results are not
current certification.

## Latest recorded status

The latest readiness preflight currently retained in the repository is
[QA_PLATFORM_20261230_144157](evidence/platform-e2e-runs/QA_PLATFORM_20261230_144157/readiness.json),
with its [run manifest](evidence/platform-e2e-runs/QA_PLATFORM_20261230_144157/run-manifest.json)
and [remediation report](evidence/platform-e2e-runs/QA_PLATFORM_20261230_144157/remediation-report.md).
It requested Admin scope and was **BLOCKED**: `FunctionalInfrastructure` was
READY, `MavenIntegrationTests` failed on a schema-version mismatch, and the
backend runtime, Admin, and Website were not ready for application testing.
The run is bound to source commit `9b64fa31821b8c2722cb58c494c9fc79ba388f78`.
Compare both its commit and source fingerprint with the checkout before
reusing it; this preflight is not current-source certification or a full E2E
result.

The latest release decision retained here is the
[2026-12-26 platform readiness decision](platform-release-readiness-2026-12-26.md),
recorded as NO-GO. It remains a dated release decision, not a new approval or
certification for a later source baseline. The
guarded runbook describes enduring test boundaries; use run-bound readiness
and defect evidence for later observations.

The consolidated defect and blocker snapshot for
`QA_PLATFORM_20261230_123348` is retained in its
[defect register](evidence/platform-e2e-runs/QA_PLATFORM_20261230_123348/defect-register.md),
[blocker register](evidence/platform-e2e-runs/QA_PLATFORM_20261230_123348/blocker-register.md),
[run report](evidence/platform-e2e-runs/QA_PLATFORM_20261230_123348/run-report.md),
and [test inventory](evidence/platform-e2e-runs/QA_PLATFORM_20261230_123348/test-case-inventory.csv).
Those records are bound to their source commit and are not current certification.
The later [scheduler-isolation retest](evidence/platform-e2e-runs/QA_PLATFORM_20261230_134537/scheduler-isolation-report.md)
cleared the specific post-stop audit-growth concern for its tested run and
source. The [Website heading retest](evidence/platform-e2e-runs/QA_PLATFORM_20261230_141448/website-def-06-retest.md)
resolved `WEB-DEF-06` for its tested source; it does not resolve other Website
approval or release blockers.

## Current guidance

- [Latest recorded platform release-readiness decision — 2026-12-26](platform-release-readiness-2026-12-26.md) — dated NO-GO decision, source/artifact identity, component gates, blockers, and approval checklist.
- [Guarded real E2E runbook](platform-e2e-runbook.md) — prerequisites, runner
  commands, isolation, safety gates, and completion criteria.
- [Current scenario matrix](platform-e2e-scenario-matrix.md) — stable cross-client
  scenario IDs; its 2026-11-03 status column is historical, not current
  certification.
- [Business-domain inventory and historical coverage](master-business-domain-inventory.md)
  — implementation map and the consolidated D01–D39 evidence levels.
- [Financial controls and reconciliation](financial-reconciliation.md) —
  financial boundaries, verification, posting, and release evidence.
- [Persistent QA test-data registry](test-data-registry.md) — runner-readable
  record of retained test identities and state. Preserve its path and format;
  never add credentials or remove existing records through documentation work.

## Retained release evidence

Retained historical evidence under `docs/qa/evidence/` is limited to records
needed for current blockers, financial reconciliation, security investigations,
and release decisions. Routine new run output belongs only under the Git-ignored
`test-results/qa-runs/<RUN_ID>/`. Do not treat historical PASS as current
certification, discard evidence supporting an open blocker or release decision,
or expose secrets in evidence.

The retained scheduler-isolation closure is documented in
[`QA_PLATFORM_20261230_134537`](evidence/platform-e2e-runs/QA_PLATFORM_20261230_134537/scheduler-isolation-report.md).
The focused website defect retest is recorded in
[`QA_PLATFORM_20261230_141448`](evidence/platform-e2e-runs/QA_PLATFORM_20261230_141448/website-def-06-retest.md).

- [Payment Gateway acceptance — 2026-12-26](payment-gateway-acceptance-2026-12-26.md)
- [Authorized company-device acceptance checklist](payment-gateway-physical-device-checklist-2026-12-26.md)
- [Final five-component functional testing — 2026-12-26](platform-final-functional-testing-2026-12-26.md)
- [Financial integrity review — 2026-12-26](financial-integrity-review-2026-12-26.md)
- [Final independent QA review](final-independent-qa-review.md)
- [AI QA agents setup and execution guide](QA_AGENTS_README.md)
