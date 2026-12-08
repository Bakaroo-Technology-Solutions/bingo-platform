# Production Application Deployment

Application deployments use `.github/workflows/deploy.yml` to build selected
components and upload them over SSH to the already-provisioned environment
host. The workflow is configured so pushes to `develop` deploy changed
applications to the `test` Environment and `bingotest` schema, while pushes to
`release` target the `prod` Environment and existing `bingo` schema. Manual
dispatch from `develop` supports test redeployments; dispatch from `release`
requires explicit production confirmation. The repository guards use the
canonical `Bakaroo-Technology-Solutions/bingo-platform` slug. There is no
OIDC deployment role.

The Environments still need the missing variables and protection settings
listed in [deploymentVariables.txt](../deploymentVariables.txt). In
particular, `test` and `prod` currently have no branch restrictions or
reviewer rules, so a `prod` Environment reference alone does not pause a run
for approval. Do not treat a deployment as ready until the checklist is
complete.

Application deployment does not provision hosts, databases, DNS, or firewall
rules and has no Terraform dependency. Infrastructure is managed separately
from this application repository.

For the complete infrastructure, application, and mobile release flows, see
the [deployment architecture diagram](../.github/modernize/assessment/engines/facts/architecture-diagram.md).
The [variable inventory](../deploymentVariables.txt) lists each input, where
to obtain it, how to generate secrets, and the current GitHub configuration
status. For the ordered setup from prerequisites through production release,
follow the [deployment steps](../deployment-steps.txt).

## Infrastructure prerequisites

Before dispatching a deployment, provision the destination host and database
out of band, configure DNS and host firewall access, and verify SSH access from
the GitHub Actions runner. The deployment account must have passwordless
`sudo`. Both lanes use the same host, so provision separate backend services,
test and production Nginx virtual hosts, and separate frontend roots before
deploying. No Terraform command or output is used by the application workflow.

## Runtime layout and deployment behavior

| Component | Test (`develop`) | Production (`release`) |
|---|---|---|
| Backend JAR | `/opt/bingotest/backend.jar`, service `bingo-backend-test` | `/opt/bingo/backend.jar`, service `bingo-backend` |
| Backend environment | `/opt/bingotest/.env`, root-owned mode 600 | `/opt/bingo/.env`, root-owned mode 600 |
| Admin SPA | `/var/www/bingotest/admin` | `/var/www/bingo/admin` |
| Public website | `/var/www/bingotest/website` | `/var/www/bingo/website` |
| MySQL schema | Shared MySQL host, isolated schema `bingotest` | Shared MySQL host, existing schema `bingo` |
| API listener | `127.0.0.1:8091` | `127.0.0.1:8081` |

Both deployments are serialized because they share host-level resources. The
test backend uses its own systemd service, application root, port, and Flyway
schema history; test static files never replace production assets.
The frontend deployer keeps the previous Nginx document-root paths as symlinks
to the new per-environment directories, preserving the existing production
virtual host until its configuration is refreshed.

## Expected URLs and deployed result

The test and production environments have separate public hostnames, even
though DNS points both sets to the same server:

| Environment | Public website | Admin | Backend API |
|---|---|---|---|
| Test (`develop`, GitHub Environment `test`) | `http://test.bingo.bakaroo.com` | `http://admin.test.bingo.bakaroo.com` | `http://api.test.bingo.bakaroo.com` |
| Production (`release`, GitHub Environment `prod`) | `https://bingo.bakaroo.com` | `https://admin.bingo.bakaroo.com` | `https://api.bingo.bakaroo.com` |

Nginx uses separate site files: `/etc/nginx/sites-enabled/bingo-test.conf`
and `/etc/nginx/sites-enabled/bingo.conf`. The test file listens on HTTP
port 80, serves `/var/www/bingotest/website` and
`/var/www/bingotest/admin`, and proxies `api.test.bingo.bakaroo.com` to
`127.0.0.1:8091`. The production file redirects HTTP to HTTPS, serves
`/var/www/bingo/website` and `/var/www/bingo/admin` over TLS on port 443,
and proxies `api.bingo.bakaroo.com` to `127.0.0.1:8081`.

Install both Nginx configurations on the shared host before the first
deployment. Run `setup-test-web-host.sh` as root to install the test vhosts;
run `setup-web-host.sh` as root to install the production vhosts and TLS
certificate. They use separate Nginx files, so installing one does not replace
the other. The GitHub deployment workflow updates application artifacts and
does not install or reload Nginx configurations.

