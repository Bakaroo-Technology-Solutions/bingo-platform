# Player Mobile QA Report

- **Run:** `QA_PLATFORM_20261230_123348`; module: `mobile-qa`
- **Source commit / fingerprint:** `e58d792cdad724f8dc8723b3d6c58360ae14073d` / `2B5219C38B50F480480F911639E204E01F1A18777C5F303A5058D8740172AE0C`
- **Environment:** local `android-test`, `127.0.0.1:8080`, `bingo_qa_test` V172; backend PID 41432 at prelaunch verification. Scheduler and financial posting/simulation were disabled in the verified identity.
- **Player device:** `emulator-5554` (Pixel 10 Pro / `sdk_gphone64_x86_64`), Android 17 / API 37.
- **Observed installed app before integration attempt:** `com.bakaroo.bingo_app`, version `0.1.2+24`, version code 24, `DEBUGGABLE`. No APK SHA or current-source artifact identity was captured. The interrupted integration invocation may have replaced the installed debug artifact; its post-attempt identity was not inspected.
- **Scope status:** **BLOCKED / HALTED**. **28 unique cases:** 3 PASS (preflight/device/session-gate observations only), 24 BLOCKED, 1 NOT_EXECUTED. **Completed Player workflow PASS: 0.**
- **Pause:** On the orchestrator's instruction, all Player/backend interaction stopped. The `player-ui-03` PowerShell/Flutter process was terminated. No further app, backend, database, or logcat requests were made after that instruction.

## Executive outcome

Only the local environment/device checks and a read-only observation of the foreground Player screen completed. The screen showed the sign-in form and a session-expired notice; the phone field was redacted in retained evidence. The screen also displayed `0.1.2+24`. An explicit device-scoped reverse route (`emulator-5554 tcp:8080 -> host tcp:8080`) was created and verified after confirming no pre-existing mapping. It remains configured because no device cleanup was attempted after the halt.

The parent reported an unresolved anomaly: **1,358 new audit rows with repeated scheduled-operation actions**. This Player specialist did not verify or attribute those rows and did not query the database after the anomaly was raised. Scheduler/audit behavior remains an independent stop gate.

## Attempt record and state-change uncertainty

1. **`player-ui-01`** — Flutter test compilation failed on two temporary-harness type errors before any integration test body ran. Sanitized output is retained at `test-results/qa-runs/QA_PLATFORM_20261230_123348/mobile-qa/raw/player-ui-01/flutter-integration.log`. No Player login or screen workflow ran in this attempt.
2. **`player-ui-02`** — The target was outside Flutter's recognized `integration_test` directory. It failed with `MissingPluginException` on `SessionStorage.read` before `pumpWidget`; Flutter reported that the integration-test plugin was not detected. Sanitized output is retained at `test-results/qa-runs/QA_PLATFORM_20261230_123348/mobile-qa/raw/player-ui-02/flutter-integration.log`. No Player login or screen workflow ran in this attempt.
3. **`player-ui-03`** — A corrected Flutter integration invocation targeted an ignored temporary test under `integration_test/.tmp`. It remained active beyond the 300-second initial wait. The subsequent user instruction halted work; the process was stopped before it emitted a final test result or saved its output. The raw attempt directory is empty. **It is unknown whether this attempt reached the device or submitted any request.**

The temporary test was designed to use the actual Player UI for at most one normal login; if the UI showed `PLAYER_ALREADY_LOGGED_IN`, it would tap the supported `Sign out other device`/replacement button; it then planned read-only lobby/wallet/profile navigation, a profile refresh, and UI logout. It did not call a direct auth endpoint, clear app data, uninstall, register, purchase, submit a claim, draw numbers, post a deposit/credit/withdrawal, or invoke a scheduled-process operation. Because `player-ui-03` has no final log, **no claim is made that login, session replacement, or logout did or did not complete**. Auth/session state may have changed if the UI runner reached those steps before termination. The module made no after-state database query, so no database before/after invariant is certified.

No evidence links the reported 1,358 scheduled-operation audit rows to this Player harness: its test body contains no scheduled-operation action, and the backend identity available before the run reported the scheduler disabled. Attribution is nevertheless **unresolved**; do not infer causation or innocence from that design intent.

## Runtime route and build identity

