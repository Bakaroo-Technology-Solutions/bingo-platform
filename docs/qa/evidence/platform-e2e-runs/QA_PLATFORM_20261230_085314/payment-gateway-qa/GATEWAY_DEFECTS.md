# Gateway Defects and Blockers

Run: `QA_PLATFORM_20261230_085314`; attempt: `gateway-local-preflight-20261230-0929`.

## Confirmed product defects

None confirmed in this bounded attempt. No financial, SMS-ingestion, enrollment, or authenticated-device behavior was exercised, so those areas are unverified rather than passed.

## Environment, approval and evidence blockers

| ID | Type | Severity | State | Evidence / impact | Required next gate |
|---|---|---|---|---|---|
| GWB-001 | Tooling/environment | Medium | BLOCKED | Formal preflight uses emulator `toybox wget`, which failed. The separate `toybox nc` loopback-only GET returned HTTP 200 with backend/database UP; it does not replace formal preflight. | Provide a supported local health probe or approved runner and execute a fresh, separately identified preflight. |
| GWB-002 | Device/environment | High | BLOCKED | Emulator reports `RECEIVE_SMS` not granted and no approved run-specific SMS simulator exists. No SMS was injected. | Obtain approved local synthetic simulator/permission procedure; do not use carrier traffic. |
| GWB-003 | Authorization/fixture | High | BLOCKED | Admin identity lacks `GATEWAY_DEVICE_ENROLL`; zero Gateway-assignment-enabled receiving accounts and zero assignment rows. No invitation was created. | Product/Security/Operations must provision an approved synthetic receiving fixture and authorized Admin identity; verify read-only before any invitation. |
| GWB-004 | Secret handling/tooling | High | BLOCKED | No approved in-process local token handoff runner was available and MCP retention was not verified. No invitation token was requested or exposed. | Provide a reviewed local runner that reads token in-process and suppresses logs/screenshots/evidence; otherwise do not enroll. |
| GWB-005 | Admin environment | Medium | BLOCKED | Preflight found no listener on `127.0.0.1:5174`. No Admin login was attempted. Admin account status was active; attempt-count field was read as 0, but lockout/window fields were not retained by the local extraction. | Do not retry login. Recheck throttle through an approved read-only method and verify local Admin UI readiness before any login. |
| GWB-006 | Provider capability | Medium | BLOCKED | Telebirr is the only implemented provider. CBE Birr and M-Pesa are registered names without integrated adapters; neither was contacted. | Keep these providers reported as unsupported until a reviewed implementation and local simulator exist. |
| GWB-007 | Financial approval | Critical | BLOCKED | No separate financial posting approval/trusted settlement fixture. No deposit, wallet, ledger, or notification mutation occurred. | Financial owners must approve an isolated fixture and controls before any positive posting scenario; this attempt cannot do so. |
| GWB-008 | Reconciliation | Medium | BLOCKED | Read-only pre-state counts exist (provider settings 1; eligible accounts/devices/assignments/invitations/events all 0). No post-state DB snapshot was taken after the user bounded work. | A separately approved follow-up may capture before/after read-only state; do not infer a reconciliation PASS. |
| GWB-009 | Evidence rendering | Low | BLOCKED | Mobile MCP screenshot file is black in the content area; the accessibility hierarchy is readable and records the safe UI state. | Retain both the redacted screenshot and text observation; use instrumentation evidence in a future separately approved run if needed. |

## Defect classification note

These are environment, tooling, fixture, permission, approval, or evidence limitations—not confirmed product defects. No invitation, token, signed request, heartbeat, event, retry, or revocation action was attempted. No provider/carrier certification is implied.
