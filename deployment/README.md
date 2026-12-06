# Test and Production Deployment

Application deployments use `.github/workflows/deploy.yml` to build selected
components and upload them over SSH to already-provisioned Ubuntu hosts. Every
push to `develop` automatically deploys the applications changed in that push
to the `test` GitHub Environment. Manual dispatch is also available for
targeted redeployments; `main` requires explicit production confirmation and
targets `production`. Configure each Environment with its own host, database
connection, secrets, and public URLs; production should require an Environment
reviewer before deployment. There is no OIDC deployment role.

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
`sudo`; production also needs the Nginx/TLS virtual hosts installed. No
Terraform command or output is used by the application workflow.

## Runtime layout and deployment behavior

| Component | Test environment | Production environment |
|---|---|---|
| Backend JAR | `/opt/bingo/backend.jar`, service `bingo-backend` | `/opt/bingo/backend.jar`, service `bingo-backend` |
| Backend environment | `/opt/bingo/.env`, root-owned mode 600 | `/opt/bingo/.env`, root-owned mode 600 |
| Admin SPA | `/var/www/bingo-admin` | `/var/www/bingo-admin` |
| Public website | `/var/www/bingo-website` | `/var/www/bingo-website` |
| MySQL schema | Local MySQL `bingotest` on EC2 | Managed MySQL `bingo` |
| API listener | `127.0.0.1:8091` | `127.0.0.1:8081` |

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
Flyway migrations and compares its highest version with the production schema
history. It refuses to replace the service when the candidate is behind the
database, preventing an older JAR from starting against a newer schema. The
deployer has one narrowly scoped recovery for the withdrawn
`V41__remove_legacy_prize_winner_caps.sql` migration: it removes that failed
history entry only when it is the sole failed migration and the candidate JAR
does not contain V41. Any other failed migration still blocks deployment for
manual investigation.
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

## Server, database, DNS, and HTTP test prerequisites

1. The test host must already have Java 25, Nginx, and local MySQL installed,
   with HTTP virtual hosts for `test.bakaroo.com`,
   `admin.test.bakaroo.com`, and `api.test.bakaroo.com`. Confirm all names
   resolve to the test host before deploying.
2. The test EC2 host creates a local `bingotest` schema and app user on its
   first backend deployment. Test MySQL listens only on loopback; port 3306 is
   not public. Test JDBC disables TLS only for that loopback connection.
   RSA key retrieval is enabled only for this local test connection.
   Production retains the private `bingo` managed database, requires
   `sslMode=VERIFY_IDENTITY`, and disables key retrieval. The production deployment prepares
   `/etc/bingo/database-truststore.jks` and
   `/etc/bingo/database-ca-bundle.pem` from Java's default roots plus the
   official AWS database CA bundle. The PEM bundle is used by the deployment
   migration-compatibility preflight; neither file contains an application
   credential.
3. Production DNS for `bingo.bakaroo.com`, `admin.bingo.bakaroo.com`, and
   `api.bingo.bakaroo.com` must point to the production host. Install the
   production Nginx configuration and certificate separately with
   `deployment/aws/setup-web-host.sh`; it validates HTTPS and restores the
   previous Bingo Nginx configuration if setup fails. Test Nginx serves HTTP
   and routes the API to loopback port 8091; production remains HTTPS and uses
   port 8081.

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
During initial SSH setup, verify the server host fingerprint out of band;
configure the matching OpenSSH public key as the environment-scoped
`DEPLOY_SSH_HOST_KEY` variable. Workflow and shell deployment clients pin that
key and require strict host checking; they do not trust runner-side discovery.
The SSH workflow requires reachable port 22 and passwordless sudo for the
deployment account.

## GitHub Actions configuration

Create GitHub Environments named `test` and `production`, and configure each
with its own host, credentials, origins, and URLs. Set `DEPLOY_HOST` to the
pre-provisioned host's address and `DEPLOY_USER` to its SSH account. Set
`DEPLOY_SSH_KEY_B64` to the Base64-encoded private key whose public half is
authorized on that host. Set test `MYSQL_HOST=127.0.0.1`,
`MYSQL_USER`, and the `MYSQL_PASSWORD` secret; the test workflow creates the
`bingotest` database user on the EC2 host. Keep that password stable unless
rotating it manually on the instance.

