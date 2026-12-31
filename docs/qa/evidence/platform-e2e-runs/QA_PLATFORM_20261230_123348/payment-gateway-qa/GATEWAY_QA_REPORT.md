# Payment Gateway QA — Non-enrollment Startup / Connectivity Slice

## Result

**Scoped outcome: startup and local-build identity verified; authenticated
Gateway connectivity BLOCKED.** The installed localDebug app started on the
explicit `emulator-5556` device and displayed its Local environment and
`10.0.2.2` runtime diagnostic. The installed base APK SHA-256 matched the
repository's localDebug APK. The app is **NOT PROVISIONED**, has no provider
configuration or receiving assignment, and reports no heartbeat. No
authenticated Gateway request was made.

The mandatory Gateway preflight remains **BLOCKED**. It verified the current
backend and `bingo_qa_test` infrastructure as READY, but its health probe
could not run because Android toybox has no `wget`, and it had no supported
run-specific Mobile MCP/instrumentation evidence handoff. No HTTP 200 or
emulator-shell request is claimed as application connectivity.

## Run and source identity

- Parent run: `QA_PLATFORM_20261230_123348`
- Specialist attempt: `Gateway-nonenrollment-01`
- Source commit: `e58d792cdad724f8dc8723b3d6c58360ae14073d`
- Source fingerprint: `2B5219C38B50F480480F911639E204E01F1A18777C5F303A5058D8740172AE0C`
- Gateway source fingerprint: `E3573F0BC2B771DB244038CA2CF3CB0680417ABF8B8048495D5D51374F23AD71`
- Backend source fingerprint: `82ECAA2B3139627E13CD0090F2083DCFA582A61C9693EDC8A19DFE4A05B40F3D`
- Backend preflight identity: local `android-test` on
  `127.0.0.1:8080`; local MySQL `127.0.0.1:3306/bingo_qa_test`, Flyway V172.
  The guarded read-only identity/grant/checksum verification passed. No
  database write or migration was performed by this slice.
- Selected Gateway device: `emulator-5556` (Galaxy A17, Android 15)
- Installed package: `com.bakaroo.bingogateway.local`, version `0.1.0-local`,
  version code 1, debuggable, target SDK 36
- Installed APK SHA-256:
  `87102347DDF61C3240178D6271A8588B339FB4CD24FE44D03749F24BA0357D3F`
- Repository localDebug APK SHA-256: same value; installed and local build
  hashes matched.
- Backend artifact SHA-256: `C47E1D0A9CD4F0E9C1D22A00DFD7DD32760B972F52475D9186080BECCF297D69`
- Gateway source subtree had no tracked changes. No application source or QA
  policy was edited.

## Executed cases

| Case ID | Status | Evidence and result |
|---|---|---|
| `GW-LOCAL-STARTUP-01` | **PASS** | Computer MCP inspected the actual app UI on the selected emulator. It showed `Environment: Local`, `Registration: NOT PROVISIONED`, provider configuration unavailable, receiving assignment needing Admin, zero events/queue, and no prior heartbeat. See `redacted-evidence/gateway-startup-observation.md`; the live image was returned in the MCP tool result but could not be exported to a local screenshot path. |
| `GW-LOCAL-RUNTIME-DEST-01` | **PASS** | The app's own startup diagnostic displayed `10.0.2.2`; installed package identity/version and SHA-256 matched the current localDebug APK artifact. This is runtime destination evidence only, not connectivity evidence. The separate formal preflight configuration result remains BLOCKED because its required run-specific evidence handoff was absent. |
| `GW-SMS-PERM-01` | **PASS** | The UI displayed SMS permission as not granted; `dumpsys package` independently reported `android.permission.RECEIVE_SMS: granted=false`. No permission was granted or changed. |
| `GW-LOCAL-PREFLIGHT-01` | **BLOCKED** | Ran `Test-LocalQAEnvironment.ps1` for scope `Gateway`, serial `emulator-5556`, attempt `Gateway-nonenrollment-01`. Gateway scope was BLOCKED: no run-specific accepted runtime-evidence handoff; toybox reported `Unknown command wget`. Full result is under `preflight-gateway-01/`. |
| `GW-LOCAL-HTTP-01` | **BLOCKED** | No standalone emulator-shell HTTP request was used as a substitute for app connectivity. The mandatory preflight's probe could not run (`toybox wget` absent); no successful health response is claimed. |
| `GW-APP-CONNECTIVITY-01` | **BLOCKED** | The Gateway is NOT PROVISIONED and there is no verified enrolled synthetic device identity. No credentials were submitted and no app-authenticated API request, heartbeat, or sync was attempted. |
| `REMED-GATEWAY-ENROLL-01` | **BLOCKED** | No invitation or token was created. Await Admin QA's determination that the supported local workflow can safely create an account-scoped synthetic invitation and provide readiness for an in-process secure handoff. |
| `GW-SMS-SIM-01` | **BLOCKED** | No approved run-specific local SMS simulator was available. No SMS was injected, and this slice did not test carrier delivery or provider message parsing. |

