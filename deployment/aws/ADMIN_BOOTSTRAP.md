# Production SSH trust and Admin provisioning

## Deployment configuration

The web/backend workflow selects `test` for `develop` and `prod` for `release`.
Put deployment settings and secrets in their matching GitHub Environments.
Configure `ADMIN_BOOTSTRAP_EMAILS` separately in both Environments. The
`test` list is used by `develop`; the `prod` list is used by `release`.

The deployment uses the existing `LIGHTSAIL_HOST`, `LIGHTSAIL_USER`, and
`LIGHTSAIL_SSH_KEY_B64` settings. It populates runner-local `known_hosts`
using `ssh-keyscan` against the configured host, then uses strict host checking
for deployment connections. No additional GitHub setting is required.

## Admin bootstrap policy

Admin email bootstrap runs automatically on each `develop` and `release` backend deployment; no enable/disable variable or per-run bootstrap approval is needed. The workflow reads `ADMIN_BOOTSTRAP_EMAILS` from the selected Environment. For each address not already associated with an account, bootstrap creates a pending `STAFF` identity, assigns the database-backed `SYSTEM_ADMIN` role, and sends a single-use, 24-hour activation link so the recipient can set their password; it does not email a temporary password or create a legacy `ADMIN` role assignment. Existing identities with those emails are skipped without modification or promotion. If activation email delivery fails, that account creation is rolled back and deployment startup fails, so correct email-provider settings are required in both Environments.

The deployment validator requires a non-empty, valid comma-separated recipient list in both Environments before SSH starts. A manual production dispatch still requires `confirm_production=true`; that is the existing production deployment safeguard, not an Admin bootstrap toggle.

The bootstrap runner checks every configured address at application startup on each backend deployment. Keep the recipient list configured; after the account exists, subsequent deployments skip it. This creates a new staff identity only; it is not an existing-account recovery or migration mechanism. Existing installations must pass the RBAC migration preflight and retain a usable authorized `SYSTEM_ADMIN`. Do not delete or recreate existing accounts as a bootstrap workaround or promote an existing identity through this allowlist; use the explicitly verified and audited recovery procedure in [the staff RBAC migration recovery runbook](../../docs/security/staff-rbac-migration-recovery.md).

## Required secret rotation

- Rotate `LIGHTSAIL_SSH_KEY_B64` by installing the replacement public key on the host first, updating the repository secret, verifying a deployment, then removing the retired host authorization. Host-key rotation is learned by the next deployment's `ssh-keyscan`.
- Rotate database and email provider credentials at their provider, update the matching repository secrets, deploy, then revoke the old credential. Do not put secret values in workflow variables or the repository.
- `JWT_SECRET` rotation invalidates existing signed access tokens; schedule it as a deliberate session revocation event and update the repository secret before deployment.
- `BINGO_DEPOSIT_BANK_ENCRYPTION_KEY` protects stored receiving-account ciphertext. The workflow temporarily falls back to the legacy `BINGO_FLOAT_BANK_ENCRYPTION_KEY` secret name. Do not replace it as an ordinary credential rotation: existing ciphertext must be decrypted with the old key and re-encrypted with the new key in a separately reviewed rotation procedure. Preserve a protected backup of the old key until migration and verification are complete. Production configuration and deployment validation fail closed if the key is missing or does not decode to exactly 32 bytes.
- Remove one-time bootstrap password material immediately after initial provisioning and password change. Approval inputs are time-limited and only available to authorized workflow dispatchers.

No production host, account, or credential was changed as part of this repository change.