The workflow builds selected applications only: the Java 25 backend with Maven,
and the Admin/Astro frontends with Node.js 22.22.0 from the repository
`.node-version`, then deploys them over SSH. PR validation is the test gate:
`.github/workflows/pr-validation-pipeline.yml` runs backend tests against
disposable MySQL, Admin tests/lint/build, and website checks. Require this
validation in branch protection. The deployment package step skips backend
tests. `.github/workflows/validate-application-deployment.yml` checks workflow
configuration, deployment shell/Python syntax, unit tests, and rendered
production Nginx configuration; it does not provision or deploy.

Backend artifacts stage in a private `/opt/bingo-deploy` directory owned by
the deployment SSH user and are removed after the run. Frontend artifacts use
the deployment user's private cache directory.

Before stopping a running backend, the deployer reads the candidate JAR's
Flyway migrations and compares its highest version with the target schema
history. It refuses to replace the service when the candidate is behind the
database, preventing an older JAR from starting against a newer schema. The
deployer has one narrowly scoped recovery for the withdrawn
`V41__remove_legacy_prize_winner_caps.sql` migration: it removes that failed
history entry only when it is the sole failed migration and the candidate JAR
does not contain V41. Any other failed migration still blocks deployment for
manual investigation. A pre-deploy migration-safety check also blocks older
candidates when residual retired `AGENT` roles exist; Flyway V67 removes those
role links, disables AGENT-only users, and preserves their user/history rows.
backend deploy retains the previous JAR/environment pair and attempts
restoration after a failed restart/health check only if the previous pair was
healthy and Flyway did not advance during the failed attempt. A JAR rollback
is unsafe after any migration is applied, because the previous JAR may not
match the new schema. Static deployments retain `.backup` directories.
Health-check failures fail the workflow. Database migrations are not
automatically rolled back; take a database snapshot before a risky Flyway
release. A failed frontend check can be recovered from its backup. Fix the
cause and use the normal reviewed merge/deployment path.

The backend is intentionally single-instance because scheduler and WebSocket
state are process-local. Configure monitoring, log retention, backups, restore
ownership, and incident procedures before production use.

## Test mobile API prerequisites

These prerequisites support the test web/backend deployment and internal
Android and TestFlight workflows.

1. The shared host must have Java 25, Nginx, and network access to the shared
   MySQL server. DNS for `test.bingo.bakaroo.com`,
   `admin.test.bingo.bakaroo.com`, and `api.test.bingo.bakaroo.com` must
   resolve to that host. Install the test HTTP
   virtual hosts once as root with
   `sudo bash deployment/aws/setup-test-web-host.sh`. This uses a separate
   Nginx file and does not replace the production HTTPS configuration. The
   test public site, Admin, and API URLs must use HTTP and these test hostnames.
2. Pre-provision the `bingotest` schema on the shared MySQL server and grant
   the configured application account access to that schema. The deployment
   verifies access using the same MySQL host and application credentials as
   production; it does not use application credentials to create databases or
   grant privileges. Both lanes require `sslMode=VERIFY_IDENTITY` and disable
   public-key retrieval. The deployment prepares
   `/etc/bingo/database-truststore.jks` and
   `/etc/bingo/database-ca-bundle.pem` from Java's default roots plus the
   official AWS database CA bundle. The PEM bundle is used by database
   verification and deployment migration checks.
3. Production DNS for `bingo.bakaroo.com`, `admin.bingo.bakaroo.com`, and
   `api.bingo.bakaroo.com` must also point to the shared host. Install the
   production Nginx configuration and certificate separately with
   `deployment/aws/setup-web-host.sh`; it validates HTTPS and restores the
   previous production Bingo Nginx configuration if setup fails. Test Nginx
   serves HTTP and routes the API to loopback port 8091; production remains
   HTTPS and uses port 8081.

The test environment intentionally sends API credentials, session tokens,
Admin traffic, and WebSocket frames without encryption. Use test-only accounts
and data; do not use it over untrusted networks. Production deployment remains
HTTPS-only.

   For manual Nginx setup, render the three domain and backend-port variables:

   ```bash
   export SITE_DOMAIN=bingo.bakaroo.com ADMIN_DOMAIN=admin.bingo.bakaroo.com API_DOMAIN=api.bingo.bakaroo.com API_PORT=8081
   envsubst '${SITE_DOMAIN} ${ADMIN_DOMAIN} ${API_DOMAIN} ${API_PORT}' < deployment/aws/nginx-bingo.conf.template > /tmp/nginx-bingo.conf
   sudo install -m 644 /tmp/nginx-bingo.conf /etc/nginx/sites-available/bingo.conf
   sudo ln -sfn /etc/nginx/sites-available/bingo.conf /etc/nginx/sites-enabled/bingo.conf
   sudo nginx -t
   sudo systemctl reload nginx
   ```

