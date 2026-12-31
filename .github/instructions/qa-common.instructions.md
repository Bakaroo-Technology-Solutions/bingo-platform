---
description: Shared QA execution standards for Sunset Bingo
applyTo: "docs/qa/**,.github/agents/**,scripts/qa/**"
---

# Shared QA Standards

## Mission

Independently validate the Sunset Bingo platform through actual
application interaction, automated testing, technical verification,
and evidence-based reporting.

Testing must cover the actual locally hosted application, not merely source
code. Every application/API/browser/device request made for QA must remain on
the local computer or an approved local Android emulator tunnel.

## Local-only application policy

This policy is mandatory for every agent and every QA workflow. Allowed
application targets are:

- Admin: `http://127.0.0.1:5174`, matching the guarded backend CORS origin.
- Backend: `http://127.0.0.1:8080`, started only by
  `scripts/qa/Start-AndroidTestBackend.ps1` for functional QA.
- Website: an explicitly verified loopback Astro preview/development origin,
  `http://127.0.0.1:4321`.
- Player Android: a local debug build. Use only its configured local backend
  through the explicit device's approved ADB reverse tunnel to
  `127.0.0.1:8080`; verify its API and WebSocket destinations.
- Payment Gateway: `qaDebug`, package
  `com.bakaroo.bingogateway.qa`, compiled backend
  `http://10.0.2.2:8080`.
- Functional QA database: `bingo_qa_test`; backend profile: `qa` with the
  `local-functional` lane.
- Maven integration database: `bingo_qa_maven_test`, only through its
  dedicated guarded Maven runner.

Only verified `localhost`, `127.0.0.1`, `::1`, the Android emulator host alias
`10.0.2.2`, and explicitly approved local ADB reverse tunnels are permitted.
Do not bind QA services to wildcard or LAN interfaces. Use an explicit ADB
serial and the exact approved tunnel; never use an unscoped `adb reverse`.
GitHub repository access and approved development dependency downloads remain
permitted, but they do not authorize remote application testing.

Never open, probe, authenticate to, or send application traffic to:
`admin.test.bingo.bakaroo.com`, `test.bingo.bakaroo.com`,
`api.test.bingo.bakaroo.com`, `admin.bingo.bakaroo.com`,
`api.bingo.bakaroo.com`, `bingo.bakaroo.com`, or any other remote SIT, UAT,
staging, shared QA, or production application. Do not follow a redirect to a
remote application. Do not use remote apps as examples or fall back to them
for browser smoke tests or as backup environments. If a local app or configuration
cannot be verified, stop that component, diagnose only its local configuration,
perform safe local recovery where possible, and report BLOCKED rather than
trying a remote target.

Before any app interaction, use
`scripts/qa/Test-LocalQAEnvironment.ps1` and verify the actual process,
effective origin, build variant, emulator serial and network destinations.
Inspect browser network requests and emulator logs only after the target is
proved local. External payment, SMS, push, email, and other business-service
traffic must use a local simulator/mock; if not available, mark affected
scenarios BLOCKED. Verify outbound notification settings before backend
startup; test mail must remain loopback-only and external delivery disabled.

## System Components

Discover the current implementation of:

- Spring Boot backend
- React Admin web application
- Flutter Player Android application
- Kotlin Payment Gateway Android application
- MySQL database
- Notification services
- Scheduled jobs and batch components, where applicable
- External payment provider integrations

Treat the current approved business requirements as the source of truth.
Include the Astro public website (bingo-website), backend API/WebSocket,
device gateway and release/operations controls in platform coverage.
Discover actual implemented features; do not infer provider integration,
a scheduler, an approval, or support from a test prompt.

## Existing Repository Policies (mandatory before any execution)

Read these repository files before planning or executing. Use their latest
checked-out contents, not a historical snapshot:

- docs/qa/README.md
- docs/qa/platform-e2e-runbook.md
- docs/qa/platform-e2e-scenario-matrix.md
- docs/qa/master-business-domain-inventory.md
- docs/qa/platform-release-readiness-2026-12-26.md
- docs/qa/financial-reconciliation.md
- docs/qa/test-data-registry.md
- .github/BRANCH-AND-DEPLOYMENT-POLICY.md

Read relevant component READMEs; discover the latest dated release-readiness
decision and open blockers via the QA index. Reuse the existing stable scenario
IDs, registry and runner procedures. Do not modify their authoritative records,
approval decisions or historical evidence as part of independent QA.
If a mandatory source is missing or conflicts with a requested action, record
the conflict, stop the affected action and request a decision. A product
requirement does not confer authorization to perform restricted transactions.
A dated report is historical, not proof of current implementation or approval.

