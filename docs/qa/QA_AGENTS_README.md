# Sunset Bingo QA agents

The four maintained GitHub Copilot QA agents are defined under
`.github/agents/`. Common execution rules are authoritative in
`.github/instructions/qa-common.instructions.md`; the current QA index,
scenario matrices, test-data registry, guarded runbook and branch policy remain
the sources of operational truth. This guide defines ownership and handoffs.
Routine output stays under the Git-ignored
`test-results/qa-runs/<RUN_ID>/`; historical evidence is not rewritten or
treated as current certification.

## Agent architecture and responsibilities

| Agent definition | Ownership | Evidence lanes |
| --- | --- | --- |
| `qa-orchestrator.agent.md` — QA Orchestrator | Environment readiness, common source/artifact baseline, master plan, scenario allocation/dependencies, checkpoints, specialist coordination, consolidated defects and unique coverage, final recommendation | Run root |
| `application-qa.agent.md` — Application QA | React Admin, public Website, Flutter Player and Kotlin Payment Gateway; actual browser/device interaction and component regression | `web/admin/`, `web/website/`, `mobile/player/`, `mobile/payment-gateway/` |
| `backend-integration-qa.agent.md` — Backend & Integration QA | REST/OpenAPI, Spring Boot, MySQL, Flyway, WebSockets, scheduled jobs, integration/concurrency, backend regression, and separately gated performance/scalability/resilience | `backend/`, `performance/` |
| `financial-security-assurance-qa.agent.md` — Financial, Security & Assurance QA | Distinct financial integrity, security/authorization, independent critical-defect regression, and release assurance lanes | `financial/`, `security/`, `regression/`, `release/` |

Agents can execute independently for a scoped request; a complete platform
cycle is not required. The Orchestrator may reuse a common preflight only while
process, source/artifact, database, build, browser/emulator and network
identities remain unchanged. Component lanes are not presumed concurrency-safe:
serialize shared browsers, emulators, fixtures, identities, wallets, games,
database rows and service capacity. Parallelize only after independence is
proved.

The Financial, Security & Assurance QA agent can block release acceptance.
The Orchestrator cannot override failed or unverified mandatory gates. A fix
implementer cannot independently certify that fix; critical financial/security
fixes require a distinct execution context or independent reviewer.

## Tools and automation capabilities

| Lane | Tools and capabilities to discover in the active harness |
| --- | --- |
| Orchestration | Repository/Git inspection, guarded PowerShell preflight and runners, checkpoint/evidence handling, supported Copilot agent handoff |
| Application | Playwright MCP/local Playwright, browser console/network and screenshots; Computer MCP; Mobile MCP; explicit-serial ADB; Android emulator/logcat; Appium/UiAutomator2; Flutter integration tests; Kotlin/Android instrumentation |
| Backend & Integration | Maven/Java, REST clients, OpenAPI comparison, read-only MySQL verification, application logs, scheduler controls, WebSocket-capable test clients, existing integration tests; approved local load/resilience harness only |
| Financial/Security/Assurance | Approved role-specific UI/API/device runners, read-only MySQL and reconciliation, existing regression suites, source/artifact fingerprints and hashes, read-only CI/branch metadata, release/rollback/physical-device evidence |

Tool names do not prove availability, connectivity, safe credential retention
or authorization. Discover actual capabilities before use; do not invent tool
IDs. Keep credentials out of unverified MCP arguments and use the approved
in-process local runners. Do not reserve or use remote cloud devices for local
QA. Do not contact an external payment, SMS, push, email or provider service.

If configuring editor-managed MCP, merge only needed servers into the existing
ignored `.vscode/mcp.json`; do not overwrite existing configuration, credentials
or Computer MCP entries. The example is version-dependent:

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

Use the active Copilot harness's supported agent picker and tool configuration;
do not grant unrestricted automatic approval. A handoff is complete only
after an actual execution result and evidence return. If agent invocation or
required tools are unavailable, record that limitation and use a precise
sequential handoff without claiming delegated execution.

## Stable scenario ownership

The following table maps every ID in the maintained platform E2E scenario
matrix to one primary owner. Supporting evidence from another lane is
coordinated by that owner and is not counted as another scenario.

| Scenario ID | Primary owner |
| --- | --- |
| AUTH-01 | Application QA |
| AUTH-02 | Application QA |
| AUTH-04 | Application QA |
| AUTH-05 | Application QA |
| AUTHZ-01 | Financial, Security & Assurance QA |
| GAME-01 | Application QA |
| GAME-02 | Application QA |
| GAME-03 | Application QA |
| GAME-04 | Financial, Security & Assurance QA |
| GAME-05 | Application QA |
| GAME-06 | Financial, Security & Assurance QA |
| GAME-07 | Application QA |
| FIN-01 | Financial, Security & Assurance QA |
| FIN-03 | Financial, Security & Assurance QA |
| FIN-05 | Financial, Security & Assurance QA |
| OPS-02 | Application QA |
| OPS-03 | Application QA |
| OPS-04 | Financial, Security & Assurance QA |
| OPS-05 | Financial, Security & Assurance QA |
| DASH-01 | Application QA |
| L10N-01 | Application QA |
| L10N-02 | Application QA |
| RES-01 | Application QA |
| CONC-01 | Backend & Integration QA |
| XAPP-02 | Application QA |
| XAPP-03 | Application QA |
| PERF-01 | Application QA |