The application deployment workflow does not configure production Nginx or
certificates; initial host setup is a separate operation.
The deployment uses the existing `LIGHTSAIL_HOST`, `LIGHTSAIL_USER`, and
`LIGHTSAIL_SSH_KEY_B64` settings. It populates a runner-local `known_hosts`
file from that host with `ssh-keyscan`, then uses strict host checking for the
deployment connections; no additional GitHub setting is required.
The SSH workflow requires reachable port 22 and passwordless sudo for the
deployment account.

## GitHub Actions configuration

The workflow selects the `test` GitHub Environment for `develop` and the
`prod` GitHub Environment for `release`, while both deploy to the same host
and MySQL server. Configure each Environment's own
`LIGHTSAIL_HOST`, `LIGHTSAIL_USER`, `LIGHTSAIL_SSH_KEY_B64`, application
secrets, and variables. Do not use placeholder secret values; the literal
`temp` is not a valid credential. Keep the shared `MYSQL_HOST` and application
account consistent between Environments, with access to the selected schema.
Provision `bingotest` and grant the account access before the first `develop`
deployment. Set the `test` Environment variables to:

```text
VITE_API_BASE_URL=http://api.test.bingo.bakaroo.com
ADMIN_PUBLIC_URL=http://admin.test.bingo.bakaroo.com
PUBLIC_SITE_URL=http://test.bingo.bakaroo.com
ADMIN_ACCOUNT_ACTIVATION_URL=http://admin.test.bingo.bakaroo.com/activate-account
CORS_ALLOWED_ORIGINS=http://admin.test.bingo.bakaroo.com,http://test.bingo.bakaroo.com
WEBSOCKET_ALLOWED_ORIGINS=http://admin.test.bingo.bakaroo.com,http://test.bingo.bakaroo.com
```

Set the `prod` Environment variables to the production HTTPS URLs shown in
the table above, with matching production CORS/WebSocket origins and
`ADMIN_ACCOUNT_ACTIVATION_URL=https://admin.bingo.bakaroo.com/activate-account`.
The deployment validator rejects production hostnames in the test URL fields
and test hostnames in production URL fields. Test URLs use HTTP because the
test Nginx vhosts do not terminate TLS.

The `develop` deployment uses `DEPLOY_ENVIRONMENT=test`, schema `bingotest`,
backend port `8091`, separate test frontend roots, verified database TLS, and
disabled public-key retrieval. The `release` deployment uses
`DEPLOY_ENVIRONMENT=prod`, schema `bingo`, backend port `8081`, production
frontend roots, verified database TLS, and disabled public-key retrieval.
Provision the shared host and both schema/virtual-host configurations as
described above; no separate SSH host-key setting is required.

The current Environment variable listings are missing
`MYSQL_HOST`, `MYSQL_USER`, `WEBSOCKET_ALLOWED_ORIGINS`,
`VITE_API_BASE_URL`, `PUBLIC_SITE_URL`, and `PUBLIC_SITE_INDEXABLE`.
Configure these in both `test` and `prod` before a deployment; the validator
will stop if required values are absent or host/origin values do not match the
selected lane.

Production deployment requires database credentials, JWT/email configuration,
public HTTPS URLs and matching CORS origins, and
`APP_GAME_PAYOUTS_ENABLED=true` in the `prod` environment. Existing environment variables
`APP_WALLET_WITHDRAWAL_MINIMUM_AMOUNT` and
`APP_WALLET_WITHDRAWAL_MAXIMUM_AMOUNT` are passed through and validated.
Their configured defaults are 500 ETB minimum and 100000 ETB maximum. An
ADMIN can change the active withdrawal policy and daily limits from the Admin
dashboard; saved policies override these deployment fallbacks without a redeploy.
`APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT` is passed through and validated with a
10000 ETB default. An ADMIN can set a new effective deposit maximum from the
Admin dashboard; saved policies override this deployment fallback without a
redeploy.
Preserve the existing bank-encryption key: the
workflow accepts `BINGO_DEPOSIT_BANK_ENCRYPTION_KEY` and temporarily falls
back to the legacy `BINGO_FLOAT_BANK_ENCRYPTION_KEY` secret name. Never
generate a replacement key for already-encrypted data.

Mobile publishing uses the same `test` and `prod` GitHub Environments.
Configure `test` to allow `develop` and `prod` to allow only `release`; require
an independent reviewer and prevent self-review in `prod`. These protections
are not currently configured. The mobile guide lists the app-store variables,
signing secrets, and account setup.

