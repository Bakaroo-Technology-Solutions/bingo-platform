# Production SSH trust and Admin provisioning

## Deployment configuration

The web/backend workflow always uses production configuration from repository
variables and secrets and does not select a GitHub Environment. Do not place
deployment settings in a test Environment; the workflow will not read them.

Configure `LIGHTSAIL_HOST`, `LIGHTSAIL_USER`, `LIGHTSAIL_SSH_KEY_B64`, and
`LIGHTSAIL_KNOWN_HOSTS` at repository scope. Retrieve the production host
public key or fingerprint from an independently authenticated cloud/host
control plane or administrator's verified inventory. Compare its SHA256
fingerprint out of band before saving the known-hosts entry; never trust a key
learned from the GitHub runner. The workflow and deployment scripts require
strict host checking, and missing or malformed pins stop deployment.

## Admin bootstrap policy

Production email bootstrap and legacy one-account bootstrap are both disabled by default. No production Admin email addresses are embedded in the workflow. The email bootstrap recipient list is sourced only from the repository variable `ADMIN_BOOTSTRAP_EMAILS`; legacy account fields are likewise repository variables. Existing account identities are never upgraded, disabled, deleted, or have their password changed by either bootstrap service. Existing Admins therefore remain able to log in when bootstrap is disabled or skipped.

If initial provisioning is needed, use the `Build and Deploy Bingo` workflow on `main`, select production confirmation, and set `approve_initial_admin_bootstrap=true`. Supply `admin_bootstrap_approval_expires_at` as a UTC timestamp ending in `Z`, no more than 60 minutes in the future. The workflow run records the actor and inputs. Bootstrap is enabled only when the corresponding repository variable (`ADMIN_EMAIL_BOOTSTRAP_ENABLED=true` or `ADMIN_BOOTSTRAP_ENABLED=true`) is also set. Enable only one mode at a time; the deployment validator checks the complete configuration before SSH starts. Email mode also requires a deliberate `ADMIN_BOOTSTRAP_EMAILS` list. Legacy mode requires a one-time phone, name, email, and `ADMIN_BOOTSTRAP_PASSWORD` secret.

At application startup, the bootstrap runners require the recorded GitHub Actions run ID and recheck the approval expiry. They log the run ID and expiry when bootstrap is authorized, linking provisioning logs to the reviewed workflow run. If deployment is delayed past expiry, provisioning is skipped and the application starts normally. After provisioning, remove/disable the relevant bootstrap repository variables and legacy password secret. The next deployment runs with both bootstrap modes disabled. Do not delete or recreate existing Admin accounts as a bootstrap workaround; use the normal Admin account recovery process.

## Required secret rotation

- Rotate `LIGHTSAIL_SSH_KEY_B64` by installing the replacement public key on the host first, updating the repository secret, verifying a deployment, then removing the retired host authorization. Update `LIGHTSAIL_KNOWN_HOSTS` only after host-key replacement is independently verified; keep a controlled overlap/maintenance plan because host key rotation changes trust for every deployment client.
- Rotate database and email provider credentials at their provider, update the matching repository secrets, deploy, then revoke the old credential. Do not put secret values in workflow variables or the repository.
- `JWT_SECRET` rotation invalidates existing signed access tokens; schedule it as a deliberate session revocation event and update the repository secret before deployment.
- `BINGO_DEPOSIT_BANK_ENCRYPTION_KEY` protects stored receiving-account ciphertext. The workflow temporarily falls back to the legacy `BINGO_FLOAT_BANK_ENCRYPTION_KEY` secret name. Do not replace it as an ordinary credential rotation: existing ciphertext must be decrypted with the old key and re-encrypted with the new key in a separately reviewed rotation procedure. Preserve a protected backup of the old key until migration and verification are complete. Production configuration and deployment validation fail closed if the key is missing or does not decode to exactly 32 bytes.
- Remove one-time bootstrap password material immediately after initial provisioning and password change. Approval inputs are time-limited and only available to authorized workflow dispatchers.

No production host, account, or credential was changed as part of this repository change.
