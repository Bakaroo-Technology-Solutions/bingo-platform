# Gateway Defects and Blockers

## Confirmed application defects

None established. No Gateway app or business API runtime test was performed,
so no product behavior is classified as a confirmed defect.

## Execution blockers

| ID | Severity | Component | Business impact | Evidence / status | Required resolution |
|---|---|---|---|---|---|
| GW-BLOCK-01 | HIGH | Gateway/backend run identity | Enrollment and device API behavior cannot be safely exercised without a current-run guarded backend. | Backend QA identifies PID `14368` as an existing prior-run android-test process; health/DB UP and matching source fingerprint do not confer current-run identity. **BLOCKED**. | Resolve through an authorized, guarded, run-ID-compatible procedure. Do not stop, restart, or replace the process without authorization. |
| GW-BLOCK-02 | HIGH | Admin invitation / handoff | No device can enroll without a valid Admin-issued short-lived invitation delivered through an approved channel. | Admin QA did not authenticate; no invitation exists. Prior read-only feasibility found no approved token handoff to the emulator. **BLOCKED**. | First pass fresh Admin and Gateway preflights, then document the approved secure handoff. |
| GW-BLOCK-03 | MEDIUM | Gateway runtime proof | Static package configuration cannot prove installed artifact identity or effective device destination. | Same-run readiness reports Gateway runtime configuration **BLOCKED** because run-specific Mobile MCP/instrumentation evidence is absent. **BLOCKED**. | Produce run-matched serial, APK hash, source identity, and runtime configuration evidence after gates pass. |
| GW-BLOCK-04 | MEDIUM | SMS simulation | SMS parser/receiver and candidate ingestion cannot be exercised or validated. | Same-run readiness reports no approved emulator SMS injection or local candidate-ingestion simulator. **BLOCKED**. | Provision/use an approved local simulator and verify sender-ID preservation; do not claim carrier delivery. |
| GW-BLOCK-05 | MEDIUM | Provider/device assignment | Account, SIM/subscription, provider, sender allowlist, and assignment-version authorization are not established. | No enrollment or runtime Admin inspection occurred. Static source indicates Telebirr-specific behavior only. **BLOCKED**. | Verify provider catalog and authorized receiving-account/SIM assignment through approved local UI/API after preflight. |
| GW-BLOCK-06 | HIGH | Positive deposit/financial verification | A Gateway event cannot demonstrate settlement or authorize wallet credit. | No separately approved financial environment and trusted independent verification fixture is available in current-run evidence. No financial operation was attempted. **BLOCKED**. | Keep positive posting blocked until separate financial approval, trusted fixture, and read-only reconciliation prerequisites are documented. |

## Scope note

These are prerequisite blockers, not findings that the Gateway product failed.
No external provider was contacted. Static support discovered for Telebirr does
not constitute provider certification; CBE Birr and M-Pesa are not represented
as integrated.