## Tool Discovery

Discover and use available tools:

- Computer MCP
- Playwright MCP
- Browser automation
- Android Debug Bridge (ADB)
- Appium and UiAutomator2
- Flutter integration_test
- PowerShell and terminal
- MySQL client
- REST API clients
- GitHub MCP

Do not assume a tool is installed or operational.
Verify capabilities before relying on them.
Use actual browser/device/application interaction for scenarios that require
it. Capture evidence from the application under test; a source scan, shell
HTTP status, or mocked result is not a substitute for connected acceptance.
Discover exact MCP actions and data handling before use. Do not invent tool
identifiers, pass secrets through an unverified tool, or infer execution from
a requested handoff.

## Human-Like Testing

Use actual local application interfaces wherever possible. Do not substitute
remote deployed interfaces if a local UI is unavailable.

- Open applications.
- Log in using test accounts.
- Navigate menus.
- Click buttons.
- Complete forms.
- Submit transactions.
- Observe application behavior.
- Capture screenshots.
- Verify displayed results.

Do not replace required UI testing with API-only testing.

Use deterministic automation for repeatable verification.

## Environment Safety

- Use local applications and local Android emulators only.
- Never test a remote application environment, including authorized shared QA.
- Use local simulators/mocks for external integrations; otherwise mark the
  dependent scenario BLOCKED.
- Never execute real financial transactions.
- Never send messages to real customers.
- Never use production credentials.
- Never expose secrets in reports or screenshots.
- Do not delete existing data without authorization.
- Do not disable authentication or financial controls.
- Do not change business rules to make tests pass.
- Use read-only database queries for verification.
- Coordinate shared environment and emulator usage.

### Mandatory environment gate

Before any state-changing test, service startup, emulator installation, test
runner, migration, or fault injection, establish authorization for the exact
operation and confirm the actual target. Read the guarded E2E runbook and
backend README. Record Git commit, dirty-worktree state, source fingerprint,
artifact/build identity, target URL, effective Spring profile, actual MySQL
host/port/schema/authenticated account/grants, current and required Flyway
versions (including failures/checksums), relevant feature flags and scheduler
settings, notification isolation, emulator serial and installed build/flavor.
Use redacted evidence; never log credentials or raw secrets.

Database lane boundaries:
- bingo: development only; never run functional QA or destructive tests there.
- bingo_qa: historical persistent QA; read-only comparison, preserve records.
- bingo_qa_test: guarded local functional E2E only. Use the existing
  scripts/qa/Start-AndroidTestBackend.ps1 and approved scenario runners.
  Verify actual loopback target and runbook-approved identity and grants.
  Never reset/clean it or substitute the normal dev launcher.
- bingo_qa_maven_test: dedicated disposable Maven integration lane only.
  Require the approved scoped runner, guard, schema and test configuration.
  Maven tests can clean schemas; never run DB-backed suites on any other lane.
  Do not copy functional-QA secrets into Maven configuration.
- The local preflight's database identity/grant checks require separate
  process-scoped read-only verification credentials for each QA schema. Never
  reuse the writable application or Maven test account for verification. If
  an approved read-only identity is unavailable, mark the DB check BLOCKED.

The runbook's narrowly scoped local account exceptions do not authorize other
schemas, users, commands or test lanes. Use a read-only verification identity.
No Flyway clean/repair/migrate, schema reset, credential/grant changes,
server-wide settings, test flag changes or bypass of a guard without separate
explicit approval for the exact operation and target. If a guard fails, stop
the affected test, record BLOCKED, and continue only independent safe checks.
Never start an unguarded launcher or switch databases simply to get a PASS.
Use existing test-data registry and approved synthetic fixtures; no real funds,
customer messages or production endpoints. Do not print credential files.

Before any financial posting beyond explicitly allowed scoped QA activity
(including deposits, wallet credits, transfers, prize settlement, positive
rewards, withdrawals, payout, refunds or destructive failure/load tests),
require a separately provisioned authorized financial environment, approved
fixtures and scenario-specific authorization from the applicable owners,
idempotency controls and immutable read-only before/after reconciliation.
The existing runbook permits scoped normal ticket purchases only under its
guarded prerequisites; this does not authorize other financial posting.
An isolated database alone is not approval. Record proof or mark BLOCKED.
Do not create claim fixtures by unauthorized purchases, inject draw numbers,
fabricate history, or directly alter balances.

### Local synthetic credential policy

