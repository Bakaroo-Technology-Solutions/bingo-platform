# Admin QA Report

**Run:** `QA_PLATFORM_20261230_070958`  
**Execution date:** 2026-12-30 (local time, America/New_York)  
**Branch / source commit:** `functional-review` / `6be7dffd363ed872f4268292ca8292efe17bcc35`  
**Admin source fingerprint:** `2E509856E4E03B8864D435C871D9A045B7B91BE073FC69846B457EB63F5A933C`  
**Disposition:** **BLOCKED — no Admin UI authentication or functional scenario was run**

## Scope and safety

This Admin-only continuation was read-only except for ordinary preflight
inspection. No application source or QA policy was changed. No application
record, invitation, role, setting, financial item, or session was created or
modified. No financial action, migration, backend start/restart, or process
termination was performed. PID `14368` was not stopped, replaced, or presented
as a current-run backend.

The worktree was already dirty before Admin execution. It contained prior
changes to QA documentation/policy scripts and existing run evidence; these
were preserved. This Admin work added only the files in this `admin-qa`
folder.

## Fresh Admin preflight

The mandatory `scripts/qa/Test-LocalQAEnvironment.ps1` Admin-scope preflight
was run fresh before any UI access. Its successful report generation used
preflight run `QA_PLATFORM_20261230_072924`:

- Readiness: **BLOCKED**; the script returned exit code `2`.
- The approved Admin origin is loopback-only, but no local Admin listener was
  present on port `5174`. No browser was opened and no UI request was sent.
- Backend runtime was **BLOCKED** because the listener could not be accepted
  as a complete current-run identity.
- Functional QA DB isolation was **BLOCKED** in this fresh process because
  the dedicated process-scoped read-only verification credentials were not
  configured. The earlier same-run `FunctionalInfrastructure` result in the
  backend evidence remains preserved, but does not replace this fresh Admin
  scope result.
- Ignored local test-account configuration was detected without displaying
  values. Admin login was **not attempted** because the required backend,
  database, notification, and bind gates were not all established. No
  credential value was submitted through MCP or written to evidence.
- The preflight report's configured client target is local; this does not
  establish a usable Admin UI or an acceptable current-run backend identity.

Evidence: [fresh Admin readiness](../../QA_PLATFORM_20261230_072924/readiness.json)
and [preflight remediation summary](../../QA_PLATFORM_20261230_072924/remediation-report.md).

An initial attempt to put the preflight report directly at the specialist
report path failed during report persistence because the preflight also writes
a root-level remediation report under its independently generated run
directory. It did not overwrite existing evidence. The normal, default-path
preflight was then run and produced the linked evidence above.

## Backend identity gate

The current-run Backend QA evidence states that port `8080` is occupied by
PID `14368`, whose recorded guarded identity belongs to
`QA_PLATFORM_20261230_063028` and a different source commit. Its backend source
fingerprint matches this checkout, and the prior Backend QA report recorded
health/database `UP`; these facts do **not** make it a current-run identity.
No current Admin preflight accepted that listener. PID `14368` remains
untouched.

The guarded Admin scheduling runner requires a verified isolated backend and
creates/cancels a retained session with audit effects, which is outside this
request's strict read-only scope. The generic Admin smoke/auth Playwright specs
are not the documented guarded local runner for this continuation; the
runbook forbids an unguarded general Playwright suite against a live database.
With no local Admin listener and no current-run backend identity, there was no
safe supported route to an actual UI authentication smoke. No alternative
origin or remote service was used.

## Results and coverage

The preflight is the only executed Admin test and is **BLOCKED**. The 18
scenario rows in `ADMIN_TEST_CASES.csv` are all **BLOCKED** because their
required local UI/backend gates were unmet, or because the requested
read-only scope explicitly excludes their state-changing/financial workflow.
There are **0 PASS**, **0 FAIL**, **19 BLOCKED** test rows total, and **0**
current-run real-UI E2E scenarios. The scenario rows do not imply that
navigation items were discovered: no authenticated UI was available, so
navigation discovery and hands-on control coverage remain unexecuted.

Coverage blocked includes authentication/session/account restrictions,
permissions, dashboard and data accuracy, user/player management, game
configuration and lifecycle, deposits/withdrawals/prizes/ledger/reports,
Payment Gateway administration, campaigns, audit/support, system settings,
localization, calendar/timezone presentation, and cross-client workflows.
No screenshots were captured because no UI workflow was opened; see
`redacted-evidence/README.md`.

No confirmed Admin product defect was established. Environment/startup and
authorization prerequisites are recorded as blockers, not application
defects. See [Admin defects and blockers](ADMIN_DEFECTS.md).

## Next action

Resume Admin UI testing only after a fresh Admin-scope preflight can verify
the exact local Admin origin, current-run guarded backend identity and
database isolation. Do not stop or replace PID `14368` without separate
authorization and a guarded, run-ID-compatible procedure. Then select only
read-only Admin cases compatible with the approved scope and use a local
runner that loads synthetic credentials in-process. Keep all mutations,
financial actions, and external-provider scenarios blocked unless separately
authorized.
