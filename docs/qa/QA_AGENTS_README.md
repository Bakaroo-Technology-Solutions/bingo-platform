# Sunset Bingo — AI QA agent guide (v2)

Eleven GitHub Copilot custom agents with guarded, independent QA standards,
aligned with the repository's existing QA runbooks and evidence conventions.
This package was prepared against the reviewed functional-review configuration
(commit b6ccd94); verify current repository policies before executing.

## Installation (Windows)

Extract the archive into a temporary directory. Merge its .github, docs and
scripts folders into D:\GitHub\bingo-platform. Review filename collisions
before replacing the seven previous QA agent files and shared QA instructions.
If a file has been locally customized, merge those changes rather than
discarding them. If .github/copilot-instructions.md now exists, merge its
existing contents with the supplied repository-wide guidance. Preserve all
other agents, workflows, branch policy, existing documentation and root README.

The archive puts this guide directly at docs/qa/QA_AGENTS_README.md. Add this
line to the existing docs/qa/README.md under Current guidance (do not replace
that index or the root README):

    - [AI QA agents setup and execution guide](QA_AGENTS_README.md)

The package contains no runtime MCP configuration with credentials, no
applications, test fixtures, or historical reports. No GitHub changes are
made by extraction.

## Agent inventory

| Agent | Responsibility |
| --- | --- |
| QA Orchestrator | Preflight, master matrix, coordination, E2E and release decision |
| Admin QA | Browser and RBAC workflows |
| Mobile QA | Actual Flutter Player emulator journeys |
| Payment Gateway QA | Kotlin Gateway/device and candidate payment evidence |
| Financial QA | Wallet, ledger, exact-once behavior and reconciliation |
| Security QA | Authorization, authentication and isolation |
| Regression QA | Reproduce/retest defects and regression |
| Backend QA | Spring Boot API, migrations, jobs, WebSockets, integration tests |
| Website QA | Astro preview, content, responsive UI, links |
| Performance QA | Approved bounded load, capacity and resilience |
| Release and Operations QA | CI provenance, deployment gates, device acceptance, recovery |

All agents must explicitly read .github/instructions/qa-common.instructions.md
and its mandatory repository policy references on every run. The scoped
applyTo pattern does not guarantee automatic attachment for every chat; attach
the shared file if necessary. .github/copilot-instructions.md is general
repository guidance and does not convert all development tasks into QA work.

## Configure MCP and native tools

For VS Code editor-managed MCP, merge the following into the existing
.vscode/mcp.json. The file is ignored in this repository; no replacement
configuration is shipped. Keep your existing Computer MCP entry and don't
duplicate any servers already configured at user level.

```json
{
  "servers": {
    "playwright": {
      "type": "stdio",
      "command": "npx",
      "args": ["-y", "@playwright/mcp@latest", "--browser", "chrome", "--isolated"]
    },
    "mobile-mcp": {
      "type": "stdio",
      "command": "npx",
      "args": ["-y", "@mobilenext/mobile-mcp@latest"]
    },
    "github": {
      "type": "http",
      "url": "https://api.githubcopilot.com/mcp/"
    }
  }
}
```

This is the editor-managed configuration example from the previous package.
Depending on installed VS Code/Copilot harness, native .mcp.json may use
mcpServers instead of servers; version-specific migration and supported
forwarding differ. Use the active harness's official configuration UI,
prefer managed GitHub integration if already available, and inspect logs and
actual tool IDs. No known Computer MCP launch command is assumed. Use trusted
sources; after validation pin working MCP package versions. Do not put tokens
in Git and do not grant unrestricted automatic approval.

| Tool | Recommended use |
| --- | --- |
| Playwright MCP | Admin/website browser UI, console and network |
| Mobile MCP | Player/Gateway emulator UI and accessibility |
| Computer MCP | Desktop/screenshots and native UI fallback |
| GitHub MCP | Read repository/CI metadata, authorized writes only |
| ADB | Explicit emulator serial, logcat and synthetic SMS simulation |
| Appium / UiAutomator2 | Optional repeatable mobile automation |
| MySQL CLI | Dedicated read-only verification account |
| Terminal, source search, Git | Guarded scripts, inspection, reports |
| Flutter, Maven, Gradle, Node | Existing component tests/build checks |
| k6/JMeter or existing harness | Approved separate load environment only |