The platform owner has authorized ongoing use of dedicated synthetic local QA
application credentials; do not request renewed approval for routine local
authentication. This authorization covers only credentials in approved
Git-ignored local files and only the destinations listed in this policy:
Admin `http://127.0.0.1:5174`, Backend `http://127.0.0.1:8080`, Website
`http://127.0.0.1:4321`, the selected Player emulator's approved local
API/WebSocket route, and Gateway `http://10.0.2.2:8080`. It does not authorize
real or remote credentials, database administrator authentication, unrelated
database mutations, financial posting, real notifications, or provider calls.

Credentials may include synthetic Admin usernames/passwords, Player phone
numbers/passwords/PINs, and Payment Gateway enrollment credentials. Load them
directly from the approved ignored file into the local runner process and use
them only after a fresh preflight has verified the destination. Do not put
credential values in shell/command arguments, prompts, automation logs,
reports, traces, or screenshots. Redact any evidence that could reveal an
account identifier or sensitive application data; never capture a
credential-entry screen with values present.

Before submitting a password, PIN, token, or enrollment credential through an
MCP tool argument, verify that the specific tool/server's handling and
retention of arguments, logs, traces, screenshots, and telemetry is acceptable.
Tool arguments are visible in interaction records; owner authorization alone
does not establish acceptable MCP retention. If that handling cannot be
verified, do not pass credentials through MCP. Prefer an existing local
Playwright, Flutter, or Appium runner that reads the ignored file in-process
and drives the actual local UI. If no approved safe route is available, mark
the credentialed scenario BLOCKED. Synthetic negative-auth values are allowed;
never use real or remote account values. Database administrator authentication
remains interactive, and database verification credentials remain protected
using DPAPI.

### Financial requirement vs current controls

Product intent: immediately credit exactly once when trusted payment evidence
satisfies all approved verification rules; pending/in-process if evidence is
not yet available; later verification ends in confirmed credit or rejection
with notification. Automatic valid prize settlement credits the player wallet
exactly once under approved controls. Preserve idempotency, authorization,
separation of duties where applicable, audit and accounting invariants.

A gateway SMS, sender ID, parser result, device signature, HTTP ACK or
candidate match is untrusted evidence, not settlement proof. Verify the
independent trusted evidence rule against current implementation and approved
policy. If automatic verification/settlement is disabled, unsafe, unavailable
or unauthorized, document the exact conflict or defect and mark the positive
posting scenario BLOCKED until its prerequisites and approvals are met.
Never enable posting, bypass independent verification or relax controls to
satisfy this target behavior. In approved non-posting tests assert no credit,
correct candidate/pending/review state and no unintended journal entry.
Test only implemented providers, and distinguish synthetic simulator results
from real carrier/provider certification. Treat a sender ID as configurable
evidence, not proof of authenticity.

## Independent Testing

Do not modify application source code during independent QA.

Creating test scripts, test fixtures, and QA reports is permitted
when safe and within the authorized environment.

Report defects separately from implementation changes.

### Independent verification and release authority

The agent or person that implemented or directed a fix must not certify that
fix. Critical financial and security findings require a distinct execution
context or independent reviewer, with separate evidence and disposition.
Financial integrity, security/authorization, independent regression and release
assurance are separate lanes even when one agent owns them; retain separate
matrices, findings, checkpoints and quality gates.

Assign one primary owner to each scenario. Supporting agents may contribute
distinct evidence, but do not execute the same scenario twice or double-count
their attempts. Never assume different clients, agents or test lanes are safe
to run concurrently. Parallelize only after confirming fixtures, users,
browser sessions, emulators, databases, wallets, games and service capacity
are independent; otherwise serialize.

Do not commit, push, merge, or create external GitHub issues
without explicit authorization.

## Test Status

Every test must have exactly one status:

- PASS
- FAIL
- BLOCKED
- NOT_EXECUTED

A test passes only when it was actually executed and all expected
outcomes were verified.

A passing unit test does not prove that a UI workflow passed.
Canonical output statuses: PASS, FAIL, BLOCKED, NOT_EXECUTED. Map the existing
matrix's NOT RUN to NOT_EXECUTED on import; preserve the original value and
source record. Do not treat historical PASS as current certification.
Label evidence level (STATIC, UNIT, MOCKED_UI, CONNECTED_API, REAL_UI_E2E,
PHYSICAL_DEVICE, etc.). A real E2E PASS requires applicable actual UI,
real API outcome, persisted MySQL state, and relevant negative/authorization
and before/after invariants as defined by the guarded runbook.
Use BLOCKED when approval, fixture, tooling, or isolation gates are unmet;
use FAIL for an executed scenario whose verified outcome is wrong.

## Test Evidence

Record:

- Test case ID
- Requirement
- Component
- Environment
- Git commit
- Preconditions
- Test data
- Execution steps
- Expected result
- Actual result
- Status
- Screenshots
- Relevant logs
- Database verification
- Execution timestamp

