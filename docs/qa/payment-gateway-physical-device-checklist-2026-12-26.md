# Payment Gateway Authorized Company-Device Checklist

**Purpose:** Record acceptance on the specifically approved company Android
handset. This checklist is not evidence that a physical device has already
passed; all checks below are **NOT RUN** in the 2026-12-26 acceptance.

## Authorization and run identity

Complete before testing. Do not enter credentials, private keys, full phone
numbers, raw SMS, or account secrets in this document.

| Field | Record |
|---|---|
| Run ID / date | |
| Test owner and approver | |
| Device model / Android build | |
| MDM enrollment reference | |
| Gateway version, flavor, and APK SHA-256 | |
| Isolated QA backend and database identity | |
| Authorized receiving-account reference (masked) | |
| SIM slot/subscription authorization | |
| Provider-approved synthetic SMS fixture reference | |
| Evidence location (redacted) | |

## Preconditions

- Obtain written QA, Finance, Security, and device-owner approval for the
  isolated test path and test identities.
- Use a company-owned, MDM-enrolled handset and a non-production QA APK
  signed through the approved QA process. Do not use production signing
  material for QA.
- Verify the QA app's compiled backend environment and TLS endpoint. Do not
  edit or override the backend URL.
- Verify the backend runtime database identity and isolation guard before any
  API journey. Do not use `bingo`, persistent QA, shared services, or
  production.
- Use only synthetic/non-settling payment evidence and a separately approved
  synthetic verification adapter. If that adapter is unavailable, test SMS
  collection/matching only; do not approve or credit a deposit.
- Confirm that the gateway has no pre-existing queued events before
  installation/upgrade. Do not clear application data to make a test pass.
- For dual-SIM devices, configure the exact authorized subscription ID. Do not
  use single-SIM authorization on multi-SIM hardware.

## Test record

For each row, record `PASS`, `FAIL`, or `BLOCKED`, attach redacted evidence,
and record the issue/reference. No test may trigger a real money transfer.

| ID | Test | Acceptance evidence | Result |
|---|---|---|---|
| DEV-01 | Managed installation | MDM installation record; expected package, version, flavor, and signature; no public distribution | NOT RUN |
| DEV-02 | Environment and endpoint | App shows the expected environment; endpoint is compiled, HTTPS for remote QA, and not editable | NOT RUN |
| DEV-03 | SMS permission | MDM/installer allowlists hard-restricted `RECEIVE_SMS`; Android reports permission granted; app requests no broader SMS access | NOT RUN |
| DEV-04 | SIM and account assignment | Authorized owner confirms receiving SIM/account; Admin assignment matches the approved device and exact SIM subscription | NOT RUN |
| DEV-05 | Sender filtering | Provider-approved sanitized synthetic fixture uses the configured sender ID `127`; unrelated/altered sender is rejected; sender ID is not treated as proof of settlement | NOT RUN |
| DEV-06 | Enrollment | Single-use invitation creates one device; server assignment and heartbeat appear; no credential is exposed in UI/logs | NOT RUN |
| DEV-07 | Lost enrollment response | Drop only the QA response after server commit; retry same invitation/name/key; same device is recovered and no duplicate is created | NOT RUN |
| DEV-08 | Incoming synthetic SMS | Authorized test source delivers the approved company-format synthetic message; receiver parses only amount/reference/payer evidence and captures one event | NOT RUN |
| DEV-09 | Sensitive-data handling | Confirm raw SMS body, account balance, names, and full phone numbers are not persisted/logged; encrypted payload is private to the app | NOT RUN |
| DEV-10 | Multipart SMS | Deliver an approved multipart fixture; segments are joined and only one valid event is captured | NOT RUN |
| DEV-11 | Offline queue | Disable network before synthetic delivery; event remains locally queued and is not acknowledged as uploaded | NOT RUN |
| DEV-12 | Network/backend recovery | Restore the isolated QA service; observe durable event delivery, idempotent acknowledgement, and queue drain; no wallet credit without independent verification | NOT RUN |
| DEV-13 | Duplicate delivery/lost acknowledgement | Replay the same synthetic event and separately drop a QA acknowledgement; backend records one event and client retry does not duplicate it | NOT RUN |
| DEV-14 | App/process restart | Restart app and device under approved conditions; queued events and credentials remain; heartbeat/retry recovers without re-enrollment | NOT RUN |
| DEV-15 | Screen-off/locked operation | Receive authorized synthetic test event while screen is off/locked; record timestamp, queue state, and backend result | NOT RUN |
| DEV-16 | Battery/background policy | Repeat with organization-approved battery and background policy; record delays and any OEM restrictions | NOT RUN |
| DEV-17 | Network switching | Switch managed Wi-Fi/mobile data; verify retry/backoff, no event loss, and no duplicate accepted event | NOT RUN |
| DEV-18 | SIM mismatch | Deliver with missing or unauthorized subscription metadata; event remains review-required/local and is not uploaded as an assigned payment | NOT RUN |
| DEV-19 | Suspension/revocation | Suspend and revoke via authorized Admin workflow; verify expected sync denial and preservation of evidence/queue | NOT RUN |
| DEV-20 | Credential rotation | Rotate through authorized Admin flow; verify old/new-key recovery window and successful heartbeat without exporting private key | NOT RUN |
| DEV-21 | Account reassignment | Change receiving assignment in QA; verify assignment versioning and that queued events retain their original assignment | NOT RUN |
| DEV-22 | Extended operation | Run on reliable power for the approved duration; record heartbeat age, queue/backlog, sync failures, alerts, and reconciliation exceptions | NOT RUN |
| DEV-23 | Player deposit | Submit a synthetic Player deposit against the isolated backend; verify real status retrieval after app restart; no unverified amount is spendable | NOT RUN |
| DEV-24 | Verification and financial posting | Only with approved independent synthetic verification: prove exactly-once wallet credit, balanced ledger journal, audit actor, and durable notification; otherwise mark BLOCKED | NOT RUN |
| DEV-25 | APK upgrade | Upgrade using approved compatible signature; verify environment, credentials, queued events, and assignment survive; record installed version and checksum | NOT RUN |

## Known Android limitations

- A force-stop from Android Settings blocks SMS broadcasts and scheduled work
  until the user launches the app again. Do not represent force-stop recovery
  as supported.
- Android cannot guarantee replay of an SMS broadcast missed while the app
  lacks permission or the device is powered off. Provider reconciliation is
  required for missed messages.
- WorkManager is persistent but deferrable. Doze, battery saver, data saver,
  network constraints, OEM autostart controls, and MDM policy can delay work.
- `RECEIVE_SMS` is hard-restricted. An ordinary sideload may install the APK
  without granting SMS reception; use the approved managed installer and
  device policy. Do not make the app the default SMS application as a
  workaround.
- Sender ID and SMS body are untrusted evidence. SMS matching alone must not
  authorize a deposit approval, wallet credit, or financial journal.

## Sign-off

| Role | Name / reference | Decision | Date |
|---|---|---|---|
| Device owner / MDM | | | |
| QA | | | |
| Security | | | |
| Finance / reconciliation | | | |
| Release owner | | | |

Any failed, blocked, or unexplained reconciliation check keeps operational
acceptance at **NO-GO**. Preserve sanitized logs and server audit references;
never correct production balances or delete historical evidence as part of
this checklist.
