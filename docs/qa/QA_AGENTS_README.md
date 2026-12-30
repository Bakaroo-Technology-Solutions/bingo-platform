# Sunset Bingo — AI QA agent guide (v3)

Eleven GitHub Copilot custom agents with guarded, independent QA standards,
aligned with the repository's existing QA runbooks and evidence conventions.
All application testing is local-only; verify current local targets and guards
before executing.

## Repository use (Windows)

This guide and the eleven files under `.github/agents/` are maintained in this
repository. Read the current shared instructions and run the local preflight;
do not install an archived agent package or replace repository MCP, workflow,
branch-policy, or QA evidence files. Keep runtime MCP configuration and all
credentials in approved ignored local files or secret stores. The existing
`docs/qa/README.md` index links to this guide.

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

### Local synthetic credential policy

The platform owner authorized ongoing use of synthetic Admin, Player, and
Payment Gateway credentials stored in approved Git-ignored local files. QA
agents do not need renewed approval for routine authentication at the exact
local destinations in the shared instructions. Load values inside a local
runner process and never write them to command arguments, output, reports,
traces, or screenshots. Before using an MCP credential argument, verify that
the specific server/tool's handling and retention are acceptable; tool
arguments are visible in interaction records. If this cannot be verified,
use a local Playwright/Flutter/Appium runner that reads the ignored file
in-process, or report the credentialed scenario BLOCKED.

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
| Playwright MCP | Local Admin/website browser UI, console and network |
| Mobile MCP | Local Player/Gateway emulator UI and accessibility |
| Computer MCP | Desktop/screenshots and native UI fallback |
| GitHub MCP | Read repository/CI metadata, authorized writes only |
| ADB | Explicit emulator serial, logcat and synthetic SMS simulation |
| Appium / UiAutomator2 | Optional repeatable mobile automation |
| MySQL CLI | Dedicated read-only verification account |
| Terminal, source search, Git | Guarded scripts, inspection, reports |
| Flutter, Maven, Gradle, Node | Existing component tests/build checks |
| k6/JMeter or existing harness | Approved local-only load stack only |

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

Validate only local application pages and local emulators. GitHub read-only
access is permitted, but do not probe any remote application URL. Use explicit
ADB serials; verify Player and Gateway package/build identity and local
network target. Prefer separate responsive emulators. Do not install software
or change global settings without approval. Simulated SMS is not carrier or
settlement certification.

## Local-only application architecture

Every application request, browser session, mobile interaction, and test
runner must use an application hosted on this computer or a verified local
Android emulator connection. The allowed targets are:

| Component | Local QA target | Required identity/configuration |
| --- | --- | --- |
| Admin | `http://127.0.0.1:5174` | Loopback Vite server; guarded backend CORS origin and API `http://127.0.0.1:8080` |
| Backend | `http://127.0.0.1:8080` | `android-test`, local MySQL `127.0.0.1:3306/bingo_qa_test`; external notifications disabled |
| Website | `http://127.0.0.1:4321` | Canonical URL must also be loopback and non-indexable |
| Player Android | Local Flutter debug build | `com.bakaroo.bingo_app`; explicit emulator serial; local API/WebSocket; approved ADB reverse `tcp:8080` only |
| Payment Gateway | `localDebug` only | `com.bakaroo.bingogateway.local`; compiled backend `http://10.0.2.2:8080` |
| Maven integration | No application URL | Dedicated guarded runner and `bingo_qa_maven_test` only |

Database lanes remain distinct: `bingo` is development only;
`bingo_qa` is persistent read-only comparison; `bingo_qa_test` is guarded
functional QA; `bingo_qa_maven_test` is destructive Maven integration only.
Never use an alternate schema to get a passing result.

The preflight's live DB identity/grant checks require dedicated read-only
process-scoped `BINGO_QA_READONLY_MYSQL_URL`, `_USERNAME`, and `_PASSWORD`
values for `bingo_qa_test`, plus `BINGO_QA_MAVEN_READONLY_MYSQL_URL`,
`_USERNAME`, and `_PASSWORD` for `bingo_qa_maven_test`. Obtain them only from
the approved local secret source. Never reuse the writable application or
Maven test account, save these values in command history, or print them.
Without a verified read-only identity, the database check is BLOCKED.

Only verified `localhost`, `127.0.0.1`, `::1`, Android's emulator host alias
`10.0.2.2`, and an explicitly approved local ADB reverse tunnel are allowed.
Bind local services to loopback, not wildcard or LAN interfaces. Use `adb -s
<serial> reverse tcp:8080 tcp:8080`; never create an unscoped tunnel. GitHub
repository access and approved development dependency downloads remain
permitted and are not application testing.

Do not open, probe, authenticate to, follow redirects to, or send app traffic
to `admin.test.bingo.bakaroo.com`, `test.bingo.bakaroo.com`,
`api.test.bingo.bakaroo.com`, `admin.bingo.bakaroo.com`,
`api.bingo.bakaroo.com`, `bingo.bakaroo.com`, or any other remote SIT, UAT,
staging, shared QA, or production application. Never fall back to a remote
application if a local service is unavailable. Diagnose local configuration
only, attempt safe local recovery, and report BLOCKED if unresolved.

