# Current-Candidate Regression Retest

**Parent run:** `QA_PLATFORM_20261230_085314`  
**Attempt:** `candidate-retest-20261230-093748-29e2ea60`  
**Generated:** `2026-12-30T09:38:29.0625044-05:00`  
**Source commit:** `5aff9836d25baf86acba3db2dd2fdfa7f50aec5`  
**Source fingerprint:** `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`  
**Backend source fingerprint:** `2E509856E4E03B8864D435C871D9A045B7B91BE073FC69846B457EB63F5A933C`

## Result

**Focused regression batch: PASS — 13/13 commands, exit code 0; 0 failed, 0 skipped.**  
**Overall platform release recommendation: NO-GO.** This batch verifies the
requested backend QA policy/credential scripts and Website content/config/build
regressions. It is not connected application acceptance and does not resolve
the parent run's integration, financial, or release blockers.

## Baseline and change inventory

| Baseline item | Result |
|---|---|
| Previously tested baseline | Parent run source commit `5aff9836d25baf86acba3db2dd2fdfa7f50aec5`, fingerprint `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7` |
| Current candidate | Same HEAD commit and source fingerprint; source worktree is dirty |
| Backend fingerprint | Current value `2E509856E4E03B8864D435C871D9A045B7B91BE073FC69846B457EB63F5A933C`, matching the parent run manifest and backend identity's `sourceSha256` |
| Changed tracked files | 16: seven Website files; backend QA policy, lifecycle, readiness, runner, credential-store and regression-script files; and the E2E runbook |
| Database migrations | No changed migration files |
| Dependencies/build manifests | No changed dependency manifest or lockfile |
| Configuration | No application runtime configuration files changed in the candidate diff |
| Previous reports | Parent `checkpoint.json`, `backend-identity.json`, and `website-qa/WEBSITE_QA_REPORT.md` were inspected and preserved |

Changed tracked paths:

- `bingo-website/README.md`
- `bingo-website/src/components/PhonePreview.astro`
- `bingo-website/src/pages/download.astro`
- `bingo-website/src/pages/index.astro`
- `bingo-website/src/pages/privacy.astro`
- `bingo-website/src/pages/terms.astro`
- `bingo-website/tests/site-config.test.ts`
- `docs/qa/platform-e2e-runbook.md`
- `scripts/qa/AndroidTestBackendPolicy.psm1`
- `scripts/qa/Invoke-AdminSessionSchedulingE2E.ps1`
- `scripts/qa/Invoke-AndroidPlayerFunctionalE2E.ps1`
- `scripts/qa/LocalQaReadOnlyCredentialStore.psm1`
- `scripts/qa/Start-AndroidTestBackend.ps1`
- `scripts/qa/Test-AndroidTestBackendPolicy.ps1`
- `scripts/qa/Test-LocalQAEnvironment.ps1`
- `scripts/qa/Test-LocalQaReadOnlyCredentialStore.ps1`

The parent execution already recorded successful backend policy/readiness,
credential-store, database-bootstrap, and Website checks. The current rerun
remains green for every command in scope. Website coverage increased in the
parent run to eight config/content regression tests; this attempt confirms all
eight still pass. No automated test count was emitted for most PowerShell
assertion scripts, so those are counted at command/suite level rather than
inventing individual assertion totals.

## Executed regression evidence

All commands below ran locally. PowerShell regression scripts use isolated
synthetic fixtures/mocks; none connected to MySQL or the backend.

