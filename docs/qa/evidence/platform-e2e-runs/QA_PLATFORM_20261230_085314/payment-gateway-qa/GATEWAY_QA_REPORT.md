# Payment Gateway QA Report

- Parent run: `QA_PLATFORM_20261230_085314`
- Specialist attempt: `gateway-local-preflight-20261230-0929`
- Report generated: `2026-12-30 09:41:12 -05:00`
- Source commit: `5aff9836d25baf86acba3db2dd2fdfa7f50aec5`
- Parent source fingerprint: `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`
- Gateway source fingerprint: `E36B56174CB7B3529FCD77F699FA0D3C21880F32CCF24387CF77FE8525A0E4E5`
- Environment: local `android-test` backend on `127.0.0.1:8080`, schema `bingo_qa_test`, Flyway V172; emulator serial `emulator-5556` (Mobile MCP device `Galaxy_A17`, Android 15/API 35).
- Gateway artifact: `localDebug`, package `com.bakaroo.bingogateway.local`, version `0.1.0-local`, installed APK SHA-256 `87102347ddf61c3240178d6271a8588b339fb4cd24fe44d03749f24ba0357d3f`.
- Status: **BLOCKED** for Gateway enrollment/authenticated operations; 4 PASS and 14 BLOCKED unique cases. No product defect was confirmed.

## Safety and execution summary

Only the pre-existing localDebug app and the verified local backend were inspected. The app was already foreground on emulator-5556; this attempt did not launch, install, clear, uninstall, or stop it. No enrollment invitation/token was created or handled. No Admin login, Gateway-authenticated request, SMS injection, external provider/carrier contact, deposit, wallet, ledger, or other financial mutation was performed. No backend lifecycle action was taken; shared backend PID 27048 was not started, stopped, or restarted. No persistent process was started by this specialist attempt.

The worktree was dirty at the supplied commit, including existing edits in QA scripts/policies and unrelated website files. The parent manifest matches the supplied commit and parent source fingerprint; results apply to the checked-out tree, not a pristine commit.

## Fresh formal preflight

Fresh `Test-LocalQAEnvironment.ps1` evidence is at `attempts/gateway-local-preflight-20261230-0929/readiness.json` and its remediation report. Requested scope `Gateway` is **BLOCKED**. The preflight verified the local build/package, responsive explicit emulator, guarded backend identity and V172 read-only database readiness. At that preflight timestamp, Gateway runtime evidence was not yet supplied and the formal Gateway API probe using emulator `toybox wget` failed. It separately blocked SMS simulation and external provider simulation; financial posting approval is absent. The formal result is preserved unchanged and is not promoted by the fallback below.

## Emulator and local probe evidence

Mobile MCP accessibility observation on the existing foreground app showed: `Environment: Local`; diagnostics host `10.0.2.2`; registration `NOT PROVISIONED`; SMS permission `Not granted`; provider configuration `Unavailable`; receiving assignment `Needs Admin`; candidates/review/delivered and queue counts zero; last sync/event delivery/heartbeat `Never`. The app displayed `Connection: Online`, which is not treated as proof of backend/API authentication. No signed device identity or heartbeat was present. A Mobile MCP screenshot was saved; its content area rendered black, so the text accessibility hierarchy is the readable UI evidence. The run-scoped runtime evidence JSON is in ignored raw storage and carries this observation, current source/artifact identity, serial, and screenshot path; it was created after the formal preflight and was not re-consumed by another preflight.

The formal preflight health probe remains **BLOCKED** (toybox wget). As a separate fallback only, a loopback-only `GET /actuator/health` from `emulator-5556` to `10.0.2.2:8080` using Android `toybox nc` returned HTTP 200 with backend `UP` and database `UP`. An initial fallback command formatting attempt returned HTTP 400; the corrected request returned HTTP 200. This is local API reachability evidence only, not Gateway authentication, enrollment, or heartbeat, and it does not replace or rewrite the formal preflight result.

## Provider, Admin, enrollment and assignment gates

Static catalog inspection and the read-only local V172 snapshot show only Telebirr as an implemented provider. CBE Birr and M-Pesa are registered names but have no integrated adapters; they are not reported as integrated. The local DB has one enabled Telebirr settings row (ETB, Africa/Addis_Ababa, parser `telebirr-incoming-template-v3`, configuration version 3) and its authorized sender list includes `127`. No external provider or carrier was contacted.

The read-only snapshot found zero Gateway-assignment-enabled receiving accounts, zero devices, zero assignment-history rows, zero invitations, and zero Gateway events. Therefore no synthetic/local receiving assignment or assignment version could be authorized. The active Admin identity from the approved ignored local account file did not have `GATEWAY_DEVICE_ENROLL` in its effective staff-role mapping. No invitation was created. A safe local in-process token handoff runner was not available, and MCP argument retention for a token was not verified; no token value was requested or exposed.

A read-only Admin throttle check found the bucket attempt-count field as zero, but the local result extraction did not retain the remaining lockout/window fields. Therefore the exact current lockout state is **unverified**. No Admin login was attempted: the preflight found no local listener at `127.0.0.1:5174`, and the account permission gate already prevents invitation creation. No invalid or throttled login was retried.

## Coverage and reconciliation

The emulator inspection, Mobile MCP UI state, and separate local health fallback were executed. SMS parsing/receiver, provider-specific synthetic formats, enrollment/revocation, signed request identity, replay rejection, receiving-account/SIM version authorization, quarantine, offline recovery, and Admin history/audit were not executed because the required safe fixtures, permission, token handoff, or SMS simulator were unavailable or prohibited. The UI shows the SMS permission is not granted; no permission prompt was accepted or altered.

The read-only pre-action snapshot is retained in this report: provider settings 1; assignment-enabled receiving accounts 0; devices 0; assignment rows 0; invitations 0; gateway events 0. A post-action database snapshot was not taken after the user bounded the remaining work. No Gateway/financial state-changing operation occurred, but the requested before/after database reconciliation is therefore **BLOCKED**, not claimed as a verified invariant. The shared backend identity records financial posting/simulation disabled; this specialist performed no financial request. No balance, wallet credit, ledger, or notification outcome is claimed.

## Result

This attempt confirms local emulator/build identity and a separate local HTTP health fallback, but does not establish a provisioned, authenticated, assigned, SMS-capable Gateway. It is not provider/carrier certification and is not operational acceptance. Gateway acceptance remains **BLOCKED** pending safe Admin enrollment permission, an approved synthetic receiving account/assignment, a safe token handoff runner, permitted SMS simulator/permissions, and complete current-state reconciliation.