Select tools in the actual Copilot Configure Tools picker; keep the minimum
necessary permissions, including file read/write for QA reports and local
tool execution only as authorized. The supplied YAML deliberately does not
invent exact MCP tool IDs, model names or version-dependent invocation fields.
Tool permission alone is not operational authorization.

Verify installed toolchain before running any QA:

```powershell
node --version
npm --version
java -version
mvn -version
adb version
adb devices -l
emulator -list-avds
flutter doctor -v
mysql --version
```

Use existing project versions; check required Appium/driver/Node
compatibility before installing. Do not install new software or change global
settings without approval. Optional local Appium (if approved):
```powershell
npm install -g appium
appium driver install uiautomator2
appium driver doctor uiautomator2
appium --address 127.0.0.1 --port 4723
```

Validate an actual browser login page, mobile device list and known QA app,
desktop screenshot, read-only DB query, and GitHub read-only access. Use
explicit ADB serials; verify actual Player and Gateway package and build
environment. Prefer separate emulators. Follow documented launcher network
configuration, not a guessed backend URL. Gateway remote flavors may point
to shared test services; verify the local flavor and backend origin.
Simulated SMS delivery is not carrier or settlement certification.

## Non-negotiable environment and financial safety

Read the current [E2E runbook](platform-e2e-runbook.md), [scenario matrix](platform-e2e-scenario-matrix.md),
[blockers](qa-blockers-and-approvals.md), [financial controls](financial-reconciliation.md),
[test-data registry](test-data-registry.md) and [QA index](README.md).
Reuse existing stable IDs and protected records. Old release decisions are
historical, not a new approval.

- bingo = development only; bingo_qa = historical read-only comparison.
- bingo_qa_test = guarded local functional QA; use scripts/qa/Start-AndroidTestBackend.ps1.
- bingo_qa_maven_test = approved disposable Maven only; do not run Maven DB
  integration tests against any other schema.
- Verify actual authenticated account, grants, host, schema, profile, Flyway
  history/version, artifact, scheduler flags and notification isolation before
  executing affected tests. Respect all existing runbook guards; never run
  normal dev startup in place of the guarded launcher.
- Obtain separate authorization for restricted financial posting, migration,
  reset, fault injection, load, physical device and release operations. Never
  use real funds or real customer notifications. Do not bypass financial
  controls or change DB records simply to pass.
- Desired deposit behavior: independently trusted verification -> exact-once
  wallet credit; missing evidence -> in-process/pending; later outcome ->
  credit or rejection with notification. SMS or matched candidate is not
  trusted settlement evidence. Where automatic credit is unavailable or
  unauthorized, verify approved no-credit behavior and mark positive posting
  BLOCKED; report the conflict. Automatic prize settlement is also gated by
  authorization and approved fixtures. No fabricated draws or settlement.
- Do not assume Telebirr, CBE Birr and M-Pesa are all implemented. Test only
  the actual supported catalog and distinguish emulator evidence from physical
  device/provider certification.

## Sequential execution (recommended first)

Select QA Orchestrator, attach shared instructions, ask it to preflight and
create a unique run ID, stable scenario matrix and checkpoint. Select the
specialists individually in new chats while sharing the same run ID, baseline
and report paths. Execute Backend, Admin, Mobile, Gateway, Financial, Security
and Website according to dependencies; Performance and Release Operations
only within approval limits. Avoid simultaneous tests on the same emulator,
browser, wallet or game. Orchestrator consolidates current results. Use a
separate development agent to implement fixes; deploy a new authorized
candidate and assign a new run ID before Regression QA. Consolidate again.

## Delegated execution

Confirm real custom-subagent support in your selected VS Code/Copilot harness.
Enable the supported invocation tool for QA Orchestrator in Configure Tools;
verify specialists are discoverable and callable and retain MCP/terminal
access. Request a small read-only delegated discovery first, inspect actual
invocation and returned report, then proceed. If invoking a specialist or
accessing local tools fails, use sequential selection or explicit handoff.
Do not treat handoff buttons or agent names in text as actual delegation.
Serialize shared state. Require actual return reports and evidence before
marking a specialist task done. Regression retesting follows a new candidate.

## Copyable execution prompts

Each prompt assumes the shared safety rules and exact approved local target.
Stop affected tests if a prerequisite fails; continue independent safe work.