**Production database gate:** keep the existing production database target
until the intended database, schema, app user/grants, credentials, data
migration, and rollback plan are verified. The application workflow does not
migrate data or create a production application DB user.

Merging mobile changes to `develop` automatically builds Android and iOS
testing candidates against `http://api.test.bingo.bakaroo.com`. Merging to
`release` builds production-configured candidates against
`https://api.bingo.bakaroo.com` after `prod` Environment approval. Play
production promotion and App Store review submission remain separate manual
workflows.

GitHub Environment **secrets** used by the application deployment:

| Name | Purpose |
|---|---|
| `LIGHTSAIL_SSH_KEY_B64` | Base64 encoding of the deployment SSH private key |
| `MYSQL_PASSWORD` | Application database password |
| `JWT_SECRET` | Random signing secret of at least 32 characters |
| `BINGO_BATCH_SERVICE_TOKEN`, `BINGO_BATCH_BACKEND_TOKEN` | Separate random service credentials shared by the backend and batch service within each Environment |
| `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` | SMTP credentials when authenticated delivery is required |
| `MICROSOFT_GRAPH_TENANT_ID`, `MICROSOFT_GRAPH_CLIENT_ID`, `MICROSOFT_GRAPH_CLIENT_SECRET` | Graph credentials when `APP_EMAIL_PROVIDER=graph` |
| `BINGO_DEPOSIT_BANK_ENCRYPTION_KEY` or legacy `BINGO_FLOAT_BANK_ENCRYPTION_KEY` | Existing Base64-encoded 32-byte key; preserve it across deployments |
| `ADMIN_BOOTSTRAP_PASSWORD` | One-time secret only while the bootstrap is explicitly enabled |

GitHub Environment **variables** (configure separately in `test` and `prod`):

| Name | Purpose/default |
|---|---|
| `LIGHTSAIL_HOST`, `LIGHTSAIL_USER` | Shared host address and deployment SSH account |
| `MYSQL_HOST`, `MYSQL_USER` | Shared MySQL endpoint and application account; the port defaults to `3306` |
| `APP_EMAIL_PROVIDER`, `APP_EMAIL_FROM` | Required email provider selection and authorized sender mailbox |
| `ADMIN_EMAIL_BOOTSTRAP_ENABLED`, `ADMIN_BOOTSTRAP_EMAILS` | Disabled by default; explicit workflow-run approval and expiry are also required |
| `CORS_ALLOWED_ORIGINS`, `WEBSOCKET_ALLOWED_ORIGINS` | Exact comma-separated Admin and website origins for the selected Environment |
| `ADMIN_ACCOUNT_ACTIVATION_URL` | Activation route on that Environment's Admin origin |
| `ADMIN_BOOTSTRAP_ENABLED` | `false`; enable only for one-time initial Admin setup |
| `ADMIN_BOOTSTRAP_PHONE`, `ADMIN_BOOTSTRAP_NAME`, `ADMIN_BOOTSTRAP_EMAIL` | Initial Admin identity, only while bootstrap is enabled |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` | SMTP provider; Gmail defaults are `smtp.gmail.com`, `587` |
| `VITE_API_BASE_URL`, `ADMIN_PUBLIC_URL` | Production API and Admin HTTPS origins |
| `PUBLIC_SITE_URL`, `PUBLIC_SITE_INDEXABLE` | Website origin and approved indexing state |
| `VITE_API_BASE_URL`, `ADMIN_PUBLIC_URL` | Admin's API and Admin HTTPS/HTTP origins for the selected Environment |
| `IOS_BUNDLE_ID`, `MOBILE_BUILD_NUMBER_BASE`, `ANDROID_PACKAGE_NAME` | Mobile store app IDs and the current highest store build number |
| `APP_GAME_PAYOUTS_ENABLED` | Must be `true` for production prize settlement |
| `APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT` | Defaults to 10000 ETB; an ADMIN-saved deposit policy overrides it |
| `APP_WALLET_WITHDRAWAL_MINIMUM_AMOUNT`, `APP_WALLET_WITHDRAWAL_MAXIMUM_AMOUNT` | Defaults to 500 ETB minimum and 100000 ETB maximum; ADMIN-saved policies override them |
| `PUBLIC_ANDROID_AVAILABILITY`, `PUBLIC_ANDROID_URL`, `PUBLIC_IOS_AVAILABILITY`, `PUBLIC_IOS_URL` | Optional public app download state/URLs |
| `PUBLIC_SUPPORT_EMAIL`, `PUBLIC_SUPPORT_TELEGRAM_URL`, `PUBLIC_SUPPORT_WHATSAPP_URL` | Optional public contact channels |
| `APP_PAYMENT_PROVIDER_NAME`, `APP_PAYMENT_BUSINESS_ACCOUNT`, `APP_PAYMENT_INSTRUCTIONS` | Public payment instructions; defaults to Telebirr |

Both bootstrap modes default to disabled. A production bootstrap additionally
requires the workflow dispatch approval input and a UTC expiry no more than 60
minutes away. The workflow records who requested and approved the run. Email recipients are
never supplied by workflow defaults. The two bootstrap modes cannot run at the
same time. See the [pinned SSH and Admin bootstrap guide](aws/ADMIN_BOOTSTRAP.md).
The full source/generation instructions, including required variable names
currently missing from the Environments, mobile signing, safe secret
generation, and presence checks, are in
[`deploymentVariables.txt`](../deploymentVariables.txt).

Both deployments use the hardened `prod` Spring profile, loopback binding,
Hibernate validation, and disabled development seeding. The backend remains
private behind Nginx. The workflow requires pre-provisioned infrastructure and
does not run Terraform.

## Release and verification

1. Protect `develop`, `release`, and `main` with the required branch-policy
   and PR validation checks.
2. For a host using the retired OIDC deployment, stop its workflow and back
   up the database, runtime configuration, and artifacts. The current service
   uses `/opt/bingo`, not the old `/opt/bingo/backend/current` layout. Plan the
   JAR/service and static-root cutover together with Nginx; back up existing
   files first.
3. Each push to `develop` deploys changed applications to the test host and
   `bingotest`; verify the test site, Admin, API, and data before promoting.
   Merge `develop` into `release` to deploy the same promoted code to production
   and the existing `bingo` schema. Manual production dispatch from `release`
   requires explicit confirmation.
4. Verify website, Admin login, `/actuator/health`, CORS, authenticated
   WebSockets, email activation, encrypted receiving bank accounts, and
   persistence. Confirm Flyway and application health from sanitized logs.
5. Before a mobile production release, verify the `release` candidate uses
   `https://api.bingo.bakaroo.com`; select that candidate's exact version and
   provenance run when manually promoting Android or submitting iOS for review.

