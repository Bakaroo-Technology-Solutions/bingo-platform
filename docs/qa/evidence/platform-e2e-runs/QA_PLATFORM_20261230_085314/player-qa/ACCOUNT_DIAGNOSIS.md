# Synthetic Player Account Diagnosis

**Run:** `QA_PLATFORM_20261230_085314`  
**Status:** Account and credential checks passed; authenticated Player session
is blocked by an existing-session conflict.

## Read-only account evidence

Using the process-scoped Functional read-only verifier against the exact
`127.0.0.1:3306/bingo_qa_test` identity with validated SELECT-only grants:

- Exactly one configured synthetic account exists; it is `ACTIVE`, has the
  `PLAYER` identity and Player role, and does not require a credential change.
- A local BCrypt cost-12 comparison confirmed the configured PIN matches the
  stored credential. Neither value nor the credential hash was recorded.
- The account throttle bucket reported zero attempts and no active lockout.
- The inspected credential file is Git-ignored. No account or DB records were
  changed by these checks.

## One current authentication attempt

After the offline credential match, one local request was made to
`POST /api/v1/auth/login` at `127.0.0.1:8080`. It returned HTTP `409` with
`PLAYER_ALREADY_LOGGED_IN`. No second attempt was made, and no existing
session was invalidated.

The earlier run did not retain the exact login response, so its historical
rejection cannot be reconstructed conclusively. The current configured
credential is valid; the current rejection is an existing-session conflict,
not an invalid PIN or active account lockout. Player UI testing may continue
only by inspecting/reusing an already-authenticated local app session. Do not
sign out, replace the session, or provision another Player until the required
reward/ledger no-posting prechecks pass.