| Exact command | Status | Exit | Pass / fail / skip counts | Evidence level and observed result |
|---|---:|---:|---|---|
| `pwsh.exe -NoLogo -NoProfile -File D:\GitHub\bingo-platform\scripts\qa\Test-AndroidTestBackendPolicy.ps1` | PASS | 0 | 1 suite / 0 / 0 | UNIT; datasource, DB identity/grant and Flyway-history guard cases, backend identity freshness/parent attribution, lifecycle decision and serialization-lock policy |
| `pwsh.exe -NoLogo -NoProfile -File D:\GitHub\bingo-platform\scripts\qa\Test-AndroidTestE2EPolicy.ps1` | PASS | 0 | 1 suite / 0 / 0 | UNIT; unsafe configuration/runtime identity rejection and scenario-marker reporting |
| `pwsh.exe -NoLogo -NoProfile -File D:\GitHub\bingo-platform\scripts\qa\Test-LocalQAReadinessPolicy.ps1` | PASS | 0 | 1 suite / 0 / 0 | UNIT; functional-vs-Maven readiness separation, mandatory gates, gateway evidence freshness and Website independence |
| `pwsh.exe -NoLogo -NoProfile -File D:\GitHub\bingo-platform\scripts\qa\Test-LocalQaReadOnlyCredentialStore.ps1` | PASS | 0 | 1 suite / 0 / 0 | UNIT; DPAPI round-trip, no plaintext persistence, replacement refusal, process scoping and fresh-process load |
| `pwsh.exe -NoLogo -NoProfile -File D:\GitHub\bingo-platform\scripts\qa\Test-LocalQaReadOnlyAccountProvisioning.ps1` | PASS | 0 | 1 suite / 0 / 0 | MOCKED; script reported 20 isolated provisioning workflow regression cases passed |
| `pwsh.exe -NoLogo -NoProfile -File D:\GitHub\bingo-platform\scripts\qa\Test-LocalQaMySqlClient.ps1` | PASS | 0 | 1 suite / 0 / 0 | MOCKED; native argument boundaries, synthetic special-character values, login-path isolation, exit/error capture and redaction |
| `pwsh.exe -NoLogo -NoProfile -File D:\GitHub\bingo-platform\scripts\qa\Test-LocalAndroidTestDatabaseBootstrap.ps1` | PASS | 0 | 1 suite / 0 / 0 | MOCKED; first-time bootstrap and guarded empty-schema resume policy/workflow |
| `pwsh.exe -NoLogo -NoProfile -File D:\GitHub\bingo-platform\scripts\qa\Test-LocalQaInitializationEntryPoints.ps1` | PASS | 0 | 1 suite / 0 / 0 | MOCKED; script reported 9 clean-process entry-point/migration-process checks passed. Synthetic MySQL/Maven callbacks and a harmless Java probe were used; no shared service or database was changed |
| PowerShell `Parser.ParseFile` expression shown below | PASS | 0 | 8 files / 0 parse errors | STATIC; all modified backend QA PowerShell files parsed without errors |
| `npm.cmd test` (working directory `bingo-website`) | PASS | 0 | 8 tests / 0 / 0 | UNIT; all eight Website config/content regression tests passed |
| `npm.cmd run validate:links` (working directory `bingo-website`) | PASS | 0 | 1 check / 0 / 0 | STATIC; public URLs are valid or intentionally unavailable; validator performs syntax/config checks, not network requests |
| `npm.cmd run check` (working directory `bingo-website`) | PASS | 0 | 20 files checked; 0 errors, 0 warnings, 0 hints | STATIC; Astro diagnostics clean |
| `npm.cmd run build` (working directory `bingo-website`) | PASS | 0 | 7 static pages / 0 build failures / 0 skipped | BUILD; Astro static build completed successfully |

The exact static syntax-check command was:

```powershell
$ErrorActionPreference='Stop'; $files=@('scripts/qa/AndroidTestBackendPolicy.psm1','scripts/qa/Invoke-AdminSessionSchedulingE2E.ps1','scripts/qa/Invoke-AndroidPlayerFunctionalE2E.ps1','scripts/qa/LocalQaReadOnlyCredentialStore.psm1','scripts/qa/Start-AndroidTestBackend.ps1','scripts/qa/Test-AndroidTestBackendPolicy.ps1','scripts/qa/Test-LocalQAEnvironment.ps1','scripts/qa/Test-LocalQaReadOnlyCredentialStore.ps1'); $failed=0; foreach($relative in $files){$path=Join-Path (Get-Location) $relative; $tokens=$null; $errors=$null; [System.Management.Automation.Language.Parser]::ParseFile($path,[ref]$tokens,[ref]$errors) | Out-Null; if(@($errors).Count -gt 0){$failed++; Write-Output "FAIL $relative :: $(@($errors | ForEach-Object Message) -join '; ')"}else{Write-Output "PASS $relative"}}; 'PARSED='+$files.Count; 'FAILED='+$failed; if($failed -gt 0){exit 1}else{exit 0}
```