The active application deployment path is `.github/workflows/deploy.yml`;
infrastructure provisioning is out of band and separate from this repository.
Mobile publishing is separate; see the [mobile release guide](mobile/README.md).

The one-time first-admin procedure is documented in
[Admin bootstrap](aws/ADMIN_BOOTSTRAP.md). It is disabled by default, creates
only the requested first administrator, and must be disabled and cleaned up
after the initial password is changed.

Email delivery is selected with `APP_EMAIL_PROVIDER=smtp|graph`. See
[Email providers](aws/EMAIL_PROVIDERS.md) for Graph credentials, sender mailbox,
and SMTP settings. Both providers support deployment admin bootstrap.

## Selective deployments

For pushes to `develop` and `release`, the workflow compares the pushed commit
range with the previous branch tip and deploys changes to the corresponding
environment:

| Changed files | Applications deployed |
|---|---|
| `bingo-backend/` | Backend only; Flyway runs on backend startup |
| `bingo-admin/` | Admin only; backend remains running |
| `bingo-website/` | Public website only |
| Backend deploy script, service unit, or RDS truststore script | Backend only |
| Frontend deploy script | Both frontends |
| Deployment workflow or other shared AWS deployment configuration | All three |
| Markdown documentation or mobile-only files | None |

Changes spanning multiple applications select all affected applications. Removed
and renamed files count as changes. Frontend uploads replace only selected static
roots and preserve their individual backups. Production frontends require working HTTPS and a healthy API for verification.

To deploy after changing environment settings, target a specific component, or
redeploy without a source change, use **Actions → Build and Deploy Bingo → Run
workflow**. Select **develop** for test or **release** for production; confirm
production when prompted for `release`, then choose `all`,
`backend`, `frontend`, `admin`, or `website`. `frontend` selects both frontends.
Existing concurrency protection serializes deployments within each branch's
environment without blocking the other environment.

The diff selects changes from the current merge, not from the last successful
deployment. Resolve and rerun failed deployments before subsequent releases;
if deployments were skipped or a previous deployment partly failed, manually deploy
`all` from the latest `develop` or `release` to reconcile all application artifacts.
Manually redeploying an older workflow run can deploy older code, so use the latest
branch for recovery. Nginx and certificate setup remain separate one-time host
operations.

For direct scripted frontend deployment, pass `admin`, `website`, or `all` to
`deployment/aws/deploy-frontend.sh`; omitting the argument retains the original
behavior of uploading both frontends.