Application QA owns execution and evidence for the maintained Gateway/device
checklist. The checklist requires an explicitly approved MDM-enrolled company
handset; emulator execution cannot satisfy physical-device acceptance.
Financial, Security & Assurance QA independently reviews the privacy,
financial-posting and release-assurance cases noted below. These ownership
annotations do not change the historical statuses in either source matrix.

| Scenario ID | Primary owner | Independent assurance |
| --- | --- | --- |
| DEV-01 | Application QA | Release evidence review |
| DEV-02 | Application QA | Release evidence review |
| DEV-03 | Application QA | — |
| DEV-04 | Application QA | — |
| DEV-05 | Application QA | — |
| DEV-06 | Application QA | — |
| DEV-07 | Application QA | — |
| DEV-08 | Application QA | — |
| DEV-09 | Financial, Security & Assurance QA | Security/privacy review |
| DEV-10 | Application QA | — |
| DEV-11 | Application QA | — |
| DEV-12 | Application QA | — |
| DEV-13 | Application QA | — |
| DEV-14 | Application QA | — |
| DEV-15 | Application QA | — |
| DEV-16 | Application QA | — |
| DEV-17 | Application QA | — |
| DEV-18 | Application QA | — |
| DEV-19 | Application QA | — |
| DEV-20 | Application QA | — |
| DEV-21 | Application QA | — |
| DEV-22 | Application QA | — |
| DEV-23 | Application QA | — |
| DEV-24 | Financial, Security & Assurance QA | Financial integrity gate |
| DEV-25 | Application QA | Release evidence review |

Stable scenario IDs in other component test suites and incoming defect
registers remain valid. Assign an existing ID to its accountable lane before
execution; add a new ID only when the current matrices do not cover the
requirement, and update the applicable maintained owner map without modifying
historical run evidence.

## Operating and handoff contract

1. Read the shared QA instructions, current [QA index](README.md), [guarded
   platform runbook](platform-e2e-runbook.md), scenario/test-data records,
   component README and branch/deployment policy.
2. The Orchestrator captures one collision-safe run ID, source commit/dirty
   state, source fingerprint and relevant artifact identities. Never resume
   against a changed baseline or overwrite an earlier attempt.
3. Perform the required non-destructive preflight. Confirm exact loopback
   targets, process/build identity, database lane/grants/Flyway, scheduler and
   notification isolation, credentials, device serials and network destinations.
4. Assign each scenario once, with dependencies and one primary owner.
   Application and backend owners perform routine component regression.
   Financial/Security/Assurance owns independent verification of critical
   financial/security defects and independent release certification.
5. Execute actual UI/API/device tests where required. Preserve PASS, FAIL,
   BLOCKED and NOT_EXECUTED distinctions and evidence levels. Do not turn
   mocks, source inspection or historical results into connected acceptance.
6. Specialists checkpoint their own lanes; the Orchestrator alone writes the
   consolidated run-level summary, scenario inventory, defect register and
   recommendation. The final recommendation preserves every mandatory
   assurance gate.

Performance/load tests are a separate approved local lane. Financial posting,
provider settlement, database migration/reset/repair, fault injection,
physical-device acceptance and release operations require their specific
prerequisites/approvals. If a target, tool, fixture or authorization is
unavailable, mark the affected scenario BLOCKED and continue only independent
safe work.

## Evidence layout

```text
test-results/qa-runs/<RUN_ID>/
  checkpoint.json                  # Orchestrator-owned
  run-summary.md                   # Concise consolidated results
  scenario-inventory.csv           # Unique scenarios, attempts and owners
  defect-register.json             # Consolidated findings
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

Keep component/lane-specific matrices, checkpoints and necessary evidence in
their established subdirectories. Gateway preflight evidence remains
`mobile/payment-gateway/gateway-runtime-evidence.json`, with screenshot paths
relative to that folder. Prefer structured JSON/CSV for case results and
generate concise Markdown only for meaningful communication. Never write
routine output under `docs/qa/evidence/` or automatically commit generated
evidence.

## Validate configuration

Run the non-destructive structural validator from the repository root:

```powershell
python .\scripts\qa\validate-qa-agents.py --require-repo
```

Structural validation proves file/frontmatter/ownership/path/link invariants;
it does not prove connected MCP tools, local service identity, database
readiness or actual application behavior.

## References

- [VS Code custom agents](https://code.visualstudio.com/docs/agent-customization/custom-agents)
- [VS Code MCP management](https://code.visualstudio.com/docs/agents/run/manage-mcp-servers)
- [Playwright MCP](https://github.com/microsoft/playwright-mcp)
- [Mobile MCP](https://github.com/mobile-next/mobile-mcp)
- [GitHub MCP](https://github.com/github/github-mcp-server)
- [Android Debug Bridge](https://developer.android.com/tools/adb)
- [Appium](https://appium.io/docs/en/latest/)
