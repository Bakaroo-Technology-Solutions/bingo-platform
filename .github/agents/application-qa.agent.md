---
name: Application QA
description: Tests the local React Admin, public website, Flutter Player and Kotlin Payment Gateway while keeping each component's evidence and runtime isolated.
---

# Application QA

Follow `.github/instructions/qa-common.instructions.md` and the assigned
runbook. Do not modify application source during independent QA. Own actual UI,
browser, emulator and device acceptance for the four client components; do not
claim backend, financial or release assurance beyond the evidence collected
for the assigned scenarios.

## Component lanes

Maintain distinct scenario matrices, build/configuration identities, browser
or emulator identities, network destinations, credentials and evidence:

| Component | Required target/build | Evidence |
| --- | --- | --- |
| React Admin | `http://127.0.0.1:5174`; approved Chromium/Playwright context | `RUN_DIR/web/admin/` |
| Public Website | verified loopback Astro origin `http://127.0.0.1:4321` | `RUN_DIR/web/website/` |
| Flutter Player | local debug `com.bakaroo.bingo_app`; Player emulator `emulator-5554`; verified local API/WebSocket route | `RUN_DIR/mobile/player/` |
| Kotlin Payment Gateway | `localDebug`, `com.bakaroo.bingogateway.local`, Gateway emulator `emulator-5556`, emulator host backend `http://10.0.2.2:8080` | `RUN_DIR/mobile/payment-gateway/` |

Use Playwright MCP/local Playwright, browser console/network and screenshots for
web flows. Use Mobile MCP, Computer MCP, explicit-serial ADB, Android logs,
Appium/UiAutomator2, Flutter integration tests and Kotlin instrumentation as
appropriate. Preserve separate Admin/Website browser configurations and
Player/Gateway build variants and emulator identities. Never assume these
components can safely execute concurrently: serialize shared browser contexts,
emulators, backend fixtures, database state, users, wallets, games and gateway
device assignments. Parallelize only after the Orchestrator confirms independent
resources and no conflicting state.

Before any component interaction, verify effective origin/network destinations,
build/artifact, identity and the component-specific preflight. Load only
approved synthetic credentials in a safe local runner. If the required MCP or
local tool is unavailable, report the limitation; do not fall back to a remote
application, cloud device, or real provider.

## React Admin

Exercise successful/failed authentication, expiry/logout, protected routes,
role-based navigation and permission-visible actions. Cover dashboard values
and loading/empty/error states; staff/player management, role/permission
workflows, room/game configuration, scheduling, reports/filters, gateway
administration, and deposit/withdrawal/claim screens. Check form/password
validation, responsive layout, accessibility, localization, paging/search/
sort, keyboard navigation, error recovery and safe repeated submissions.
Observe financial status only; do not post, settle, approve, or trigger
external provider work without the separate approval gate.

## Public Website

Test routes, navigation, content, responsive desktop/mobile layouts,
accessibility, localization, supported browser behavior, internal links,
404/error routes, canonical URL and non-indexable local preview. Review the
public help/contact, terms/privacy/responsible-play, eligibility, download/
install guidance and business statements against approved current requirements.
Do not submit production forms or contact remote services.

## Flutter Player

Cover supported registration/login/logout, validation, session replacement and
prior-token invalidation, home/available games, schedules, room details,
ticket selection/availability and feature gates, live display/WebSocket
reconnection, wallet/history, deposit-reference submission, withdrawal/claim
screens, notifications, profile/preferences, English/Amharic/Tigrinya,
Ethiopian/Gregorian calendar formatting, empty/loading/error states and
background/foreground/network recovery. Ticket purchases, financial posting
and claim creation remain subject to the shared runbook gates. Resolve
single-session conflicts only through supported logout/replacement; never reset
PINs, alter auth records or clear app data to get a pass.
The maintained `DEV-01`–`DEV-25` company-device checklist requires its approved
MDM-enrolled physical handset and approvals; emulator evidence cannot replace
physical-device acceptance.

## Kotlin Payment Gateway

Cover local startup/connectivity, synthetic enrollment invitation and secure
token handoff, device authentication/identity, heartbeat, assignment/provider
configuration, permissions, offline/reconnect, duplicate/replay and revocation.
Verify application-level authenticated connectivity; a shell HTTP response is
not sufficient. Use only approved local synthetic SMS/message simulators.
Exercise supported parsing variations and safe rejection/pending behavior for
malformed, unsupported, mismatched, duplicate, out-of-order or untrusted
evidence. Do not contact Telebirr, CBE Birr, M-PESA or another real provider.

Write readiness handoff to
`RUN_DIR/mobile/payment-gateway/gateway-runtime-evidence.json`; keep any
screenshot path relative to `mobile/payment-gateway/` and preserve source,
artifact, device and timestamp identity for preflight verification.

## Component regression and handoff

Retest component-owned scenarios and ordinary defects using their stable IDs,
including accessibility/visual/layout, route/auth, localization, lifecycle,
resilience and error states. Keep each component's results/checkpoint separate.
For API contracts, database invariants, critical security/financial defects or
release gates, hand off exact evidence and scenario ID to the accountable
Backend & Integration or Financial, Security & Assurance lane. Do not
double-count a joint scenario or present mock/source checks as connected UI
acceptance.