Create and configure `test` and `production` before application deployment,
and create `bingo-app-android-production` and `bingo-app-ios-production` with
required reviewers before mobile production promotion or submission. Do not
rely on an unprotected or empty environment. See the [complete variable
inventory](../deploymentVariables.txt) for required GitHub Actions settings.

**Production database gate:** keep the existing production database target
until the intended database, schema, app user/grants, credentials, data
migration, and rollback plan are verified. The application workflow does not
migrate data or create a production application DB user.

Set test `VITE_API_BASE_URL` to `http://api.test.bakaroo.com`,
`ADMIN_PUBLIC_URL` to `http://admin.test.bakaroo.com`, and `PUBLIC_SITE_URL`
to `http://test.bakaroo.com`; set `ADMIN_ACCOUNT_ACTIVATION_URL` to
`http://admin.test.bakaroo.com/activate-account` and include
`http://admin.test.bakaroo.com` in both CORS variables. Internal Android
testing and TestFlight workflows default to
`http://api.test.bakaroo.com`. Manage test DNS records separately from
application deployment. The test names are outside the production
`bingo.bakaroo.com` `includeSubDomains` HSTS scope. The internal mobile release workflows allow
HTTP only for this test API hostname; production keeps HTTPS. Keep the
two environments' database, JWT, encryption, email, and SSH credentials isolated. The test
environment uses the `bingotest` schema and test-only API host; the
production environment uses `bingo`. Configure production reviewers in
the repository's environment protection settings.

After the test host is ready and the `test` environment is configured, manually
run **Actions → Build and Deploy Bingo** on `develop` with target `all` once to
deploy all initial components. Afterward, pushes to `develop` deploy only
components changed in the pushed commits.

For automated import, copy `deployment/aws/github-actions.env.example` to an
ignored environment-specific file, enter one `KEY=VALUE` per line, and run
from the repository root with an authenticated `gh` CLI. The target environment
must already exist:

```bash
GH_ENVIRONMENT=production bash deployment/aws/bootstrap-github-actions-config.sh deployment/aws/github-actions-prod.env
GH_ENVIRONMENT=test bash deployment/aws/bootstrap-github-actions-config.sh deployment/aws/github-actions-test.env
```

Set `GH_REPO=owner/bingo-platform` if repository detection is unavailable.
The importer writes secrets/variables to the selected GitHub Environment; it
does not provision AWS or deploy. Do not put real values in example files or
commit the ignored configuration.

Environment **secrets**:

| Name | Purpose |
|---|---|
| `DEPLOY_SSH_KEY_B64` | Base64 encoding of the complete, unencrypted deployment SSH private key |
| `MYSQL_PASSWORD` | Application database password |
| `JWT_SECRET` | Random signing secret of at least 32 characters |
| `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` | SMTP credentials when authenticated delivery is required |
| `MICROSOFT_GRAPH_TENANT_ID`, `MICROSOFT_GRAPH_CLIENT_ID`, `MICROSOFT_GRAPH_CLIENT_SECRET` | Graph credentials when `APP_EMAIL_PROVIDER=graph` |
| `BINGO_DEPOSIT_BANK_ENCRYPTION_KEY` | Base64 encoding of 32 random bytes; back up and preserve it across deployments |
| `ADMIN_BOOTSTRAP_PASSWORD` | One-time secret only while the bootstrap is explicitly enabled |

Environment **variables**:

| Name | Purpose/default |
|---|---|
| `DEPLOY_HOST`, `DEPLOY_USER` | Target host address and SSH account; configure separately in each environment |
| `DEPLOY_SSH_HOST_KEY` | Required environment variable containing the independently verified OpenSSH public host key line |
| `MYSQL_HOST`, `MYSQL_USER` | Database DNS and application user; the port defaults to `3306` |
| `APP_EMAIL_PROVIDER`, `APP_EMAIL_FROM` | Required email provider selection and authorized sender mailbox |
| `ADMIN_EMAIL_BOOTSTRAP_ENABLED`, `ADMIN_BOOTSTRAP_EMAILS` | Disabled by default; explicit workflow-run approval and expiry are also required |
| `CORS_ALLOWED_ORIGINS`, `WEBSOCKET_ALLOWED_ORIGINS` | Exact comma-separated browser origins; test uses HTTP, production HTTPS |
| `ADMIN_ACCOUNT_ACTIVATION_URL` | Production default: `https://admin.bingo.bakaroo.com/activate-account`; test uses its HTTP Admin URL |
| `ADMIN_BOOTSTRAP_ENABLED` | `false`; enable only for one-time initial Admin setup |
| `ADMIN_BOOTSTRAP_PHONE`, `ADMIN_BOOTSTRAP_NAME`, `ADMIN_BOOTSTRAP_EMAIL` | Initial Admin identity, only while bootstrap is enabled |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` | SMTP provider; Gmail defaults are `smtp.gmail.com`, `587` |
| `VITE_API_BASE_URL`, `ADMIN_PUBLIC_URL` | API origin and Admin public origin; HTTP is allowed only in test |
| `PUBLIC_SITE_URL`, `PUBLIC_SITE_INDEXABLE` | Website origin and approved indexing state |
| `PUBLIC_ANDROID_AVAILABILITY`, `PUBLIC_ANDROID_URL`, `PUBLIC_IOS_AVAILABILITY`, `PUBLIC_IOS_URL` | Optional public app download state/URLs |
| `PUBLIC_SUPPORT_EMAIL`, `PUBLIC_SUPPORT_TELEGRAM_URL`, `PUBLIC_SUPPORT_WHATSAPP_URL` | Optional public contact channels |
| `APP_PAYMENT_PROVIDER_NAME`, `APP_PAYMENT_BUSINESS_ACCOUNT`, `APP_PAYMENT_INSTRUCTIONS` | Public payment instructions; defaults to Telebirr |

Both bootstrap modes default to disabled. A production bootstrap additionally
requires the workflow dispatch approval input, a UTC expiry no more than 60
minutes away, and protected `production` Environment reviewer approval. The
workflow records who requested and approved the run. Email recipients are
never supplied by workflow defaults. The two bootstrap modes cannot run at the
same time. See the [pinned SSH and Admin bootstrap guide](aws/ADMIN_BOOTSTRAP.md).
The full source/generation instructions for all variables, including optional
public-site and SMTP settings, are in
[`deploymentVariables.txt`](../deploymentVariables.txt).

The production branch uses schema `bingo` and port 8081; the test branch uses
schema `bingotest` and port 8091. Both use the hardened `prod` Spring profile,
loopback binding, Hibernate validation, and disabled development seeding. The
backend remains private behind Nginx. The workflow requires pre-provisioned
infrastructure and does not run Terraform.

## Release and verification

1. Protect `develop`, `release`, and `main` with the required branch-policy
   and PR validation checks.
2. For a host using the retired OIDC deployment, stop its workflow and back
   up the database, runtime configuration, and artifacts. The current service
   uses `/opt/bingo`, not the old `/opt/bingo/backend/current` layout. Plan the
   JAR/service and static-root cutover together with Nginx; back up existing
   files first.
3. Each push to `develop` starts the test deployment automatically. Verify the
   `bingotest` schema and API on port 8091 before promoting reviewed code
   through `release` to `main`. Production dispatch requires explicit
   confirmation and waits for approval through the protected `production`
   Environment.
4. Verify website, Admin login, `/actuator/health`, CORS, authenticated
   WebSockets, email activation, encrypted receiving bank accounts, and
   persistence. Confirm Flyway and application health from sanitized logs.
5. Before a mobile store release, confirm the workflow's
   `mobile_api_base_url` input is the intended public HTTPS API origin; Player
   release builds must also receive
   `--dart-define=API_BASE_URL=https://api.bingo.bakaroo.com`.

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

For pushes to `develop`, the workflow compares the pushed commit range with the
previous branch tip:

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
roots and preserve their individual backups. Production frontends require working HTTPS; test frontends use HTTP. Both
require a healthy API for verification.

To deploy after changing environment secrets/variables, target a specific
component, or redeploy without a source change, use **Actions → Build and Deploy Bingo → Run workflow**,
select **develop** for test or **main** for production, confirm production
when prompted, and choose `all`,
`backend`, `frontend`, `admin`, or `website`. `frontend` selects both frontends.
Existing concurrency protection serializes deployments per environment.

The diff selects changes from the current merge, not from the last successful
deployment. Resolve and rerun failed deployments before subsequent releases;
if deployments were skipped or a previous deployment partly failed, manually deploy
`all` from the latest `develop` or `main` to reconcile all application artifacts.
Manually redeploying an older workflow run can deploy older code, so use the latest
branch for recovery. Nginx and certificate setup remain separate one-time host
operations.

For direct scripted frontend deployment, pass `admin`, `website`, or `all` to
`deployment/aws/deploy-frontend.sh`; omitting the argument retains the original
behavior of uploading both frontends.