Unique cases in this slice, including the follow-up handoff attempt: **9** — 3 PASS, 6 BLOCKED. Evidence levels:
**REAL_UI_STARTUP** for actual app display; **runtime artifact identity** for
package/hash; no CONNECTED_API or financial evidence.

## Probe diagnosis and connectivity boundary

The mandatory preflight invokes `toybox wget` on the selected emulator. A
read-only diagnostic returned `toybox: Unknown command wget (see "toybox
--help")`. The unsupported `toybox --list` option was also unavailable. No
HTTP 200 was observed. The installed app's `Connection: Online` label reflects
device/network state and is not interpreted as backend reachability.

Because no device is enrolled, an app-authenticated connectivity test is
intentionally not attempted. The next valid app-level connectivity evidence
must come only after Admin QA reports a safe supported invitation workflow,
the approved local handoff is available, and a synthetic device identity is
already enrolled. Do not send an invitation token, device credential, or key
through MCP arguments; use a verified local in-process secure handoff.

## Safety and scope

- Only `emulator-5556` was used for Gateway package and permission inspection;
  no other emulator was interacted with.
- No alternate Gateway flavor was launched, installed, or tested.
- No app data was cleared; no app was uninstalled; enrollment, permission,
  configuration, and device state were not changed.
- No invitation, token, device credential, signing key, provider request,
  payment message, or SMS was created or submitted.
- No external provider/carrier traffic, financial operation, wallet credit,
  ledger mutation, database write, schema operation, or service lifecycle
  change occurred.
- **External provider certification and carrier SMS delivery are not tested
  or claimed.**

## Evidence paths

- Preflight: `preflight-gateway-01/readiness.json`
- Preflight summary: `preflight-gateway-01/remediation-report.md`
- Redacted UI transcription: `redacted-evidence/gateway-startup-observation.md`
- Installed APK retained under ignored raw storage for hash verification:
  `test-results/qa-runs/QA_PLATFORM_20261230_123348/payment-gateway-qa/runtime-artifact/installed-base.apk`
- No raw screenshot was exported by Computer MCP; the visual capture is in its
  tool result. No emulator logcat/backend log containing unneeded data was
  retained.
- Appium CLI was not found on the local PATH. No Appium-dependent test was
  attempted; Computer MCP was sufficient for this bounded actual-UI
  observation. The REST client was not used because the device was
  unprovisioned and an authenticated app request was not authorized by the
  prerequisite state. Admin browser automation was not used because Admin QA
  owns concurrent UI work.

## Next action

Stop this slice. Await Admin QA's supported-workflow readiness. If Admin QA
confirms a safe, approved synthetic invitation process, coordinate a local
in-process secure handoff and then verify signed/authenticated app requests
on `emulator-5556`. If that workflow cannot safely create the invitation,
keep enrollment, heartbeat and authenticated connectivity BLOCKED. Keep SMS,
providers, and financial posting out of scope unless separately authorized.

## Follow-up evidence-handoff attempt

At 2026-12-30 12:58 local time, the requested Mobile MCP screenshot handoff
could not be safely performed in this continuing UI session: the app UI had
already been observed through Computer MCP, and no authorized file-export
route was available through that capture path. Mobile MCP was not used as a
second UI observation channel. Consequently,
`test-results/qa-runs/QA_PLATFORM_20261230_123348/gateway-runtime-evidence.json`
was **not** created, and `Gateway-handoff-recheck-01` did **not** rerun the
Gateway preflight. The prior preflight remains unchanged and BLOCKED. No app
state was changed and no new connectivity result is claimed.
