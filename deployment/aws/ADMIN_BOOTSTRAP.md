# Production SSH trust and Admin provisioning

## Deployment configuration

The web/backend workflow selects `test` for `develop` and `prod` for `release`.
Put deployment settings and secrets in their matching GitHub Environments.
Ordinary deployments need no bootstrap recipient list. Configure bootstrap
authorization values only for the separately approved one-time operation
described below, in the matching Environment.

The deployment uses the existing `LIGHTSAIL_HOST`, `LIGHTSAIL_USER`, and
`LIGHTSAIL_SSH_KEY_B64` settings. It populates runner-local `known_hosts`
using `ssh-keyscan` against the configured host, then uses strict host checking
for deployment connections. No additional GitHub setting is required.

## Admin bootstrap policy

Initial administrator provisioning is a one-time operation for an empty
database only. It is disabled by default and must be separately authorized before
the first initialization. In the `test` or `prod` environment, set
`ADMIN_INITIAL_BOOTSTRAP_ENABLED=true`, provide one or two distinct
`ADMIN_BOOTSTRAP_EMAILS` addresses, and record distinct
`ADMIN_BOOTSTRAP_OPERATOR` and `ADMIN_BOOTSTRAP_APPROVER` identities,
`ADMIN_BOOTSTRAP_IDENTITY_VERIFICATION_REFERENCE`, and
`ADMIN_BOOTSTRAP_APPROVAL_REFERENCE`. The application locks the durable RBAC
initialization row and records each target, approvers, references, completion
time, and the exact `SYSTEM_ADMIN` permission fingerprint. The original
`staff_admin_initial_bootstrap` record remains the singleton replay guard;
`staff_admin_initial_bootstrap_targets` keeps immutable evidence for every
recipient. Concurrent instances serialize through the initialization row.

Each recipient becomes a `PENDING` `STAFF` identity with only the
database-backed protected `SYSTEM_ADMIN` template. The service verifies that
template against the application role template and does not grant financial
transaction or accounting-maintenance permissions. It sends a single-use,
24-hour activation link, never a temporary password. If delivery fails, account
creation and bootstrap evidence roll back. Existing accounts are never promoted
or modified by this path. After successful initialization, turn off the
bootstrap setting and remove the recipient and authorization variables. A
changed or stale recipient list cannot create additional administrators after
the durable completion record exists; use the normal authorized account
workflow for later administrators.

Normal additional administrator accounts must be created through the Admin
account workflow; sensitive `SYSTEM_ADMIN` role assignment remains pending
until independent approval by a separate authorized staff identity. The
one-time bootstrap can establish up to two initial administrators under the
same independent authorization record. This is intended for initial dual
control; later additions still require the normal authorized account and
role-approval workflow.

If the initial activation invitation expires before an administrator is
available, use the separate invitation recovery mode only after verifying that
the recorded initial target is still the same pending staff identity and its
email still matches the immutable bootstrap record, the token is expired, and
no active usable administrator exists. If the address changed, stop and use
the normal identity recovery process. Set
`ADMIN_BOOTSTRAP_RECOVERY_ENABLED=true` with distinct
`ADMIN_BOOTSTRAP_RECOVERY_OPERATOR` and
`ADMIN_BOOTSTRAP_RECOVERY_APPROVER` identities, an identity-verification
reference, unique approval reference, and incident reason. This rotates only
the target's activation token and records an append-only recovery audit; it
does not change the account status, credentials, or role assignments. Clear
these temporary variables immediately after the approved recovery deployment.
Once an active administrator is available, use the normal authorized resend
operation.

The `test` lane uses this one-time bootstrap only when explicitly enabled with
its own independent authorization values. Existing databases with a completed
bootstrap record are not changed by a recipient list. Existing production
installations—including the designated
`kirshipay+admin@gmail.com` identity—must use the existing account and audited
RBAC recovery procedures. Do not delete, recreate, promote, or change existing
account data as a bootstrap workaround. A manual production dispatch still
requires `confirm_production=true`; environment approval and the recorded
application bootstrap authorization are separate controls.

## Required secret rotation

- Rotate `LIGHTSAIL_SSH_KEY_B64` by installing the replacement public key on the host first, updating the repository secret, verifying a deployment, then removing the retired host authorization. Host-key rotation is learned by the next deployment's `ssh-keyscan`.
- Rotate database and email provider credentials at their provider, update the matching repository secrets, deploy, then revoke the old credential. Do not put secret values in workflow variables or the repository.
- `JWT_SECRET` rotation invalidates existing signed access tokens; schedule it as a deliberate session revocation event and update the repository secret before deployment.
- `BINGO_DEPOSIT_BANK_ENCRYPTION_KEY` protects stored receiving-account ciphertext. The workflow temporarily falls back to the legacy `BINGO_FLOAT_BANK_ENCRYPTION_KEY` secret name. Do not replace it as an ordinary credential rotation: existing ciphertext must be decrypted with the old key and re-encrypted with the new key in a separately reviewed rotation procedure. Preserve a protected backup of the old key until migration and verification are complete. Production configuration and deployment validation fail closed if the key is missing or does not decode to exactly 32 bytes.
- Remove bootstrap recipient and authorization settings immediately after
  provisioning or recovery. Restrict production workflow dispatch and
  Environment approval separately; the application records the submitted
  authorization evidence but cannot independently authenticate those
  operator-supplied identity labels.

No production host, account, or credential was changed as part of this repository change.
