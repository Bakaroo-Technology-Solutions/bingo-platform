# Migration and Scheduler Report

**Run:** `QA_PLATFORM_20261230_070958`  
**Disposition:** **BLOCKED / NOT_EXECUTED**, except for same-run read-only preflight evidence

## Flyway and database

- The same-run `FunctionalInfrastructure` readiness result is **READY**.
- The read-only verifier established local `127.0.0.1:3306/bingo_qa_test`,
  exact-schema SELECT-only verification access, successful Flyway history, and
  read-only Flyway checksum compatibility at V172.
- Source migration level is V172. The existing Maven lane is V18 and remains
  incompatible; its dedicated DB tests were not run.
- No migration, `clean`, `repair`, reset, schema edit, or grant change was
  performed. No Maven DB test command was run.

## Scheduler and notification isolation

The current preflight reports loopback-only mail and disabled external/push
delivery. The existing listener's prior-run identity/logs and process
arguments were inspected: its recorded draw scheduler is disabled/removed;
mail is configured to loopback port 1025; scheduled notification dispatch,
external delivery, and FCM are disabled. Those are prior-run settings, not a
new startup under this run's commit. No scheduler was triggered, no notification
was dispatched, and no mail/SMS/push/provider service was contacted.

## Fixture reward side-effect gate

Static inspection confirmed the Android-test bootstrap does not reset or
update an existing Player: it validates existing identity/status/role/PIN and
fails if the configured identity conflicts. A new Player is created through
`AuthService.register` using the three-argument `RegisterRequest`; referral
code and installation ID are null. Registration creates the wallet and calls
`SignupRewardService.grantForNewPlayer`. That method can return without a
grant when the new device is ineligible or no active positive signup campaign
exists, but the campaign's live DB state was not read and no before/after
database proof was collected.

Therefore the create-only property is established statically, but absence of
reward eligibility/grant/posting is **not established for this database**.
No new fixture was provisioned and no credential-file value was changed.

## Runtime limitations

PID 14368 listens only on `127.0.0.1:8080`. Its prior guarded identity records
`android-test`, `bingo_qa_test`, V172, and a prior source commit. The prior
artifact hash, process start time, command line, and startup identity log
matched that prior record; its source fingerprint equals the current backend
fingerprint. The prior commit differs from this run's commit, so the listener
was not accepted as current-run startup proof. A bounded local health GET
reported HTTP 200 / DB UP; no migration or scheduler action followed.

`Start-AndroidTestBackend.ps1` refuses any existing port-8080 listener and
generates its own run ID; it has no continuation `RunId` parameter. The
launcher was not invoked, and PID 14368 was not stopped.
