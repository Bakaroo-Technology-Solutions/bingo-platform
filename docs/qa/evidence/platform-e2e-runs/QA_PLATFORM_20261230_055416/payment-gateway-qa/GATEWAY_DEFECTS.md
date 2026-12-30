# Payment Gateway Defects and Blockers

## Confirmed application defects

None found in this bounded build, startup, and local health-connectivity
check. This is not a full application acceptance or security assessment.

## Tooling / evidence blockers

### BLK-GW-01 — Guarded health probe expects unavailable Android `wget`

- **Classification:** Tooling blocker; not an application defect.
- **Affected check:** `Test-LocalQAEnvironment.ps1 -RequestedScope Gateway`
  / Gateway API connectivity.
- **Sanitized evidence:** Explicit-device command
  `adb -s emulator-5556 shell toybox wget ...` returned:
  `toybox: Unknown command wget (see "toybox --help")`.
- **Impact:** The script reports API connectivity `BLOCKED` even though a
  separate read-only raw HTTP GET from the same emulator to
  `http://10.0.2.2:8080/actuator/health` returned HTTP 200 with health `UP`
  and DB `UP`.
- **Disposition:** Preserve the preflight status; do not edit the QA script
  or global environment as part of this test. The requested emulator-to-local
  backend connectivity is independently verified. Consider an owner-reviewed
  supported Android HTTP-probe implementation for future preflight runs.

### BLK-GW-02 — Formal preflight runtime evidence handoff absent

- **Classification:** Evidence/tooling blocker.
- **Affected check:** Gateway runtime configuration.
- **Sanitized evidence:** Preflight reports:
  `No run-specific Mobile MCP or instrumentation evidence was supplied.`
  The current run's actual Mobile MCP launch and redacted startup screenshot
  are retained under this module folder, but the readiness invocation did not
  consume them as a run-specific input.
- **Impact:** The fresh readiness report leaves that formal component
  `BLOCKED`; the actual app UI showed `Environment: Local` and diagnostic host
  `10.0.2.2`, and the built APK manifest/package identity is localDebug.
- **Disposition:** Keep the preflight result unchanged. No source, policy, or
  readiness evidence was edited to force a pass.

## Unexecuted / separately gated scenarios

- **Local SMS simulation:** `BLOCKED` — no approved run-specific simulator
  was configured; no SMS was injected or permission granted.
- **Enrollment and authenticated heartbeat:** Not exercised. The app remains
  unprovisioned and shows that Admin assignment/provider setup is required.
- **Provider integration/certification:** Not tested; no provider, carrier,
  or remote application endpoint was contacted.
- **Financial posting:** Not attempted; no payment, deposit, wallet credit,
  journal entry, or financial database mutation was performed.
