# Player Mobile QA Report

## Run and baseline

- **Run:** `QA_PLATFORM_20261230_063143`
- **Module:** Player Android (`mobile-qa`)
- **Report updated:** 2026-12-30 06:47:27 -05:00
- **Source commit:** `a86011a85523a2a59ba547b6cf0ac68dca4bb034`
- **Backend source fingerprint:** `2E509856E4E03B8864D435C871D9A045B7B91BE073FC69846B457EB63F5A933C`
- **Worktree:** repository worktree is dirty in QA instruction/policy, QA script, and run-evidence paths; `bingo-player/` source has no local changes. No app source or existing policy was changed by this Player attempt.
- **Existing same-run readiness:** `../readiness.json`, generated 2026-12-30 06:32:45 -05:00. It reports Backend and FunctionalInfrastructure `READY`, Player `BLOCKED`, and a rejected local Player login. Its full-platform status is not a Player pass.

## Environment identity

- **Emulator:** explicit ADB serial `emulator-5554`; responsive.
- **Emulator build:** Android emulator `37.3.10.0` (build `16970787`); device model `sdk_gphone64_x86_64`; Android 17 / API 37.
- **Player app:** `com.bakaroo.bingo_app`, `0.1.2+24` (`versionName=0.1.2`, `versionCode=24`, `minSdk=24`, `targetSdk=36`); package marked `DEBUGGABLE`.
- **Installed base APK SHA-256:** `e98ad16e5bed2a7a3b9ab9995274cc9ca10647aa7b46f976d9a5c7472569a9bb`.
- **Backend:** PID `14368`, `java.exe`, bound only to `127.0.0.1:8080`; process profile marker confirmed as `android-test`. Host health GET returned HTTP 200 from `127.0.0.1`, no redirects, response body suppressed.
- **Database lane:** same-run preflight reports MySQL loopback `127.0.0.1:3306`, schema `bingo_qa_test`, authenticated read-only verifier identity, exact-schema `SELECT`-only grants, no active roles, successful history and Flyway read-only validation at V172 (matching required source V172). The sanitized preflight does not publish the authenticated account string; no separate database login or query was made in this attempt.
- **Isolation/flags:** same-run preflight reports loopback-only mail and external/push delivery disabled. No scheduler, financial posting, or financial simulation action was run. No DB before/after query was needed because no business state mutation was performed.
- **Approved destinations:** host probes used only `http://127.0.0.1:8080/actuator/health`, `http://127.0.0.1:8080/api/v1/auth/me`, and `http://127.0.0.1:8080/ws`. The expected Player REST/WebSocket destinations are `http://127.0.0.1:8080` and `ws://127.0.0.1:8080/ws` through the selected emulator's exact reverse mapping. **The installed app's actual runtime origins were not confirmed.**

## Execution summary

**Unique cases:** 23 — **PASS 4, BLOCKED 12, NOT_EXECUTED 7, FAIL 0.**

1. Launched the installed Player package on `emulator-5554`. The actual UI showed the sign-in view and “Your session expired. Please sign in again.” UI hierarchy contained 23 nodes. No text was entered and no sign-in/register action was submitted.
2. Captured a screenshot after blacking out both editable credential-field regions. The sanitized UI hierarchy is in `redacted-evidence/player-login-ui-hierarchy.md`.
3. Verified host-side local reachability separately: health `200`; unauthenticated `GET /api/v1/auth/me` `401`; unauthenticated WebSocket upgrade to `/ws` `101` (curl exited 28 after the 3-second timeout while the upgraded connection remained open). These are endpoint reachability results only—not authenticated Player API or STOMP acceptance.
4. An exact tunnel `adb -s emulator-5554 reverse tcp:8080 tcp:8080` was created for this attempt and verified as `host-16 tcp:8080 tcp:8080`. A device-shell netcat probe did not yield an HTTP status line; emulator `toybox wget` is unavailable. Device-to-backend HTTP reachability is therefore **UNVERIFIED**, not a pass or backend failure. The temporary mapping created by this attempt was removed and verified absent at 06:47:00 -05:00.
5. Captured 80 app-process logcat lines in memory and reported only counts: zero `FATAL EXCEPTION`/`AndroidRuntime` markers, zero selected network-failure markers, and no literal local API/WebSocket origin markers. Raw logs were not retained.
6. The prior same-run readiness records that the approved local login was rejected. The existing ignored PIN/account was not reset, edited, re-entered, or retried. No credentials were sent through MCP.

## Tool use and limitations