- Fresh guarded prelaunch evidence: `mobile-qa/prelaunch-01/readiness.json` and `mobile-qa/prelaunch-01/remediation-report.md`. Requested `Backend` scope was READY; it verified source identity, backend PID/profile/schema/health, MySQL read-only identity/grants/Flyway V172, loopback bind, notification isolation, and disabled scheduler/financial settings.
- The same report marked Player runtime destination BLOCKED pending a completed guarded Player run.
- The explicit `emulator-5554` reverse mapping was verified. The installed package and UI version/debug metadata were observed. These facts alone do **not** establish the app's REST/WebSocket destinations or tie an installed APK hash to this source commit.
- The corrected instrumentation did not return its runtime REST/WS marker, API result, or WebSocket `CONNECTED` result before termination. Actual app REST and WebSocket destinations remain **BLOCKED / unverified**. No live draw display/reconnect was attempted. A read-only SELECT before the interrupted attempt found no `OPEN`, `STARTED`, or `DRAWING` session; live draw coverage therefore had no eligible fixture.

## Evidence and limits

- Redacted UI hierarchy: `mobile-qa/redacted-evidence/player-ui-hierarchy.txt`.
- A screenshot was viewed through the mobile tool during the initial UI observation, but it included a prefilled account identifier. It was not saved as a redacted file; no screenshot or hierarchy recapture was made after the pause. This is a coverage/evidence limitation, not a PASS.
- Initial read-only QA counts (before the interrupted invocation): 1 wallet, 0 wallet transactions, 0 tickets, 0 win claims, 0 draw events, and 0 deposit claims; no active game session was returned. This is **not** a post-run reconciliation.
- The audit-row anomaly is pending independent attribution. No Player defect is confirmed from this incomplete evidence.

## Coverage disposition

| Area | Result |
|---|---|
| Authentication/session replacement/logout | **BLOCKED** — current integration attempt interrupted; completion and any auth-state effects unknown. |
| Registration | **BLOCKED / NOT ATTEMPTED** — stop gate; no registration requested by this specialist. |
| Lobby, games/schedules, ticket preview/purchase availability | **BLOCKED** — no completed UI workflow. Purchase was disabled in the temporary harness, and no purchase action was present in its flow. |
| Live display/reconnect | **BLOCKED** — no eligible active session; no draw channel was opened and no draw was initiated. |
| Wallet/history, deposits, withdrawals, claims | **BLOCKED** — no completed screen journey; no posting action was included. Withdrawal support is not established by the maintained inventory. |
| Profile/preferences/localization | **BLOCKED** — the temporary test included locale and profile checks but no completion marker was produced. Initial screen showed English. |
| Notifications | **BLOCKED / LIMITED** — external push/mail delivery is disabled; no Player notification workflow completed. |
| Resilience/background/foreground | **NOT EXECUTED** — no controlled lifecycle/network scenario completed. |
| Database/audit reconciliation | **BLOCKED** — no after-state query was made after the audit anomaly and halt. |

No production, SIT, UAT, staging, shared-QA, remote service, payment provider, or customer endpoint was contacted. No application source or authoritative QA policy was changed.

## Temporary harness and source cleanliness

I created `bingo-player/integration_test/qa_current_parent_mobile_test.dart` as a temporary test-only harness during this specialist run. It was moved (not deleted as an independent file) into the ignored path `bingo-player/integration_test/.tmp/qa_current_parent_mobile_test.dart` to keep it out of the parent source fingerprint and allow the Flutter integration-test runner to recognize its location. The original path is absent; the ignored copy **still exists**. Its observed filesystem creation time is `2026-12-30T12:51:22.4734965-05:00`; it was added earlier in this run and the initial path was present by the reported 12:47 workspace observation. No file was removed after the halt instruction.

The latest local baseline check returned the requested commit/fingerprint and `git status --short --untracked-files=all -- bingo-player` was empty. No other Player source change remains. The ignored harness does not change the source fingerprint. The harness is disclosed here; it was not removed because the user directed not to delete files.

## Stop / next action

**Do not resume Player or backend interaction yet.** Keep the app, backend, database, raw evidence, and current reverse mapping as-is. The orchestrator must first coordinate independent verification and attribution of the 1,358 scheduled-operation audit rows. Only after explicit resumption should a new unique Player attempt be considered; first establish whether the interrupted UI attempt changed auth/session state without performing another login, logout, replacement, or financial/game operation.
