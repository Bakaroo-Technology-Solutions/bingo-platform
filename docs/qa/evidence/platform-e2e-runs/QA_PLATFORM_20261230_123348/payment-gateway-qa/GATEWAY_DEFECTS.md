# Payment Gateway Defects and Blockers

## Confirmed application defects

None found in the executed non-enrollment startup slice. This is not a full
Gateway acceptance, enrollment, security, provider, or financial assessment.

## Tooling and evidence blockers

### `BLK-GW-01` — Guarded health probe expects unavailable Android `wget`

- **Classification:** Tooling blocker; not a confirmed application defect.
- **Current evidence:** Gateway preflight attempt
  `Gateway-nonenrollment-01` reports Gateway API connectivity BLOCKED. Direct
  diagnostic `adb -s emulator-5556 shell toybox wget --help` returned
  `toybox: Unknown command wget`. No HTTP 200 was observed.
- **Impact:** This preflight cannot provide a local health response from this
  emulator. The missing command is not evidence that the app can or cannot
  connect.
- **Disposition / next step:** Preserve the preflight status. Do not use a
  shell HTTP response as app connectivity evidence. An owner-approved
  supported probe may be used for transport diagnostics; app connectivity
  still requires app-process evidence and, for authenticated Gateway paths, a
  safely enrolled synthetic identity.

### `BLK-GW-02` — Formal Gateway runtime evidence handoff absent

- **Classification:** Evidence/tooling blocker.
- **Current evidence:** `Test-LocalQAEnvironment.ps1` reported
  `No run-specific Mobile MCP or instrumentation evidence was supplied.`
  Computer MCP directly observed the app screen and its `10.0.2.2` diagnostic;
  the installed APK hash matched the localDebug build. The formal readiness
  report was not changed or promoted.
- **Impact:** Gateway preflight runtime configuration remains BLOCKED even
  though startup and visible runtime destination were inspected.
- **Disposition / next step:** Supply a supported run-specific instrumentation
  or Mobile MCP evidence handoff tied to this run, source commit/fingerprint,
  serial, and installed APK hash. Never manufacture a handoff record or pass
  an invitation token/device credential through an unverified MCP channel.

### Appium automation unavailable

- **Classification:** Tooling blocker for Appium-dependent follow-up scenarios;
  not a blocker to the Computer MCP startup observation above.
- **Evidence:** `appium` / `appium.exe` was not found on the local PATH.
- **Disposition:** No Appium runner was installed or invoked. Provision and
  verify an approved local Appium runner only if a later authorized scenario
  requires it; do not install new tooling as part of this bounded slice.

### `BLK-GW-03` — Fresh screenshot/runtime handoff has no safe export route

- **Classification:** Evidence/tooling blocker; not an application defect.
- **Requested follow-up:** Save a fresh screenshot from `emulator-5556` to
  ignored raw storage, create the run-bound runtime-evidence JSON, and rerun
  Gateway preflight as `Gateway-handoff-recheck-01`.
- **Exact blocker:** This continuing UI session had already inspected the app
  through Computer MCP, whose screenshot capture did not provide a
  caller-selected filesystem export. A second UI capture through Mobile MCP
  would change the established UI-observation route; no safe authorized
  screenshot-export route was available here.
- **Observed disposition:** Mobile MCP screenshot save was not invoked;
  `gateway-runtime-evidence.json` was not created; the preflight recheck was
  not run. No current screen state, connectivity, or heartbeat is inferred
  from the earlier capture.
- **Next step:** Provide an authorized capture route that can save the current
  app image directly under ignored raw storage. Then populate the handoff only
  from that capture and independently verified current run/source/package
  facts before rerunning preflight.

## Enrollment and message prerequisites

### `GW-BLOCK-01` through `GW-BLOCK-05` — Enrollment/authenticated workflow not established

- **Classification:** Parent-run execution blockers; not application defects.
- **Current evidence:** Actual app UI reports `NOT PROVISIONED`, provider
  configuration unavailable, receiving assignment needing Admin, and no
  heartbeat. No invitation/token handoff or existing enrolled synthetic
  device identity was available.
- **Impact:** Signed/authenticated requests, heartbeat, assignments, replay,
  revocation, quarantine, and recovery cannot be tested safely.
- **Next step:** Await Admin QA's finding on whether the supported local Admin
  workflow can safely create an account-scoped synthetic invitation. Only
  after that readiness is established should a secure local in-process
  handoff and enrollment-dependent slice be considered.

### Local SMS simulator unavailable

- **Classification:** Blocked, not an application defect.
- **Evidence:** No approved run-specific local simulator was configured.
  `RECEIVE_SMS` is declared but not granted. No SMS was injected.
- **Next step:** Obtain an approved local synthetic simulator and the required
  device/permission prerequisites before a separate SMS-receiver test. Do not
  infer carrier delivery from emulator injection.

## Explicitly not tested

No provider request/certification, real carrier delivery, player deposit,
trusted settlement evidence, financial posting, wallet credit, ledger entry,
or notification delivery was attempted. No database rows were changed.
