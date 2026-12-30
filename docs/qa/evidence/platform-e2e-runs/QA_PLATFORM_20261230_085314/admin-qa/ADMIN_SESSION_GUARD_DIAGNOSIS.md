# Admin Session Runner Guard Diagnosis

**Run:** `QA_PLATFORM_20261230_085314`  
**Diagnostic attempt:** `admin-scheduling-raw-guard-diagnostic-01`  
**Executed:** `2026-12-30T14:47:59.684Z`  
**Scenario:** `GAME-02`  
**Source commit:** `5aff9836d25baf86acba3db2dd2fdfa7f50aec5`  
**Source fingerprint:** `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`

## Result

The approved `Invoke-AdminSessionSchedulingE2E.ps1` runner was retried after
the current protected read-only grant guard passed through the shared
`LocalQaMySqlClient` helper. The runner still exited before starting Vite or
performing a scenario, with:

> Read-only database account has an unescaped wildcard, global, cross-schema, writable, grant-option, or role privilege.

No session, audit, financial, or other database row was written. No backend
process or emulator was started, stopped, or changed.

## Root cause evidence

The Admin runner's local MySQL invocation omits `--raw`; the shared
`LocalQaMySqlClient` invocation includes it. Using the protected Functional
verifier and the same grant assertion:

| Read-only invocation | Grant assertion |
|---|---|
| Native MySQL `--batch --skip-column-names` (runner behavior) | FAIL |
| Same command with `--raw --batch --skip-column-names` | PASS |
| Shared `Invoke-LocalQaMySqlQuery` helper | PASS |

This confirms a QA-runner output-parsing defect, not a database grant change
or product authorization defect. The grant details and credentials were
suppressed.

## Required follow-up

Add `--raw` to the guarded runner's MySQL command (or route its read-only
queries through the shared client helper), add a regression check for the
runner's output handling, then start a new parent QA run because the source
fingerprint includes tracked QA scripts. Re-run `GAME-02` only under the new
verified parent runtime and preserve this blocked attempt as immutable
historical evidence.
