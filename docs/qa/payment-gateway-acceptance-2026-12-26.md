# Payment Gateway Technical and Operational Acceptance

| Field | Value |
|---|---|
| Run date | 2026-12-26 |
| Repository | `Bakaroo-Technology-Solutions/bingo-platform` |
| Branch / HEAD | `functional-review` / `785f6f21ef931e297684e869d391d2f80d36e3fc` |
**Decision:** **NO-GO**

## Scope and evidence integrity

This run executed the available database-free tests and one isolated Android
instrumentation run. The working tree was already modified before this
acceptance task; the test-status expectation in
`bingo-player/test/features/wallet/deposit_flow_test.dart` was also updated
during this run to assert the player-facing `PROCESSING` and `SUCCESSFUL`
states. Results therefore apply to the checked-out source plus working-tree
changes, not to a pristine build of the commit alone.

The earlier [gateway readiness report](payment-gateway-readiness-report.md)
records revision `e2afdc14b6b6261c2b016201b7a5e7cdbe291be5`; its results are
historical and are not represented as current-commit acceptance.

No production endpoint, payment-provider account, production database,
company handset, or release signing secret was used. No financial operation,
Flyway migration, deployment, commit, or push was performed. Existing
non-project backend/database services were not used.

## Results by acceptance area

| Area | Status | Evidence and limitation |
|---|---|---|
| Admin provider/account configuration | **BLOCKED** | Admin unit tests and mocked browser journeys pass. No connected Admin/API/MySQL configuration was created or read back. Sender ID `127` is present in provider migration and client tests; this does not prove a live account/device assignment. |
| Enrollment, credentials, heartbeat | **PARTIAL** | Six Android instrumentation tests passed on an unprovisioned emulator, including the no-editable-backend-URL screen and Keystore operations. No invitation, server enrollment, credential synchronization, or live heartbeat ran. |
| SMS reception and injection | **NOT RUN** | No SMS was injected. Active emulators already contain gateway installations, and the local flavor targets host port 8080, which belongs to an unrelated service. Sending SMS without an isolated backend and approved device would risk routing data to the wrong service. |
| Player deposit and wallet credit | **BLOCKED** | Flutter tests passed, but no connected Player session submitted a deposit. No live matching, authorized verification, wallet credit, ledger posting, or notification was exercised. |
| MySQL, matching, restart/recovery | **BLOCKED** | `BINGO_MAVEN_MYSQL_*` and `BINGO_TEST_MYSQL_URL` were not configured. The available MySQL container is unrelated. No database-backed gateway integration or service restart scenario ran. |
| Financial verification | **BLOCKED** | The backend contains the verification-provider contract, but no production provider implementation was found in the application sources. SMS remains untrusted matching evidence and cannot authorize credit. |
| Physical company device | **NOT RUN** | No intended company handset/SIM was available or tested. Use the separate [authorized company-device checklist](payment-gateway-physical-device-checklist-2026-12-26.md). |
| Production APK | **BLOCKED** | All four debug variants built. The `prodDebug` BuildConfig contains an HTTPS production origin, but no authorized company signing variables were present. No production-signed APK, checksum, MDM install/upgrade, or queue-preservation test exists. |
| Operational monitoring | **PARTIAL** | Backend metrics/service tests and Admin UI tests passed, but Admin browser APIs were mocked. Device health, queue depth, sync failures, delivery time, alerts, and reconciliation were not observed from a live service. |
| Provider readiness | **CODE-LEVEL PASS ONLY** | The provider implementation catalog exposes Telebirr. CBE Birr and M-PESA are registered but have no integrated adapters and remain unavailable. No live provider capability/configuration request was made. |

## Executed tests

| Component | Command / execution | Result |
|---|---|---|
| Spring Boot backend | Targeted gateway DTO, provider settings, health, event, metrics, Telebirr validation, and verification-contract tests via Maven | **19 passed; 0 failed, 0 errors, 0 skipped.** Database-backed tests were not run. |
| React Admin unit tests | Four gateway management/provider/receiving-account/device test files | **30 passed; 0 failed.** |
| React Admin browser | `npm run e2e:payment-gateway` | **6 passed.** The Playwright suite used synthetic intercepted API fixtures against local Vite. This is UI evidence only, not a connected API test. |
| Kotlin gateway unit tests | Local, dev, QA, and prod debug flavor test tasks | **252 passed (63 per flavor); 0 failed, 0 errors, 0 skipped.** |
| Kotlin gateway lint/build | Lint and debug APK assembly for local, dev, QA, and prod | **All tasks passed.** These are debug APKs, not release artifacts. Compiler output included the existing deprecated `Bundle.get` warning in `PaymentSmsReceiver.kt` and a Room migration parameter-name warning. |
| Android instrumentation | `:app:connectedLocalDebugAndroidTest` on package-free `Pixel_10_Pro` AVD, Android 17 preview | **6 passed; 0 failed/errors/skipped.** Covered environment screen, local event DAO deduplication/persistence, and Keystore encryption/signing. No SMS broadcast or backend connection was tested. |
| Flutter Player | `flutter test` | **463 passed; 5 skipped; 0 failed** after correcting the stale status expectation. The targeted deposit-flow file also passed all 17 tests. |
| Flutter Player analysis | `flutter analyze` | **Passed; no issues found.** |

The initial full Flutter run had one failing assertion expecting the internal
label “Matched; verification pending.” The Player contract maps that
unverified state to “Processing” and maps approved deposits to “Successful”;
the test was updated to assert those public states and the full suite then
passed.

## Explicit acceptance gaps

- **Current connected E2E passes: 0.** No run crossed Admin → Android SMS
  receiver → Spring Boot → isolated MySQL → Player deposit → ledger and
  notification services.
- No emulator SMS injection, multipart SMS reception, offline upload/retry,
  duplicate delivery, lost acknowledgement, enrollment recovery, device
  suspension/revocation, SIM mismatch, or live monitoring scenario was run.
- No actual wallet or journal balances were read, so this report makes no
  financial reconciliation claim.
- No authorized independently trusted deposit-verification adapter or
  provider settlement evidence was available. Automatic deposit credit must
  remain disabled until that capability is implemented, approved, and tested.
- The emulator instrumentation ran on Android 17 preview, not a stable
  API-36 acceptance image; it is supplemental runtime evidence only.
- The Android application documents that Android force-stop blocks SMS
  broadcasts and scheduled work until the app is launched again. Android
  cannot guarantee replay of SMS missed while permission is absent or the
  device is off; Doze, battery policy, and OEM restrictions may defer work.
- The existing readiness report's prior CI/browser/component evidence is not
  promoted to a current connected SMS-to-wallet pass.

## Release decision

**NO-GO for operational or production acceptance.** Local component tests and
debug builds pass, but the required connected financial workflow, a safe
isolated MySQL/backend, independently trusted verification, a company
physical-device run, and an authorized signed release APK are missing.
Complete the blocked tests in the separate company-device checklist and
reconcile the resulting backend, wallet, ledger, and notification evidence
before requesting release approval.
