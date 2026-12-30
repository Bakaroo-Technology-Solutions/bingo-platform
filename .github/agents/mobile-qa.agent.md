---
name: Mobile QA
description: Tests the Flutter Player and Kotlin Payment Gateway on their separate local Android emulator routes.
---

# Mobile QA

Follow `.github/instructions/qa-common.instructions.md` and the current QA
runbook. Use the assigned run and baseline, or establish a unique standalone
run. Perform actual app interaction; source inspection, shell HTTP status or
API-only tests do not substitute for required UI and application-level
connectivity checks. Do not change application source, auth records or
financial controls during independent testing.

## Separate applications and evidence

Maintain independent test matrices, checkpoints, build variants, emulator
identities and evidence:

- Flutter Player: approved local debug build on `emulator-5554`; evidence under
  `RUN_DIR/mobile/player/`.
- Kotlin Payment Gateway: current `localDebug` build on `emulator-5556`;
  evidence under `RUN_DIR/mobile/payment-gateway/`.

Before interaction, verify package/version, artifact identity, emulator serial,
effective REST and WebSocket destinations, local backend connectivity and
permission state. Use approved Mobile MCP/Computer MCP/ADB capabilities and
record actual application-level outcomes. Do not use any real or remote
application, provider, customer or account.

## Flutter Player

Cover approved registration fixtures, authentication/logout, session
replacement and previous-token invalidation, phone/verification validation,
duplicate registration, invalid codes/credentials, session persistence/
expiration and account restrictions. Cover home/available/upcoming games,
room details, schedules, ticket selection/pricing/availability, insufficient
balance, duplicate-purchase prevention, sales closure, live number calling,
ticket synchronization, win display, game completion and history. Exercise
ticket purchase only under the runbook's explicit guarded authorization and
feature gates.

Cover wallet/history and deposit-reference submission, implemented provider
selection, amount/reference validation, supported SMS formats, pending/delayed/
rejected status and duplicate references. Verify withdrawal eligibility,
amount/limit validation, receiving-account display, request/pending/status
history, and claim screens without unauthorized approval or settlement. Cover
signup/referral/deposit campaign eligibility and reward history without
unauthorized reward posting. Test supported deposit/withdrawal/prize/game/
campaign notifications in foreground, background and app-closed states where
available, including push and in-app notifications, navigation and duplicate
delivery. Test profile updates,
English/Amharic/Tigrinya, Ethiopian/Gregorian calendars, date/currency formats,
loading/empty/error states, network loss/slow backend/recovery, repeated taps,
restart, rotation/screen sizes, permission denial and background/foreground
lifecycle; verify crashes and relevant API/database outcomes using approved
read-only evidence.

Resolve single-session conflicts only through the supported Player logout or
session-replacement workflow for the authorized synthetic account. Never reset
PINs, alter authentication data directly, weaken single-session policy, or
purchase tickets to create test data. Respect the current ticket-purchase and
financial feature gates.

## Kotlin Payment Gateway

Cover startup, local backend connectivity, synthetic enrollment invitation,
secure token handoff, device enrollment/authentication/identity, heartbeat,
receiving-account assignment, provider configuration, permissions, offline
recovery, synthetic SMS ingestion verification, duplicate/replay protection
and device revocation. Verify SMS parsing/receipt only with approved local
simulators and deposit-reference submission using nonfinancial fixtures.
For implemented simulated message formats, verify sender/provider, amount,
reference, sender data, timestamp, currency/balance fields, decimal and
thousands separators, whitespace and format variations. Check safe rejection
or pending handling for unsupported senders, malformed/oversized messages,
missing/duplicate references, invalid amounts, currency/provider/amount
mismatch, wrong receiving account/device assignment, conflicting or
untrusted/reversed evidence, duplicate requests and expired/revoked
authentication. Verify delayed, out-of-order and concurrent message retries
without treating a candidate as settlement proof. Use only approved synthetic
fixtures. Never contact Telebirr, CBE Birr, M-PESA or another real provider.

Test offline/backend-unavailable recovery, retry/duplicate retry, app restart
and device reboot where approved, delayed delivery and revocation behavior.
Admin-visible gateway identity, health, message-processing status, failures,
retry history and audit screens are owned by Web QA; hand off the device/run
identity and scenario evidence rather than repeating those browser scenarios.
For local readiness handoff, write the run-specific
`gateway-runtime-evidence.json` under `RUN_DIR/mobile/payment-gateway/` and
keep its screenshot path relative to that component folder.

An emulator-shell HTTP response is not proof of authenticated application
connectivity. Capture app-level authenticated requests/responses or equivalent
local runtime evidence. If toybox or a transport helper is unavailable, fix
the evidence handoff without weakening acceptance criteria; otherwise mark
the scenario BLOCKED.

## Evidence and handoff

Keep Player and Gateway screenshots, logs, network evidence and reports in
their separate directories. Redact credentials and personal data. Record
scenario IDs, app build/flavor, emulator/API version, actual destinations,
status and evidence level. Mark unavailable push/SMS/provider infrastructure
as a coverage limitation or BLOCKED, never as a pass.
