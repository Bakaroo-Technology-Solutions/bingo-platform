# Sunset Bingo QA agents

The repository defines six GitHub Copilot custom QA agents under
`.github/agents/`. They share the mandatory execution contract in
`.github/instructions/qa-common.instructions.md`; the current QA index,
scenario inventory, local-only runbook and branch policy remain authoritative.
This guide describes ownership and use, not a substitute for those controls.
Routine evidence belongs only under the Git-ignored
`test-results/qa-runs/<RUN_ID>/`.

## Agent architecture

| Agent | Merged ownership | Primary evidence |
| --- | --- | --- |
| QA Orchestrator | Master plan, common baseline/preflight, scenario allocation, dependencies, specialist handoffs, checkpoint/resume and consolidated release recommendation | Run root |
| Web QA | React Admin and Astro public website browser workflows | `web/admin/`, `web/website/` |
| Mobile QA | Flutter Player and Kotlin Payment Gateway; separate builds, devices, matrices and evidence | `mobile/player/`, `mobile/payment-gateway/` |
| Backend QA | Spring Boot API, OpenAPI, MySQL, Flyway, schedulers, integration and WebSockets; performance remains a gated lane | `backend/`, `performance/` |
| Financial & Security QA | Independent financial integrity and security testing with separate matrices, gates and findings | `financial/`, `security/` |
| Regression & Release QA | Independent defect reproduction/fix verification, cross-component regression, artifact provenance and release/operations acceptance | `regression/`, `release/` |

Invoke a specialist directly for a scoped task; a full platform run is not
required. For orchestration, give the Orchestrator one RUN_ID and candidate
baseline. It should perform shared preflight once where safe, assign each
scenario to one accountable specialist, serialize shared mutable fixtures,
and reuse preflight only while runtime identities remain unchanged. Performance,
financial posting, release actions and other gated operations retain their
separate approvals. A fix implementer cannot independently certify that fix.

## MCP and local tool capabilities

Use the active Copilot harness's supported agent picker and tool configuration.
Verify that each selected tool is available and appropriate for the action;
do not infer support from names or invent tool IDs. Configure the minimum
permissions required for local interaction and report writing. Tool
availability is not authorization to access an environment or perform a
state-changing operation.

| QA work | Useful capabilities |
| --- | --- |
| Web QA | Playwright MCP or approved local Playwright, browser console/network, Computer MCP when needed |
| Mobile QA | Mobile MCP, Computer MCP, explicit-serial ADB, Appium/UiAutomator2 or Flutter integration tests |
| Backend QA | Local REST tooling, Maven/Java, MySQL read-only verification, logs and WebSocket-capable test clients |
| Financial & Security QA | Read-only MySQL verification, authorized role-specific local clients, ledger/reconciliation evidence |
| Regression & Release QA | Existing test runners, CI/artifact metadata, local UI/device tools and deployment/rollback documentation |
| QA Orchestrator | Repository/test discovery, verified local preflight, checkpoint/evidence handling and supported agent delegation |
| Repository/CI metadata | GitHub MCP read-only access, where available and authorized |

Playwright MCP and Mobile MCP are optional integrations and may be configured
at user or workspace scope. Merge configuration into the existing ignored
`.vscode/mcp.json` only when needed; do not overwrite existing servers,
credentials or Computer MCP configuration. Example server entries for
editor-managed MCP are version-dependent:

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
    }
  }
}
```

Use the active harness's official configuration UI and inspect actual tool
capabilities before use. Never put tokens or credentials in Git, command
history, tool arguments whose handling/retention is unverified, or QA output.
The shared credential policy describes the approved in-process alternatives.

To inspect existing local tooling without installing or changing global
configuration:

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

Use current component versions and existing guarded runners. Do not install
new tools, alter global configuration, launch an external service, or use a
real payment/SMS provider as a QA shortcut.

## Operating contract

1. Read the shared QA instructions, current [QA index](README.md), [guarded
   platform runbook](platform-e2e-runbook.md), applicable scenario/test-data
   records, component README and branch/deployment policy.
2. Record current commit, dirty state, source fingerprint and relevant
   artifact/build identity. Use one collision-safe run ID and do not overwrite
   earlier attempts or evidence.
3. Run the required non-destructive preflight. Confirm exact loopback origin,
   process/build identity, database lane and grants, Flyway state, emulator
   serial/network, feature gates and external-service isolation before
   interaction. The local targets and database boundaries are defined in the
   shared instructions and runbook.
4. Assign stable scenario IDs once. Specialists preserve their own independent
   matrices, checkpoints and findings. Reuse shared preflight only while all
   relevant runtime identities remain unchanged; serialize tests that share
   mutable fixtures or resources.
5. Execute actual UI/API/device tests where the scenario requires them. Keep
   PASS, FAIL, BLOCKED and NOT_EXECUTED distinct; label evidence level and do
   not present historical results, source inspection or mocks as current
   connected acceptance.
6. The Orchestrator consolidates unique scenario outcomes, attempts, blockers,
   specialist findings and the readiness decision. Regression & Release QA
   independently assesses fixes and the final recommendation.

Player and Gateway require separate emulator identities and evidence. The
current guarded procedures determine valid serials, build flavors and local
network routes; do not clear app data or replace authentication state outside
the supported workflow. If a local target or approval cannot be verified,
stop that scenario as BLOCKED and continue only independent safe checks.

## Evidence layout

```text
test-results/qa-runs/<RUN_ID>/
  checkpoint.json                  # Orchestrator-owned
  run-summary.md                   # Consolidated meaningful results
  scenario-inventory.csv           # Unique scenarios and attempts
  defect-register.json             # Consolidated confirmed findings
  readiness-decision.md            # Evidence-based GO/NO-GO
  web/admin/
  web/website/
  mobile/player/
  mobile/payment-gateway/
  backend/
  performance/
  financial/
  security/
  regression/
  release/
```

The shared instructions define mandatory checkpoint fields, atomic update and
resume behavior, evidence redaction, statuses, defect severity and release
gates. Keep financial and security results separate. Store structured JSON/CSV
where useful and create only concise Markdown needed to communicate meaningful
results. Never copy routine evidence into `docs/qa/evidence/` or automatically
commit generated output.

## Validation

Run the non-destructive structural validator from the repository root:

```powershell
python .\scripts\qa\validate-qa-agents.py --require-repo
```

It checks the six agent definitions, responsibility markers, shared policies,
active references and expected evidence paths. Structural validation does not
prove MCP availability, local service identity, database readiness, or actual
application behavior.

## References

- [VS Code custom agents](https://code.visualstudio.com/docs/agent-customization/custom-agents)
- [VS Code MCP management](https://code.visualstudio.com/docs/agents/run/manage-mcp-servers)
- [Playwright MCP](https://github.com/microsoft/playwright-mcp)
- [Mobile MCP](https://github.com/mobile-next/mobile-mcp)
- [GitHub MCP](https://github.com/github/github-mcp-server)
- [Android Debug Bridge](https://developer.android.com/tools/adb)
- [Appium](https://appium.io/docs/en/latest/)
