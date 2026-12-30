# Scheduler Isolation and Live Verification

## Run and database boundary

- Parent QA run: `QA_PLATFORM_20261230_134537`
- Source commit / fingerprint:
  `9b6a939371cb86697db9dcfa72d13dedd3471d6e` /
  `E6E2954E446A63FDCD685913B6574B796802589AE935E27343B731EE6B32FEA7`
- FunctionalInfrastructure preflight: `READY`; local MySQL loopback binding,
  MySQL80 service identity, isolated `bingo_qa_test`, exact scoped verifier
  grants and Flyway V172 were verified.
- The protected DPAPI verifier was loaded only in the read-only PowerShell
  query processes. It was not passed to the backend process.
- The Maven test schema was not migrated, reset, dropped or repaired.

## Guarded stop and stopped interval

The prior backend was positively identified as PID `41432`, run
`QA_PLATFORM_20261230_123348`, source commit
`e58d792cdad724f8dc8723b3d6c58360ae14073d`, artifact SHA-256
`C47E1D0A9CD4F0E9C1D22A00DFD7DD32760B972F52475D9186080BECCF297D69`.
The existing lifecycle runner stopped only that exact run using
`-RunId QA_PLATFORM_20261230_134537 -RestartOwnedRunId QA_PLATFORM_20261230_123348 -StopOnly`.
It reported listener absence; an independent port check found no listener on
8080. No unrelated process or MySQL process was stopped.

| Observation | Result |
|---|---|
| Pre-stop consistent snapshot | 90,249 audit rows; max audit ID 90,258; latest row `18:50:09.407275Z`. |
| Exact old-backend stop | `2026-12-30T18:50:31.304471Z`; PID 41432. |
| Snapshot after stopped interval | 309 seconds after stop; no port-8080 listener; 90,311 rows, max ID 90,320. |
| Audit records with `created_at >=` exact stop timestamp | 0; no scheduled-action rows at/after stop. |
| Latest audit timestamp after stopped interval | `18:50:29.457816Z`, before the recorded stop. |
| Game and financial invariants | Empty session/draw/claim state remained unchanged; one wallet, no negative balances, no ledger journals/lines, zero unbalanced journals. |

The 62-row increase between the pre-stop snapshot and the 5-minute snapshot
was created during the final seconds before the guarded stop: the last row
timestamp precedes the exact stop timestamp, and the inclusive post-stop
query returned zero. It is not attributed to the stopped interval.

## Fresh safe backend

The same parent run started its backend through
`Start-AndroidTestBackend.ps1 -RunId QA_PLATFORM_20261230_134537`, without a
restart target.

- PID: `32628`; bind: `127.0.0.1:8080`
- Profile/database/Flyway: `android-test` / `bingo_qa_test` / `172`
- Process start: `2026-12-30T18:57:37.6331584Z`
- Source commit/fingerprint: same as the parent run
- Artifact SHA-256: `F6C79905A1DB6050949104D448DEE6DAE9FBE98B504D932FB48C4097DFB6E5FF`
- Same-parent Backend preflight attempt `scheduler-live-backend`: `READY`;
  unresolved required components: none.

The live `QA_TEST_RUNTIME_JOB_SETTINGS` log and
`backend-identity.json` reported:

- `app.jobs.enabled=false`
- `spring.task.scheduling.enabled=false`
- all 11 state-changing job controls false
- `unexpectedEnabledJobs=[]`
- scheduled financial posting, deposit/adjustment simulation and synthetic
  financial tests disabled
- external notification delivery and FCM disabled; payment-provider outbound
  calls `not-configured`
- local SMTP sink only: `127.0.0.1:1025`, no authentication or STARTTLS
- database and source/artifact identities match the verified run

## Fresh-backend idle observation

The process was observed for 309 seconds after start. The consistent
post-start snapshots are in [audit-before-after.json](./audit-before-after.json).

| Measure | Immediately after start | After 309-second idle interval | Delta |
|---|---:|---:|---:|
| Audit rows | 90,311 | 90,311 | 0 |
| Maximum audit ID | 90,320 | 90,320 | 0 |
| Rows created at/after process start | 0 | 0 | 0 |
| `ACTIVATE_DUE_POLICIES` | 28,000 | 28,000 | 0 |
| `START_DUE_SCHEDULED_SESSIONS` | 28,000 | 28,000 | 0 |
| `RECORD_AUTOMATIC_CLAIM_SWEEP` | 28,324 | 28,324 | 0 |
| Draw events / max ID | 0 / 0 | 0 / 0 | 0 |
| Session states / claim states | none / none | none / none | unchanged |
| Wallet/ledger aggregate invariants | 1 wallet; no negative balances; 0 journals/lines; 0 unbalanced | same | unchanged |

The port remained owned by PID `32628`. No external provider, financial
posting, session, draw, claim, notification or other business mutation was
performed during this verification. The existing backend remains running
with all state-changing jobs disabled.

## Conclusion

The original enabled-loop boundary was reproduced by source defaults and
historical audit/matching-run metadata. The old backend stop test showed no
audit creation after the exact stop time; the fresh run then remained
unchanged for more than five minutes with effective job controls all off.
This proves the ordinary `android-test` scheduler safety boundary for this
run. The original audit schema still lacks per-row OS PID/DB connection
identity; see the attribution limitation in
[scheduler-root-cause-report.md](./scheduler-root-cause-report.md).