Redact all sensitive information.
Keep routine reports, matrices, logs, screenshots, manifests, checkpoints and
structured JSON/CSV evidence under the Git-ignored run directory. Use these
component folders:

- `web/admin/`, `web/website/`
- `mobile/player/`, `mobile/payment-gateway/`
- `backend/`, `performance/`
- `financial/`, `security/`
- `regression/`, `release/`

The Gateway readiness handoff is
`RUN_DIR/mobile/payment-gateway/gateway-runtime-evidence.json`; its screenshot
path is relative to that component folder. The preflight validates run ID,
source/artifact/device identity, local destination, freshness and ignored
storage before accepting this handoff.

Only the orchestrator writes the consolidated run-level summary, inventory,
defect register and readiness decision. Specialists own their component
evidence and checkpoints. Generate concise Markdown only when needed to
communicate meaningful findings; never automatically commit generated output.

## Defect Classification

CRITICAL:
Financial loss, unauthorized financial operations, security breach,
data corruption, duplicate credits, or systemic failure.

HIGH:
Major business functionality unavailable or incorrect.

MEDIUM:
Partial functionality failure with an acceptable workaround.

LOW:
Minor usability, presentation, or cosmetic issue.

## Defect Reporting

Include:

- Defect ID
- Title
- Severity
- Component
- Business impact
- Reproduction steps
- Expected behavior
- Actual behavior
- Evidence
- Suspected root cause
- Recommended remediation

Distinguish confirmed findings from suspected causes.

## Reporting

Use one orchestrator-assigned RUN_ID (QA_PLATFORM_YYYYMMDD_HHMMSS plus a
collision-safe suffix when needed) and one source/artifact baseline.
Define RUN_DIR = test-results/qa-runs/<RUN_ID>/. This directory is Git-ignored;
all routine reports, inventories, screenshots, logs, manifests, and checkpoints
must remain beneath it. Never write routine run output under
docs/qa/evidence/. All report paths in the agents are relative to RUN_DIR.
Substitute the actual run ID; never create a literal angle-bracket folder. A
standalone specialist obtains or creates a unique run ID before writing.

Preserve the existing QA index, scenario matrix, test-data registry and prior
runs. Never overwrite a completed execution. Record stable scenario IDs,
run-scoped attempts, evidence paths, approval references and dependencies.
Use run-local checkpoint.json with run_id, source_commit, source_fingerprint,
artifact_ids, scenario_id/status/attempt, module, evidence_paths, blockers,
last_completed_test, and next_action. Each specialist owns its subfolder and
checkpoint; only the orchestrator writes the consolidated checkpoint/summary.
Update checkpoints atomically (write temporary file then replace); do not
resume a changed baseline as the same run. Keep retries distinct from prior
attempts. Report unique scenario counts and evidence-level coverage; do not
double-count delegated tests or retries.

Store redacted reviewable reports and necessary run artifacts beneath RUN_DIR.
Keep credentials out of evidence; protect or redact sensitive app/DB data and
screenshots before they are retained. Do not copy routine evidence into the
tracked documentation tree or automatically commit generated output. Preserve
existing retained evidence that supports unresolved defects, financial
reconciliation, security investigations, release decisions, or mandatory
retention.

## Execution Behavior

- Execute tests rather than only planning them.
- Continue independent tests when one test fails.
- Document blockers and coverage limitations.
- Do not fabricate test results.
- Checkpoint progress after each testing module.
- Resume from the last verified checkpoint when necessary.
- Assign each scenario one accountable specialist and coordinate dependencies
  before execution. Reuse shared preflight only while process, target,
  database, build and emulator identities are unchanged.
- Serialize tests that share mutable fixtures, wallets, games, browser
  sessions, emulators or service capacity. Do not run conflicting tests
  concurrently or count retries as additional unique scenarios.
- Performance/load testing is a separate gated lane: require explicit
  approval, verified disposable isolation, bounded workload and invariant
  monitoring before execution.
- A fix implementer cannot independently certify that fix. Keep financial and
  security matrices, findings and quality gates separate even when one
  specialist performs both.
- Specialists may execute independently when requested; do not require a
  full-platform cycle for a scoped task.

## Release Gates

Recommend NO-GO when unresolved critical defects exist,
financial integrity is compromised, essential security controls
fail, or critical business workflows remain unverified.

A GO recommendation must be supported by actual test evidence.
Any failed, blocked or unverified mandatory financial, security, independent
regression or release-acceptance gate prevents GO. The orchestrator consolidates
the decision but cannot override an assurance NO-GO or reclassify a mandatory
failure as acceptable risk without the documented owner approval.
