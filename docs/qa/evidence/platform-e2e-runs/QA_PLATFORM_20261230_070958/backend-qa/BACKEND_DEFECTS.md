# Backend Defects and Blockers

**Run:** `QA_PLATFORM_20261230_070958`

## Confirmed application defects

None established by this continuation. No business API scenario or current-run
startup was executed.

## QA execution blockers

### BQA-BLOCK-01 — Guarded startup cannot continue into the assigned run

- **Classification:** QA tooling / environment blocker; not a confirmed product defect.
- **Impact:** No current-run backend identity, fixture provisioning, or
  authenticated Player acceptance could be completed.
- **Evidence:** PID 14368 already occupies `127.0.0.1:8080`. The existing
  guarded launcher refuses an occupied listener and auto-generates a new
  run ID rather than accepting `QA_PLATFORM_20261230_070958`. The existing
  process identity belongs to `QA_PLATFORM_20261230_063028` and an older
  commit.
- **Action taken:** None to the process or launcher. No guard was bypassed.
- **Resolution:** Continue only after a same-run evidence path is available
  without weakening launcher/database guards and the prior listener is handled
  through the guarded procedure.

### BQA-BLOCK-02 — New Player reward side effect not disproven

- **Classification:** Fixture safety gate.
- **Impact:** Creating a Player through the bootstrap could call the signup
  reward service; no live policy snapshot or before/after reconciliation was
  collected.
- **Evidence:** Source path `AndroidTestFixtureBootstrapRunner` →
  `AuthService.register` → `SignupRewardService.grantForNewPlayer`.
- **Action taken:** Bootstrap was not invoked; no new phone/PIN was generated
  or written.
- **Resolution:** Read-only verify the exact target schema's active signup
  policy and capture approved redacted before/after invariants before any
  fixture creation. Preserve the existing account.

## Suspected authentication cause (not a defect finding)

The prior Player QA report records a rejected local login, but does not
establish whether the cause was a PIN mismatch, account status, throttling, or
another rejection. No login retry or credential reset occurred. Report the
existing credential mismatch as **suspected only, not proven**.

## Financial and security disposition

No financial operation, posting, reward, transfer, ticket, or settlement was
attempted. No new critical financial or security failure was observed; the
relevant authenticated and financial scenarios remain unverified/blocked.
