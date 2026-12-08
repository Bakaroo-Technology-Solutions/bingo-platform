# Bingo deployment and mobile publishing guide

This is the source of truth for GitHub Actions settings used to deploy the
backend, batch service, Admin, and public website, and to publish the Player
app. Configure application values in the `test` and `prod` GitHub Environments;
do not put production credentials in repository-wide settings. GitHub secret
values are write-only, so this inventory records names and setup guidance,
not secret contents.

**Configuration-name/protection snapshot checked:** 2026-12-07. Secret values,
environment variable values, live DNS, and the active database endpoint were
not inspected or verified. Recheck GitHub Settings and production health
before a release.

This guide is the canonical reference for URLs, ports, schemas, filesystem
layout, environment settings, and deployment behavior. Specialized runbooks
remain for executable setup procedures: [deployment operations](deployment/README.md),
[mobile package building](deployment/mobile/README.md),
[email provider setup](deployment/aws/EMAIL_PROVIDERS.md),
[Admin bootstrap](deployment/aws/ADMIN_BOOTSTRAP.md), and
[branch/deployment policy](.github/BRANCH-AND-DEPLOYMENT-POLICY.md). Follow the
[ordered deployment checklist](deployment-steps.txt) for initial setup.

## Contents

- [Deployment lanes and readiness](#deployment-lanes-and-current-readiness)
- [URLs, ports, host layout, and databases](#urls-ports-host-layout-and-databases)
- [Backend/frontend variables](#backend-and-frontend-environment-variables)
- [Backend, batch, and deployment secrets](#backend-batch-and-deployment-secrets)
- [Backend runtime defaults](#additional-backend-runtime-variables-and-defaults)
- [Mobile publishing and store setup](#mobile-publishing-configuration)
- [Optional Admin E2E configuration](#optional-admin-browser-e2e-configuration)
- [Safe settings inspection](#safe-settings-inspection)

## Deployment lanes and current readiness

| Branch | GitHub Environment | Schema | Backend listener | Public API |
|---|---|---|---|---|
| `develop` | `test` | `bingotest` | `127.0.0.1:8091` | `http://api.test.bingo.bakaroo.com` |
| `release` | `prod` | Existing `bingo` | `127.0.0.1:8081` | `https://api.bingo.bakaroo.com` |

Both lanes share the host and MySQL server. They use separate backend folders,
systemd services, frontend roots, hostnames, and schemas. Schema, backend port,
TLS policy, Spring profile, and server binding are selected by the workflow;
they are not GitHub variables.

### Items to resolve before relying on deployments

These are presence and workflow checks only; no secret values were read.

1. The web/backend job guard and trusted-ref check now use the canonical
   `Bakaroo-Technology-Solutions/bingo-platform` repository. The branch-flow
   and Admin E2E guards use the same owner.
2. The following required variables were absent from the repository-level and
   `test`/`prod` Environment variable listings when checked. Add them to both
   Environments before deploying:
   `MYSQL_HOST`, `MYSQL_USER`, `WEBSOCKET_ALLOWED_ORIGINS`,
   `VITE_API_BASE_URL`, `PUBLIC_SITE_URL`, and `PUBLIC_SITE_INDEXABLE`.
   Mobile uploads also need `IOS_BUNDLE_ID` and `MOBILE_BUILD_NUMBER_BASE`;
   `ANDROID_PACKAGE_NAME` is already present by name.
3. `test` and `prod` currently have no Environment protection rules. Restrict
   `test` to `develop`; restrict `prod` to `release` and add an independent
   reviewer with self-review disabled. Until configured, referencing `prod`
   does not itself pause a workflow for approval.
4. The optional `admin-e2e` Environment was not found. It is not required for
   application deployment or store uploads.

Names such as `ADMIN_PUBLIC_URL`, `CORS_ALLOWED_ORIGINS`,
`ADMIN_ACCOUNT_ACTIVATION_URL`, email settings, wallet policy settings, and
the mobile Android package variable are present in both Environments. Presence
does not validate their values. Verify them against the exact requirements
below in GitHub Settings.

## URLs, ports, host layout, and databases

### Public URLs and allowed origins

| Environment/branch | Public website | Admin | Backend API |
|---|---|---|---|
| `test` / `develop` | `http://test.bingo.bakaroo.com` | `http://admin.test.bingo.bakaroo.com` | `http://api.test.bingo.bakaroo.com` |
| `prod` / `release` | `https://bingo.bakaroo.com` | `https://admin.bingo.bakaroo.com` | `https://api.bingo.bakaroo.com` |

`ADMIN_ACCOUNT_ACTIVATION_URL` is the matching Admin origin followed by
`/activate-account`. `CORS_ALLOWED_ORIGINS` and
`WEBSOCKET_ALLOWED_ORIGINS` each contain exactly the Admin and website
origins for that Environment, comma-separated with no paths or trailing
slashes. Do not include the API origin in the browser-origin lists.

The mobile API URL is selected in workflow YAML, not a GitHub variable:
`develop` builds use the test API over HTTP, and `release` builds use the
production API over HTTPS. The test HTTP exception is enabled only on
`develop`; do not use an API URL workflow input to override this mapping.

### Network ports and Nginx

| Traffic | Test | Production |
|---|---|---|
| Public HTTP | Port 80; test website, Admin, and API vhosts serve HTTP | Port 80 redirects to HTTPS except ACME challenges |
| Public HTTPS | Not configured for test hosts | Port 443 with the production certificate |
| Backend listener | `127.0.0.1:8091` | `127.0.0.1:8081` |
| Batch listener | `127.0.0.1:8092`; scheduler disabled | Same single shared service/listener; scheduler disabled |
| MySQL | `MYSQL_HOST:3306` | Same host and port; selected schema differs |
| SSH deployment | Host port 22, restricted to the GitHub runner path as appropriate | Same shared host |

Nginx routes the API hostname to the matching loopback backend port and serves
the Admin/site from the corresponding static roots below. Configuration files
are `/etc/nginx/sites-enabled/bingo-test.conf` and
`/etc/nginx/sites-enabled/bingo.conf`. Install them separately with
`deployment/aws/setup-test-web-host.sh` and
`deployment/aws/setup-web-host.sh`; the application workflow does not modify
Nginx, DNS, certificates, or firewall rules.

Test traffic is unencrypted HTTP, including credentials, session tokens, and
WebSocket frames. Use test-only accounts and data, and do not use test hosts
over untrusted networks. Production is HTTPS-only.

### Host filesystem and services

| Component | Test (`develop`) | Production (`release`) |
|---|---|---|
| Backend JAR | `/opt/bingotest/backend.jar` | `/opt/bingo/backend.jar` |
| Backend service | `bingo-backend-test` | `bingo-backend` |
| Backend environment file | `/opt/bingotest/.env`, root-owned mode `600` | `/opt/bingo/.env`, root-owned mode `600` |
| Backend working directory | `/opt/bingotest/runtime` | `/opt/bingo/runtime` |
| Admin static root | `/var/www/bingotest/admin` | `/var/www/bingo/admin` |
| Website static root | `/var/www/bingotest/website` | `/var/www/bingo/website` |
| Batch service | One shared instance at `/opt/bingo/batch.jar`, `/opt/bingo/batch.env`; port `8092` | Same shared instance |

The deploy account needs SSH access and passwordless `sudo`. Backend and batch
transfers use private run-specific staging directories under
`/opt/bingo-deploy`; frontend transfers use the deploy user's private cache.
The workflow removes run-specific staging artifacts after completion. Frontend
deployment keeps `.backup` copies for replaced static roots. The backend
deployment keeps the previous JAR/environment pair for a guarded rollback.
The batch service is not environment-isolated: deploying its code from either
lane replaces the same service and environment file with that lane's
configuration. Its scheduler is currently forced off. Do not enable scheduling
until the batch runtime is isolated per environment or a single-environment
operating model has been explicitly approved.

### Database and migration contract

| Branch/environment | MySQL schema | Connection policy |
|---|---|---|
| `develop` / `test` | `bingotest` (test-only) | `VERIFY_IDENTITY`, `allowPublicKeyRetrieval=false` |
| `release` / `prod` | Existing `bingo` schema | `VERIFY_IDENTITY`, `allowPublicKeyRetrieval=false` |

Both use the MySQL endpoint in the selected Environment's `MYSQL_HOST`, port
`3306`, the `MYSQL_USER`/`MYSQL_PASSWORD` application account, and the shared
server. The current live endpoint and credentials are not verified here.
Pre-provision the schema, account, grants, network path, and trusted CA; the
deployment does not create database users or grant privileges. The production
schema remains the existing `bingo` schema; do not redirect it or apply the
historical Terraform database declaration until the architecture decision is
resolved in the [database decision record](docs/infrastructure/production-database-and-terraform-state-decision.md).

Both deployments use the hardened `prod` Spring profile,
`SPRING_JPA_HIBERNATE_DDL_AUTO=validate`, and Flyway migrations at backend
startup. The deployer compares candidate migration versions against schema
history before stopping the service. Database migrations are not automatically
rolled back. Snapshot the target database before a risky migration and verify
restore procedures independently. The deployment installs the database
truststore at `/etc/bingo/database-truststore.jks` and the migration-check CA
bundle at `/etc/bingo/database-ca-bundle.pem`; both are needed for verified
database TLS and Flyway preflight checks.

### Host and build prerequisites

- One shared host with Java 25, Nginx, systemd, MySQL network access, and the
  deployment SSH account.
- DNS for the six public hostnames above must point to the host. Configure
  test and production Nginx vhosts and TLS independently.
- GitHub Actions builds Java backend/batch services with Java 25 and Maven;
  Admin/Astro frontends use Node.js `22.22.0` from `.node-version`.
- PR validation is the test gate. The deployment package step skips backend
  tests; `.github/workflows/validate-application-deployment.yml` checks
  workflow/configuration and rendered production Nginx syntax but does not
  provision or deploy.

### Deployment selection and recovery

The workflow serializes deployments because both lanes share host-level
resources, and deploys only affected applications on branch pushes:

| Changed files | Deployment selection |
|---|---|
| `bingo-backend/` | Backend only |
| `bingo-batch/` | Batch only |
| `bingo-admin/` | Admin only |
| `bingo-website/` | Website only |
| Shared deployment workflow/configuration | All affected applications |
| Markdown documentation or mobile-only files | No server deployment |

Removed and renamed files count as changes. Health endpoints are `/healthz`
for the website/Admin and `/actuator/health` for the backend and batch
services. Production frontend verification requires working HTTPS and a
healthy API. Nginx and DNS are provisioned separately and are not changed by
application deployment.

Before replacing a backend, the deployer checks Flyway history and refuses a
candidate whose migrations are behind the target schema. It only repairs the
withdrawn V41 history row when it is the sole failed migration and the
candidate no longer contains that migration; any other failed Flyway row blocks
deployment for manual investigation. A separate safety preflight handles
residual retired `AGENT` roles before the V67 migration. Failed restart or
health checks restore the previous JAR/environment pair only when that pair
was healthy and Flyway did not advance. Database migrations are not rolled
back automatically; snapshot the database before risky migrations. If a
frontend check fails, use its retained backup. Fix the cause and redeploy
through the reviewed branch workflow rather than manually altering live files.

The backend is intentionally single-instance because scheduler and WebSocket
state are process-local. Configure monitoring, log retention, backups, restore
ownership, and incident procedures before production use.

## Backend and frontend Environment variables

Set these as GitHub **variables** in both `test` and `prod`, unless a row
explicitly says optional. URLs are origins without paths or trailing slashes,
except for `ADMIN_ACCOUNT_ACTIVATION_URL`.

| Variable | Required value / purpose | Source and notes |
|---|---|---|
| `MYSQL_HOST` | Required; same shared MySQL endpoint for both lanes | Database provider endpoint. Not currently present by name in either Environment. |
| `MYSQL_USER` | Required; application account with access to `bingotest` and `bingo` | Pre-provision the account and grants in MySQL. The deploy workflow does not create database users or grant privileges. Not currently present by name in either Environment. |
| `VITE_API_BASE_URL` | Test: `http://api.test.bingo.bakaroo.com`; prod: `https://api.bingo.bakaroo.com` | Required Admin build/API origin. Not currently present by name in either Environment. |
| `ADMIN_PUBLIC_URL` | Test: `http://admin.test.bingo.bakaroo.com`; prod: `https://admin.bingo.bakaroo.com` | Required Admin origin. Present by name; verify the environment-specific value. |
| `PUBLIC_SITE_URL` | Test: `http://test.bingo.bakaroo.com`; prod: `https://bingo.bakaroo.com` | Required canonical website origin. Not currently present by name in either Environment. |
| `CORS_ALLOWED_ORIGINS` | Comma-separated Admin and website origins for the selected environment | Required browser REST allowlist. Present by name; must include both matching frontend origins, without paths. |
| `WEBSOCKET_ALLOWED_ORIGINS` | Same two origins as `CORS_ALLOWED_ORIGINS` | Required browser WebSocket allowlist. Not currently present by name in either Environment. |
| `ADMIN_ACCOUNT_ACTIVATION_URL` | Test: `http://admin.test.bingo.bakaroo.com/activate-account`; prod: `https://admin.bingo.bakaroo.com/activate-account` | Required URL on the matching Admin origin. Present by name; verify its value. |
| `PUBLIC_SITE_INDEXABLE` | `false` for test; `true` only after production indexing is approved | Required literal `true` or `false`. Not currently present by name in either Environment. |
| `APP_EMAIL_PROVIDER` | `graph` or `smtp` | Required explicit provider selection. Present by name. No automatic fallback; configure credentials only for the selected provider. |
| `APP_EMAIL_FROM` | Valid sender mailbox; required for Graph | Present by name. For Graph, it must be an authorized Microsoft 365 mailbox. |
| `APP_GAME_PAYOUTS_ENABLED` | Test: only enable when deliberately testing payouts; prod: `true` is required for a changed production deployment | Required production promotion gate. An Admin policy can still pause payouts at runtime. Present by name. |
| `APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT` | Positive ETB amount, at most two decimal places | Present by name. The backend has a `10000.00` fallback, but production validation expects an explicit valid value. An Admin-saved policy can override it. |
| `APP_WALLET_WITHDRAWAL_MINIMUM_AMOUNT` | Positive ETB amount, at most two decimal places | Present by name. Production validation requires a valid value. |
| `APP_WALLET_WITHDRAWAL_MAXIMUM_AMOUNT` | At least the minimum, at most two decimal places | Present by name. Production validation requires a valid value. |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` | SMTP host and port, commonly provider host and `587` | Optional variables when SMTP is selected. Defaults in code are `smtp.gmail.com` and `587`; Graph mode does not need them. |
| `ADMIN_EMAIL_BOOTSTRAP_ENABLED` | `false` normally | Optional one-time email bootstrap flag; the workflow also requires explicit dispatch approval and a time-limited expiry. |
| `ADMIN_BOOTSTRAP_EMAILS` | Comma-separated approved recipient addresses | Optional and required only when email bootstrap is deliberately enabled. |
| `ADMIN_BOOTSTRAP_ENABLED` | `false` normally | Optional one-time legacy Admin bootstrap; cannot be enabled together with email bootstrap. |
| `ADMIN_BOOTSTRAP_PHONE`, `ADMIN_BOOTSTRAP_NAME`, `ADMIN_BOOTSTRAP_EMAIL` | Approved initial Admin identity | Optional; required only when legacy bootstrap is deliberately enabled. |
| `PUBLIC_ANDROID_AVAILABILITY`, `PUBLIC_ANDROID_URL` | `comingSoon` or `released`, and optional public download URL | Optional public-site metadata; absent availability defaults to `comingSoon`. |
| `PUBLIC_IOS_AVAILABILITY`, `PUBLIC_IOS_URL` | `comingSoon` or `released`, and optional public App Store URL | Optional public-site metadata; absent availability defaults to `comingSoon`. |
| `PUBLIC_SUPPORT_EMAIL`, `PUBLIC_SUPPORT_TELEGRAM_URL`, `PUBLIC_SUPPORT_WHATSAPP_URL` | Approved public support contact details | Optional website values. These are public build-time settings, not secrets. |
| `APP_PAYMENT_PROVIDER_NAME`, `APP_PAYMENT_BUSINESS_ACCOUNT`, `APP_PAYMENT_INSTRUCTIONS` | Approved payment display name, account and instructions | Optional player-facing payment details. Defaults include Telebirr and generic instructions. Do not put credentials here. |

`MYSQL_DATABASE`, `SERVER_PORT`, `DEPLOY_ENVIRONMENT`, `ALLOW_INSECURE_HTTP`,
`MYSQL_SSL_MODE`, and `MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL` are derived from the
branch. The deploy workflow enforces `bingotest`/`8091`/HTTP for `develop` and
`bingo`/`8081`/HTTPS for `release`; both database lanes use
`MYSQL_SSL_MODE=VERIFY_IDENTITY` and
`MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL=false`.

## Backend, batch, and deployment secrets

Set deployment secrets in both Environments. Use the same host and database
account for the shared host/server arrangement, while keeping independent
credentials where noted. Secret names below are inputs to the current
workflow; they are not proof that the stored value is valid.

Although non-secret host/database configuration is shared, use distinct JWT
and batch tokens in `test` and `prod`. A shared JWT signing key could allow a
test-issued token to validate in production.

| Secret | When required | Source, generation, and handling |
|---|---|---|
| `LIGHTSAIL_HOST` | Every backend, batch, or frontend deployment | Public host name/IP from the provisioned server. It is currently stored as a secret, though it is not itself a credential. |
| `LIGHTSAIL_USER` | Every deployment | SSH account created on the host with passwordless `sudo`. It is currently stored as a secret, though it is not itself a credential. |
| `LIGHTSAIL_SSH_KEY_B64` | Every deployment | Existing unencrypted private key whose public key is authorized for `LIGHTSAIL_USER`. Preserve the existing key. For a new key only, generate with `ssh-keygen -t ed25519 -N ''`, install the `.pub` key on the host, then base64-encode the private-key file and pipe directly to `gh secret set`. Never print or commit it. |
| `MYSQL_PASSWORD` | Backend and batch deployment | Password for the pre-provisioned application DB account. Generate/set it at the database, then store the same value in the matching Environment; rotate at both ends together. Do not use a database administrator account. |
| `JWT_SECRET` | Backend deployment | At least 32 characters; for a new environment generate with `openssl rand -hex 32`. Use a different value in `test` and `prod`, preserve it between deployments, and treat rotation as a sign-out/session revocation event. |
| `BINGO_BATCH_SERVICE_TOKEN` | Backend and batch deployment, even while the batch scheduler is disabled | Generate a distinct random value per Environment with `openssl rand -hex 32`. The backend and batch service in that Environment must receive the same token. |
| `BINGO_BATCH_BACKEND_TOKEN` | Backend and batch deployment, even while the batch scheduler is disabled | Generate a second independent random value per Environment with `openssl rand -hex 32`. Backend and batch service values must match within that Environment. |
| `BINGO_DEPOSIT_BANK_ENCRYPTION_KEY` | Backend deployment | Base64 encoding of exactly 32 random bytes. The current workflow temporarily falls back to the legacy `BINGO_FLOAT_BANK_ENCRYPTION_KEY`, which is present by name. Preserve the existing key for stored ciphertext; do not generate a replacement as routine rotation. A new key is only appropriate for a new installation with no ciphertext. |
| `MICROSOFT_GRAPH_TENANT_ID` | Required when `APP_EMAIL_PROVIDER=graph` | Tenant ID from Microsoft Entra. The workflow consumes it as a secret. |
| `MICROSOFT_GRAPH_CLIENT_ID` | Required when `APP_EMAIL_PROVIDER=graph` | Application/client ID from the Entra app registration with Microsoft Graph application `Mail.Send` permission and admin consent. |
| `MICROSOFT_GRAPH_CLIENT_SECRET` | Required when `APP_EMAIL_PROVIDER=graph` | Create a client secret in Entra; store it before its expiry and rotate at Entra and GitHub together. Restrict the app to the authorized sender mailbox. |
| `SPRING_MAIL_USERNAME` | Required when `APP_EMAIL_PROVIDER=smtp` | SMTP login/mailbox from the mail provider. Present by name in the Environments. |
| `SPRING_MAIL_PASSWORD` | Required when the SMTP provider requires authenticated delivery | Provider-issued SMTP password/app password. Not currently present by name; not needed in Graph mode. |
| `ADMIN_BOOTSTRAP_PASSWORD` | Only during approved one-time production bootstrap | Generate a strong one-time password, store only in the `prod` Environment, and remove it after the initial Admin changes it. Normally absent. |

The workflow fixes the batch service to `127.0.0.1:8092` and sets
`BINGO_BATCH_SCHEDULER_ENABLED=false`. The batch application may be deployed
when its code changes, but scheduled processing remains disabled until a
separate cutover is approved.

## Additional backend runtime variables and defaults

These names are Spring configuration placeholders, but they are not all
exposed by the GitHub deployment workflow. Adding a GitHub variable alone
does not override a value unless the workflow and deployment environment-file
writer pass it through. Treat the defaults below as code behavior, not as
approved production policy.

| Runtime variable(s) | Code default / behavior | Deployment handling |
|---|---|---|
| `LOG_LEVEL_ROOT`, `LOG_LEVEL_APP`, `LOG_LEVEL_HIBERNATE_SQL`, `LOG_LEVEL_HIBERNATE_BIND` | `INFO`, `INFO`, `OFF`, `OFF` | Not passed through by the deployment workflow; do not enable SQL/bind logging in production without a privacy review. |
| `LOGGING_STRUCTURED_FORMAT_CONSOLE` | `logstash` in the production profile | Not exposed as a GitHub setting. |
| `JWT_ACCESS_TOKEN_TTL_SECONDS` | `3600` | The deploy script writes the default; not exposed as a GitHub setting. |
| `APP_BUSINESS_TIMEZONE` | `Africa/Addis_Ababa` | The deploy script writes the default; not exposed as a GitHub setting. |
| `APP_AUTH_ACCOUNT_ATTEMPT_LIMIT`, `APP_AUTH_NETWORK_ATTEMPT_LIMIT` | `5`, `50` | Code defaults; not exposed by the deployment workflow. |
| `APP_AUTH_ATTEMPT_WINDOW`, `APP_AUTH_LOCKOUT` | `PT15M`, `PT15M` | ISO-8601 durations; code defaults, not exposed by the deployment workflow. |
| `APP_AUTH_TRUSTED_PROXY_ADDRESSES` | `127.0.0.1,::1` | Code default; keep aligned with the actual reverse-proxy topology before changing. |
| `APP_WALLET_CURRENCY` | `ETB` | Code default; not exposed by the deployment workflow. |
| `APP_WALLET_DEPOSIT_CONVERSION_RATE` | `1.000000` | Code default; not exposed by the deployment workflow. |
| `APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT`, `APP_WALLET_WITHDRAWAL_MINIMUM_AMOUNT`, `APP_WALLET_WITHDRAWAL_MAXIMUM_AMOUNT` | `10000.00`, `500.00`, `100000.00` in base configuration | Deployment variables override these. Production validation requires explicit valid amounts; Admin-saved policies can take precedence at runtime. |
| Wallet deposit and adjustment simulation flags | Hard-coded `false` in the application configuration; these are not environment-variable placeholders | Not configurable from deployment settings. |
| `APP_GAME_MINIMUM_HOUSE_MARGIN_BPS` | `1000` | Code default; not exposed by the deployment workflow. |
| `APP_GAME_SESSION_COST_RESERVE` | `0.00` | Code default; not exposed by the deployment workflow. |
| `APP_GAME_CLAIM_WINDOW` | `PT24H` | Code default; not exposed by the deployment workflow. |
| `APP_GAME_PAYOUTS_ENABLED` | `false` in base configuration | Exposed as an Environment variable. Production deployment is blocked unless it is explicitly `true`; Admin policy may still pause payouts. |
| `APP_GAME_MAX_TICKETS_PER_PLAYER`, `APP_GAME_SESSION_CAPACITY` | `10`, `1000` | Code defaults; not exposed by the deployment workflow. |
| `APP_GAME_TICKET_SALES_CLOSE_ON_SESSION_START` | `true` | Code default; not exposed by the deployment workflow. |
| `APP_GAME_DRAW_INTERVAL` | `PT10S` | Code default; not exposed by the deployment workflow. |
| `BINGO_BATCH_URL` | `http://127.0.0.1:8092` | Internal backend-to-batch URL; fixed to the local batch service. |
| `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `SPRING_DATASOURCE_DRIVER_CLASS_NAME` | Local-profile datasource defaults in `application.yml` | Development/local profile only. Production uses required `MYSQL_*` settings instead; never use local fallback credentials in production. |

The deployment scripts also write derived/fixed runtime values:
`SPRING_PROFILES_ACTIVE=prod`, `SERVER_ADDRESS=127.0.0.1`,
`SPRING_JPA_HIBERNATE_DDL_AUTO=validate`, `APP_DEV_SEED_ENABLED=false`,
`BINGO_ENV_IMPORT` empty, `MYSQL_PORT=3306`, and
`JAVA_TOOL_OPTIONS=-Xms512m -Xmx1g` in the GitHub deployment workflow. The
batch service derives `BINGO_BATCH_DATASOURCE_URL` from `MYSQL_*`, uses
`BINGO_BATCH_BACKEND_URL=http://127.0.0.1:8091` or `:8081` as selected, binds
to `127.0.0.1:8092`, and keeps `BINGO_BATCH_SCHEDULER_ENABLED=false`. When
run outside that workflow without `JAVA_TOOL_OPTIONS`, the batch script
fallback is `-Xms128m -Xmx384m`.

### Email provider sources

For Microsoft Graph, create an Entra app registration, grant application
`Mail.Send` with admin consent, authorize mailbox access, and use the registered
tenant/client IDs and client secret. For SMTP, obtain the host, port, username,
and provider-supported password from the email provider. See
[email provider setup](deployment/aws/EMAIL_PROVIDERS.md). Do not configure
Graph as an implicit fallback for SMTP or vice versa.

### Initial Admin bootstrap

Both bootstrap modes are disabled by default. To use one, configure only the
approved identity/mode, then dispatch the deploy workflow from `release` with
`approve_initial_admin_bootstrap=true` and a UTC expiry within 60 minutes.
Email bootstrap requires `ADMIN_BOOTSTRAP_EMAILS`; legacy bootstrap requires
the identity variables and `ADMIN_BOOTSTRAP_PASSWORD`. Do not enable both.
Disable the selected mode and remove the one-time password after provisioning.
See the [Admin bootstrap guide](deployment/aws/ADMIN_BOOTSTRAP.md).

## Frontend build-time configuration

The Admin consumes `VITE_API_BASE_URL`. The public website consumes
`PUBLIC_SITE_URL`, `PUBLIC_SITE_INDEXABLE`, the `PUBLIC_ANDROID_*` and
`PUBLIC_IOS_*` values, and the `PUBLIC_SUPPORT_*` values listed above. These
are embedded in static build output and must never contain credentials,
private keys, or tokens. The website has harmless local defaults for some
optional metadata; deployment validation still requires the three public
origins and an explicit indexability boolean.

## Mobile publishing configuration

Mobile API URLs are selected in the workflow, not supplied as GitHub variables.
App IDs are environment-scoped: `test` builds use distinct test listings, and
`prod` builds keep the existing production listings.

| Branch | Environment | Backend URL | HTTP exception |
|---|---|---|---|
| `develop` | `test` | `http://api.test.bingo.bakaroo.com` | Enabled only for test builds |
| `release` | `prod` | `https://api.bingo.bakaroo.com` | Disabled |

Test and production use different Android package IDs and iOS bundle IDs, so
both apps can be installed on a device at once. Production promotion and iOS
App Store review submission remain manual and verify release-branch build
provenance.

### Mobile variables

| Variable | Required value / source | Current name status |
|---|---|---|
| `ANDROID_PACKAGE_NAME` | `test`: `test.com.bakaroo.bingo_app`; `prod`: `com.bakaroo.bingo_app` | Present by name; set the environment-specific IDs. |
| `IOS_BUNDLE_ID` | `test`: `test.com.bakaroo.bingo.bingoApp`; `prod`: `com.bakaroo.bingo.bingoApp` | Missing by name in both Environments in the last snapshot; add the matching ID to each. |
| `MOBILE_BUILD_NUMBER_BASE` | Highest uploaded build/version number for that Environment's separate app listing | Missing by name in both Environments in the last snapshot; set independently after checking each store listing. |

Each upload adds the workflow's `GITHUB_RUN_NUMBER` to the base. Keep the
resulting Android version code below `2,100,000,000`. Do not use a sample or
guess for either base; check the test and production Play/App Store histories
separately.

Set the environment-specific app IDs and verified build bases. This example
prompts for non-secret build bases instead of embedding guessed values:

```bash
set -euo pipefail
read -r -p 'Latest test app build/version code: ' TEST_MOBILE_BUILD_NUMBER_BASE
read -r -p 'Latest production app build/version code: ' PROD_MOBILE_BUILD_NUMBER_BASE
[[ "$TEST_MOBILE_BUILD_NUMBER_BASE" =~ ^[0-9]+$ ]] || { echo 'Test build base must be an integer' >&2; exit 1; }
[[ "$PROD_MOBILE_BUILD_NUMBER_BASE" =~ ^[0-9]+$ ]] || { echo 'Production build base must be an integer' >&2; exit 1; }
for environment in test prod; do
  if [[ "$environment" == test ]]; then
    android_package_name=test.com.bakaroo.bingo_app
    ios_bundle_id=test.com.bakaroo.bingo.bingoApp
    mobile_build_number_base="$TEST_MOBILE_BUILD_NUMBER_BASE"
  else
    android_package_name=com.bakaroo.bingo_app
    ios_bundle_id=com.bakaroo.bingo.bingoApp
    mobile_build_number_base="$PROD_MOBILE_BUILD_NUMBER_BASE"
  fi
  gh variable set ANDROID_PACKAGE_NAME --repo Bakaroo-Technology-Solutions/bingo-platform --env "$environment" --body "$android_package_name"
  gh variable set IOS_BUNDLE_ID --repo Bakaroo-Technology-Solutions/bingo-platform --env "$environment" --body "$ios_bundle_id"
  gh variable set MOBILE_BUILD_NUMBER_BASE --repo Bakaroo-Technology-Solutions/bingo-platform --env "$environment" --body "$mobile_build_number_base"
done
unset TEST_MOBILE_BUILD_NUMBER_BASE PROD_MOBILE_BUILD_NUMBER_BASE mobile_build_number_base
```

### Mobile signing and store secrets

Set these in both `test` and `prod`. Use the same Android upload key and Apple
distribution signing identity across the separate app listings; use separately
scoped store API/service accounts per Environment where practical.

| Secret | Source and generation |
|---|---|
| `BINGO_ANDROID_KEYSTORE_BASE64` | Base64 of the existing `deployment/mobile/signing/bingo-app.jks`; preserve the registered Play upload key. |
| `BINGO_ANDROID_KEYSTORE_PASSWORD` | `storePassword` from the ignored `deployment/mobile/signing/bingo-app.json`. |
| `BINGO_ANDROID_KEY_ALIAS` | `keyAlias` from the same ignored metadata. |
| `BINGO_ANDROID_KEY_PASSWORD` | `keyPassword` from the same ignored metadata. |
| `GOOGLE_PLAY_JSON` | Raw service-account JSON from Google Cloud; enable the Android Publisher API and grant the account the necessary app-level Play Console permissions. |
| `APPSTORE_DEPLOYER_KEY` | Raw JSON containing `key_id`, `issuer_id`, and `private_key` from an App Store Connect API key. Download the `.p8` once and protect it. |
| `BINGO_IOS_DISTRIBUTION_CERTIFICATE_BASE64` | Base64 of the password-protected Apple Distribution `.p12` containing the private key. |
| `BINGO_IOS_DISTRIBUTION_CERTIFICATE_PASSWORD` | Password chosen when exporting the `.p12`; enter it without echoing it. |
| `BINGO_IOS_PROVISIONING_PROFILE_BASE64` | Base64 of the App Store provisioning profile matching that Environment's `IOS_BUNDLE_ID`; test and production require different profiles. |
| `BINGO_IOS_KEYCHAIN_PASSWORD` | Independent random CI keychain password per Environment; generate with `openssl rand -hex 32`. It protects only the temporary runner keychain. |

Do not regenerate an Android upload key or Apple signing identity for an
update unless the corresponding store-side key/profile change has been
approved and completed. Never print credential files or commit them.
Step-by-step Apple Developer and Play Console setup and safe `gh secret set`
commands are in the [mobile store guide](deployment/mobile/README.md).

The repository still has legacy `BINGO_APP_STORE_CONNECT_KEY_ID`,
`BINGO_APP_STORE_CONNECT_ISSUER_ID`, and
`BINGO_APP_STORE_CONNECT_PRIVATE_KEY_BASE64` secret names. Current store
workflows use `APPSTORE_DEPLOYER_KEY`; the legacy three are not consumed.
Remove legacy names only after confirming no external automation uses them.

### Store account and publishing setup

The `develop` workflows upload Android and iOS test candidates using the test
API and test app IDs. The `release` workflows use the production API and
existing production app IDs after `prod` Environment approval is configured.
Each platform needs a separate test listing and production listing. The
different IDs allow both apps to remain installed on one device. Uploading a
production-configured candidate does not itself promote it to the Play
production track or submit it for App Review; those are separate manual
workflows.

**Google Play**

1. Keep the existing production Play app with package ID
   `com.bakaroo.bingo_app` and create a separate test app with package ID
   `test.com.bakaroo.bingo_app`. Package IDs must match their Environment's
   `ANDROID_PACKAGE_NAME` and cannot be changed after app creation.
2. Enroll each app in Play App Signing and register the upload certificate for
   each listing. The existing upload keystore can sign both; do not generate a
   replacement for the production app.
3. In Google Cloud, enable the Android Publisher API and create a service
   account. Invite its email in Play Console **Users and permissions** and
   grant only the app-level permissions needed for internal-track uploads.
   Use separately scoped test and production service accounts where practical.
4. Save service-account JSON in `GOOGLE_PLAY_JSON` for each Environment, with
   access to that Environment's app listing. Create the **Internal testing**
   track for both apps and add testers or configure opt-in links. Complete
   each app's listing, privacy policy, Data safety, app access, ads, target
   audience, content rating, and permission declarations. If Play Billing is
   used, configure the required products in both listings. The app targets API
   36; recheck Google Play's target API requirement before each release.

**Apple**

1. Keep the existing production App ID and App Store Connect app
   `com.bakaroo.bingo.bingoApp`. Register the separate test App ID
   `test.com.bakaroo.bingo.bingoApp` and create a second App Store Connect app
   with that bundle ID. Each must match its Environment's `IOS_BUNDLE_ID`.
2. In App Store Connect **Users and Access → Integrations**, create an API key
   with App Manager or the narrowest role that can upload TestFlight builds
   and submit releases. Download the `.p8` key once and store it as JSON in
   `APPSTORE_DEPLOYER_KEY` for each Environment. The test key must access the
   test app record; the production key must access the production record. Use
   separate API keys where practical. The JSON fields are `key_id`,
   `issuer_id`, and `private_key`.
3. Use an Apple Distribution certificate for both apps, and create a separate
   App Store provisioning profile for each bundle ID. Export the certificate
   and private key together as a password-protected `.p12`; configure the same
   certificate secrets and the matching profile in each Environment.
   TestFlight does not need tester device UDIDs. Verify the Xcode
   `DEVELOPMENT_TEAM` belongs to the team that owns both app records and
   signing assets.
4. Create an internal TestFlight group and add users who have App Store
   Connect access. External groups require Beta App Review. Complete the app
   listing, privacy disclosures, age rating, pricing/availability, support and
   privacy URLs, review contact, demo account, and reviewer instructions.

Use the mobile [store publishing runbook](deployment/mobile/README.md) for
credential preparation and non-printing `gh secret set` commands. Set
`MOBILE_BUILD_NUMBER_BASE` in each Environment to the latest build number/code
for that Environment's separate listing. Upload workflows add
`GITHUB_RUN_NUMBER`; keep the resulting Android version code below
`2,100,000,000`.

The production Android workflow promotes an already-uploaded release candidate
without rebuilding (default staged rollout is 10%). The iOS App Store workflow
submits an already-uploaded release candidate and disables automatic release
after review by default. Both verify the successful `release` upload's
application ID, backend URL, version/build number, commit, and source workflow
run ID. Keep the source run ID for the exact candidate being promoted.

| Workflow | Purpose |
|---|---|
| `.github/workflows/bingo-player-mobile-ci.yml` | Flutter validation; does not publish to a store |
| `.github/workflows/bingo-player-android-internal-testing.yml` | Build and upload candidates to Play internal testing |
| `.github/workflows/bingo-player-android-production.yml` | Manually promote the verified Android candidate |
| `.github/workflows/bingo-player-ios-testflight.yml` | Build and upload candidates to TestFlight |
| `.github/workflows/bingo-player-ios-app-store.yml` | Manually submit the verified iOS candidate for review |

Before publishing, assess whether the app's bingo, wallet, deposits, prizes,
or payouts are subject to real-money gaming rules. Obtain legal/Product
approval for target markets; publishing automation does not establish store
policy or legal compliance. Check current requirements in the official
[App Store Connect](https://developer.apple.com/help/app-store-connect/),
[TestFlight](https://developer.apple.com/help/app-store-connect/test-a-beta-version/testflight-overview),
[App Review Guidelines](https://developer.apple.com/app-store/review/guidelines/),
[Google Play Developer API](https://developers.google.com/android-publisher/getting_started),
[Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756?hl=en),
[real-money games policy](https://support.google.com/googleplay/android-developer/answer/9877032?hl=en),
and [target API requirements](https://developer.android.com/google/play/requirements/target-sdk).

## Optional Admin browser E2E configuration

This is not needed for application deployment or mobile publishing. If the
manual Admin browser E2E workflow is brought into use, create a protected
`admin-e2e` Environment and configure:

| Setting | GitHub type | Purpose |
|---|---|---|
| `ADMIN_E2E_ENABLED` | Variable | Set to `true` to enable the job. |
| `ADMIN_E2E_API_BASE_URL` | Variable | HTTPS URL of a disposable/non-production API; the workflow rejects the production API host. |
| `ADMIN_E2E_ADMIN_EMAIL` | Secret | Disposable Admin test account. |
| `ADMIN_E2E_ADMIN_PASSWORD` | Secret | Password for that account. |

The `admin-e2e` Environment was not present when checked. Local Playwright and
backend QA settings such as `BINGO_E2E_*` and `BINGO_QA_*` are test-fixture
configuration, not deployment settings; see `bingo-admin/.env.example`,
`bingo-backend/.env.qa.example`, the QA scripts, and
`application-qa.yml`. Never point QA fixtures at production.

## Safe settings inspection

These commands list names only; do not use commands or logs that print secret
values:

```bash
gh api repos/Bakaroo-Technology-Solutions/bingo-platform/actions/variables --jq '[.variables[].name]'
gh api repos/Bakaroo-Technology-Solutions/bingo-platform/actions/secrets --jq '[.secrets[].name]'
gh api repos/Bakaroo-Technology-Solutions/bingo-platform/environments/test/variables --jq '[.variables[].name]'
gh api repos/Bakaroo-Technology-Solutions/bingo-platform/environments/test/secrets --jq '[.secrets[].name]'
gh api repos/Bakaroo-Technology-Solutions/bingo-platform/environments/prod/variables --jq '[.variables[].name]'
gh api repos/Bakaroo-Technology-Solutions/bingo-platform/environments/prod/secrets --jq '[.secrets[].name]'
```

GitHub will not reveal a stored secret value. If a value must be changed, get
it from its source system or generate a new value using the relevant procedure,
then update the source system and matching GitHub Environment together.