- **QA Orchestrator:** Read the shared QA and repository policies. Establish an
  environment preflight, run ID, immutable candidate baseline and scenario
  matrix. Validate actual tools and delegation. Coordinate all ten specialists
  by dependency; keep shared mutable resources serial. Execute actual eligible
  E2E flows, collect checkpoints/evidence, consolidate blockers and issue an
  evidence-based GO/NO-GO assessment. Do not modify application source.
- **Admin QA:** Open the guarded local Admin browser, use authorized accounts,
  exercise implemented navigation/forms, business workflows and negative
  permission scenarios. Capture screenshots and corroborate API/DB outcomes.
- **Mobile QA:** Launch the actual authorized Flutter Player QA build on the
  identified emulator; interact with its screens and verify app journeys,
  notification limitations, network and session recovery.
- **Payment Gateway QA:** Discover local Gateway and Player emulators; validate
  enrollment, account/SIM assignment, synthetic events, candidate matching,
  offline retry and duplicates. Verify no credit from untrusted SMS; test
  trusted immediate/delayed credit only after approval.
- **Financial QA:** Establish wallet/ledger baseline with read-only queries;
  execute only approved financial scenarios; verify exact-once effects,
  concurrency, rollback and reconciliation.
- **Security QA:** Test authorized local RBAC, authentication, ownership and
  backend authorization with non-destructive scoped test cases. Redact evidence.
- **Regression QA:** Compare prior and current candidate, reproduce fixed
  defects and run applicable guarded automated and actual UI E2E scenarios.
  Retain old evidence and record new results separately.
- **Backend QA:** Inventory real APIs, run approved database-free or guarded
  isolated integration tests; verify endpoint contracts, migration procedures,
  recovery, jobs and authoritative WebSocket draw sequence.
- **Website QA:** Open local Astro preview in browser, verify routes, downloads,
  current approved public policy wording, links, responsive UI and accessibility;
  run supported local checks/build.
- **Performance QA:** Obtain separate load execution approval, limits, abort
  criteria and fixtures. Run bounded staged scenarios, collect actual metrics
  and invariants, report measured limits only.
- **Release and Operations QA:** Review current candidate provenance, CI,
  branch/environment settings, approvals, signing/installation evidence,
  physical device checklist and recovery/monitoring. No deployment or write
  actions; report missing evidence and release gates.

## Reporting

RUN_DIR = docs/qa/evidence/platform-e2e-runs/<RUN_ID>/.
Use a unique identifier such as QA_PLATFORM_YYYYMMDD_HHMMSS plus suffix if
needed. Specialist reports/checkpoint.json live under module-named directories;
the orchestrator owns the consolidated run-report.md, test-case-matrix.csv,
defect-register.md and checkpoint.json. New builds get new run IDs. Do not
overwrite retained evidence. Raw sensitive logs/screenshots remain under
ignored test-results/qa-runs/ or approved protected storage; commit only
reviewed redacted evidence if authorized.

Statuses PASS, FAIL, BLOCKED, NOT_EXECUTED (map historical NOT RUN to
NOT_EXECUTED without altering the original). Report actual test exits and
unique scenario coverage, separate unit/mock vs connected API/real UI evidence.
No production GO with unresolved critical financial, security, integrity or
critical workflow coverage gaps.

## Validate configuration after copying

From the repository root run:
```powershell
python .\scripts\qa\validate-qa-agents.py --require-repo
```

For package-only pre-install validation omit --require-repo. The validator is
read-only and works with standard Python 3 for the shipped simple scalar
frontmatter. If adding advanced YAML options, install PyYAML in an approved
environment for full YAML parsing; it is used automatically when present.
The script checks required agents, shared policy markers, references and file
paths. This is structural validation, not a test of MCP permissions, runtime
subagent support, DB guards or actual deployed apps. Optionally integrate it
into existing CI via a separately reviewed change; the archive does not
replace existing workflow files.

## References

- VS Code agents: https://code.visualstudio.com/docs/agent-customization/custom-agents
- VS Code MCP: https://code.visualstudio.com/docs/agents/run/manage-mcp-servers
- Copilot customization migration: https://code.visualstudio.com/docs/agent-customization/migrate-customizations
- Playwright MCP: https://github.com/microsoft/playwright-mcp
- Mobile MCP: https://github.com/mobile-next/mobile-mcp
- GitHub MCP: https://github.com/github/github-mcp-server
- ADB: https://developer.android.com/tools/adb
- Appium: https://appium.io/docs/en/latest/