- Used the local Android SDK ADB executable by absolute SDK path because `adb.exe` was not on the PowerShell `PATH`; all device commands were explicitly scoped to `emulator-5554`.
- Used Android's native `uiautomator dump` for the hierarchy. Appium was not installed (`appium` command unavailable); no Appium/UiAutomator2 driver session was started.
- Flutter SDK executable exists, but the guarded Flutter `integration_test` runner was not invoked: this run's runner can retain a game-session fixture, and no authenticated flow was necessary for the safe unauthenticated checks.
- Mobile MCP discovery exposed `Pixel_10_Pro` and `Galaxy_A17`, not the required serial; those devices were not used. Computer MCP was not used for device interaction.
- External services, provider simulators, SMS, push, email delivery, remote environments, and non-loopback application endpoints were not contacted.

## Coverage and outcome

- **PASS:** unauthenticated Player sign-in UI rendered; host-loopback backend health; host-loopback unauthenticated API response; host-loopback unauthenticated WebSocket upgrade.
- **BLOCKED:** valid Player login and subsequent authenticated flows (existing configured PIN was rejected in the run's prior attempt); emulator-to-backend HTTP reachability; actual Player runtime API/WebSocket destination; session restoration; authenticated REST/STOMP acceptance; lobby/profile/wallet/game flows; all financial workflows and rewards (no financial changes); notifications requiring unavailable push/provider infrastructure.
- **NOT_EXECUTED:** registration, invalid-credential scenario, localization/calendar checks, withdrawals, resilience/network interruption, rotation/device-size coverage.
- Current inventory identifies no supported Player withdrawal flow. No unsupported flow was invented.
- No financial change, account change, fixture change, credential change, source change, service startup, installation, or database mutation occurred. Only the Player app was launched and an attempt-owned ADB reverse mapping was created then removed.

## Exact sanitized commands and results

The actual ADB binary was under the local Android SDK `platform-tools` directory; `$adb` below denotes that local executable path.

```powershell
& $adb -s emulator-5554 get-state
# device

& $adb -s emulator-5554 shell getprop ro.build.version.release
# 17
& $adb -s emulator-5554 shell getprop ro.build.version.sdk
# 37

& $adb -s emulator-5554 shell dumpsys package com.bakaroo.bingo_app
# versionName=0.1.2; versionCode=24; minSdk=24; targetSdk=36; DEBUGGABLE

& $adb -s emulator-5554 reverse tcp:8080 tcp:8080
# created; reverse --list => host-16 tcp:8080 tcp:8080
& $adb -s emulator-5554 shell monkey -p com.bakaroo.bingo_app -c android.intent.category.LAUNCHER 1
# foreground: com.bakaroo.bingo_app/.MainActivity
& $adb -s emulator-5554 shell uiautomator dump <attempt-unique-temporary-path>
# hierarchy captured: 23 nodes; credential field contents redacted before reporting
& $adb -s emulator-5554 reverse --remove tcp:8080
# removed only this attempt's mapping; reverse --list => empty

curl.exe --noproxy '*' --max-redirs 0 --connect-timeout 3 --max-time 5 -sS -o NUL `
  -w 'http=%{http_code} remote=%{remote_ip} redirects=%{num_redirects}' `
  http://127.0.0.1:8080/actuator/health
# http=200 remote=127.0.0.1 redirects=0

curl.exe --noproxy '*' --max-redirs 0 --connect-timeout 3 --max-time 5 -sS -o NUL `
  -w 'http=%{http_code} remote=%{remote_ip} redirects=%{num_redirects}' `
  http://127.0.0.1:8080/api/v1/auth/me
# http=401 remote=127.0.0.1 redirects=0

curl.exe --noproxy '*' --http1.1 --max-redirs 0 --connect-timeout 3 --max-time 3 -sS -o NUL `
  -w 'http=%{http_code} remote=%{remote_ip} redirects=%{num_redirects}' `
  -H 'Connection: Upgrade' -H 'Upgrade: websocket' `
  -H 'Sec-WebSocket-Version: 13' -H 'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==' `
  http://127.0.0.1:8080/ws
# http=101 remote=127.0.0.1 redirects=0; curl exit 28 at 3 seconds
```

The two sanitized host-side HTTP results and unauthenticated WebSocket upgrade do not assert that the Android app used these destinations. No JWT, STOMP `CONNECT`, valid credential, financial API, or external provider request was sent.

## Evidence paths

- `mobile-qa/MOBILE_QA_REPORT.md`
- `mobile-qa/MOBILE_TEST_CASES.csv`
- `mobile-qa/MOBILE_DEFECTS.md`
- `mobile-qa/checkpoint.json`
- `mobile-qa/redacted-evidence/player-unauthenticated-login.png`
- `mobile-qa/redacted-evidence/player-login-ui-hierarchy.md`
- Existing same-run preflight: `readiness.json` and `remediation-report.md` at the run root (not modified).

## Next action

Keep authenticated Player scenarios BLOCKED until an authorized local runner can safely use an approved ignored credential file and the actual emulator API/WebSocket destinations are verified. Preserve the existing account, PIN, database, app data, fixtures, and source. Do not retry the rejected PIN or run any financial workflow without separate approval and reconciliation controls.