Website commands used the already-installed Node.js `v22.23.4` toolchain;
the default PATH `v22.22.0` was not used. No dependency installation occurred.
Website browser smoke was not repeated; the parent Website report records the
prior seven-route local smoke, which is historical evidence and is not promoted
to a current UI PASS here.

## Coverage, blockers, and defect status

| Area | Status | Reason / evidence |
|---|---|---|
| Backend lifecycle/readiness/identity policy logic | PASS, UNIT | Synthetic policy tests cover START/REUSE/RESTART decisions, ownership/run attribution, artifact/source freshness, readiness freshness and independent Maven gating |
| Protected QA verifier credential handling | PASS, UNIT/MOCKED | DPAPI store and account-provisioning tests passed using synthetic values only; no real credential was sent through an MCP tool |
| Actual shared backend process identity/current readiness | NOT_EXECUTED | No live preflight, API call, start, stop, restart, or application interaction was performed. Parent `backend-identity.json` is retained as historical run evidence, not refreshed by this attempt |
| DB-backed Maven/integration or migration tests | BLOCKED | Would use mutable/destructive database setup; explicitly excluded by request. Parent run records `ENV-MAVEN-001` because the Maven schema is below the source Flyway baseline |
| Admin/Player connected UI/API flows | BLOCKED | Would interact with shared application state. Parent records the Admin grant-assertion refusal (`ADMIN-ENV-001`) and Player session conflict (`PLAYER-SESSION-001`); neither was retried |
| Financial lifecycle, deposits, settlement, withdrawals or payout | BLOCKED | No separately authorized financial environment/fixtures; no financial operation was attempted |
| Website content/config regression | PASS, UNIT/STATIC/BUILD | Corrected wording, availability/support configuration, privacy/deletion consistency, heading semantics and APK-metadata documentation covered by 8 tests; Astro check and static build passed |
| Website current-candidate rendered browser UI | NOT_EXECUTED | No local preview/browser session was started in this bounded batch |
| Existing `ADMIN-DEF-001` | NOT_RETESTED | Parent Admin runner refusal remains outside this focused batch; no fix status is inferred |

No new defect was confirmed by the executed tests. The Website wording
corrections are verified at unit/source-check and build level only; this report
does not close a real-browser defect. No reported defect in the focused areas
is classified `VERIFIED_FIXED` based solely on these results.

## Safety and release recommendation

No backend process was started, stopped, restarted, or modified. No live API or
MySQL connection was made by the regression commands, no database writes or
destructive setup ran, no app state or emulator was touched, and no credentials
or financial operations were used. The Website build emitted its ordinary
local static build output only; no source or QA policy was edited by this
attempt.

The parent checkpoint hash differed from its initial read when the final
evidence check ran; its later content contains updates from other QA modules.
This attempt did not write the parent checkpoint and preserved the latest
version. Attribution for that concurrent update is not inferred here.

**Focused regression verdict: PASS.**  
**Release gate: NO-GO for full platform acceptance.** Connected critical
workflows, financial reconciliation, isolated DB integration, authenticated
Admin/Player acceptance, and current live backend identity were not established
by this constrained retest. This aligns with the maintained
[2026-12-26 release-readiness decision](../../../../../platform-release-readiness-2026-12-26.md)
and the unresolved blockers in the parent run. No deployment or release
promotion is recommended.

## Evidence references

- Parent run manifest: `../../run-manifest.json`
- Parent backend identity evidence: `../../backend-identity.json`
- Parent QA checkpoint: `../../checkpoint.json`
- Parent Website report: `../../website-qa/WEBSITE_QA_REPORT.md`
- This attempt checkpoint: `checkpoint.json`