### Local startup sequence

1. Review the current [guarded E2E runbook](platform-e2e-runbook.md), branch
   policy, and component READMEs. Check the dirty worktree and exact local
   configuration without printing credentials.
2. Discover local listeners and explicit emulator serials. Run the
   non-destructive preflight:

   ```powershell
   .\scripts\qa\Test-LocalQAEnvironment.ps1 -PlayerSerial emulator-<player> -GatewaySerial emulator-<gateway>
   ```

   It does not start services, install apps, create tunnels, query databases,
   or change emulator state. Resolve FAIL/BLOCKED before testing.
3. If the functional backend is absent, use only
   `scripts/qa/Start-AndroidTestBackend.ps1`. It must confirm the loopback
   datasource, `bingo_qa_test`, authenticated account/grants, Flyway match,
   and `android-test` profile before startup. Do not use the normal development
   launcher, migrate/reset, change grants, or bypass a guard. Keep financial
   posting, schedulers, email/push/external notifications disabled.
4. Start Admin on loopback with `VITE_API_BASE_URL=http://127.0.0.1:8080`,
   `--host 127.0.0.1`, and port 5174 only after its backend identity check.
5. Start the website with `PUBLIC_SITE_URL=http://127.0.0.1:4321`,
   `PUBLIC_SITE_INDEXABLE=false`, and Astro bound to 127.0.0.1:4321. Do not
   use a production build's remote configuration.
6. Launch Player only after backend identity is verified, using
   `scripts/Run-BingoLocal.ps1 -App player -Platform android -DeviceId
   <explicit-player-serial>`. Confirm that this creates only the approved
   reverse tunnel and uses `127.0.0.1:8080` for API and WebSocket.
7. Build Gateway with `:app:assembleLocalDebug`. Use a separate responsive
   emulator and install only that local APK as `com.bakaroo.bingogateway.local`.
   Do not launch it if existing enrollment/queued events or provider state are
   unknown. Never clear app data or uninstall an existing app without
   authorization.
8. Re-run preflight and inspect actual local browser network requests and
   emulator logs before connected scenarios. External SMS, email, push, and
   payment integrations require local simulators/mocks. If unavailable, mark
   the scenario BLOCKED; do not make real external calls.

### Emulator allocation and troubleshooting

Use ADB to inventory devices, then select two different `emulator-*` serials
that report `device`, finish booting, and respond to package/window queries.
Verify the focused window is not an Android System UI ANR. Assign one device
to Player and one to Gateway; never select automatically by device order.
Do not use a device with a remote-flavor Gateway in the foreground. Do not
launch/remove its remote-flavor app, clear data, or uninstall it. If fewer than
two healthy devices exist, continue only safe static checks and report the
mobile components BLOCKED.

For a failed local origin, inspect its listener PID, bind address, Vite/Astro
configuration, and effective local API/website origin. For a failed backend,
preserve the guard output and inspect local datasource identity and source
versus database Flyway version; never repair or migrate to clear the blocker.
For ADB issues, use the SDK's `adb.exe` with `-s <serial>` and inspect
`adb devices -l`, `getprop sys.boot_completed`, service health, and
`reverse --list` for that serial. A tunnel is not permission to contact a
remote host. If notification or provider routing cannot be proved local, do
not trigger the workflow.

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

Select QA Orchestrator, attach shared instructions, ask it to run the local
preflight and create a unique run ID, stable scenario matrix and checkpoint.
Select the
specialists individually in new chats while sharing the same run ID, baseline
and report paths. Execute Backend, Admin, Mobile, Gateway, Financial, Security
and Website according to dependencies; Performance and Release Operations
only within approval limits. Avoid simultaneous tests on the same emulator,
browser, wallet or game. Orchestrator consolidates current results. Use a
separate development agent to implement fixes; build and configure a new
local candidate and assign a new run ID before Regression QA. Consolidate
again.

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
  local environment preflight, run ID, immutable candidate baseline and scenario
  matrix. Validate actual tools and delegation. Coordinate all ten specialists
  by dependency; keep shared mutable resources serial. Execute actual eligible
  E2E flows, collect checkpoints/evidence, consolidate blockers and issue an
  evidence-based GO/NO-GO assessment. Do not modify application source.
- **Admin QA:** Open only the verified local Admin browser, use authorized accounts,
  exercise implemented navigation/forms, business workflows and negative
  permission scenarios. Capture screenshots and corroborate API/DB outcomes.
- **Mobile QA:** Launch only the local Flutter Player debug build on the
  identified emulator; interact with its screens and verify app journeys,
  notification limitations, network and session recovery.
- **Payment Gateway QA:** Discover local Gateway and Player emulators; validate
  only `localDebug` / `com.bakaroo.bingogateway.local` against
  `10.0.2.2:8080`; validate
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
- **Performance QA:** Obtain local-only load execution approval, limits, abort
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
The script checks required agents, local-only policy markers, references,
origins and file paths. This is structural validation, not a test of MCP
permissions, runtime subagent support, live DB identity/grants, or actual
application connectivity. Optionally integrate it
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
