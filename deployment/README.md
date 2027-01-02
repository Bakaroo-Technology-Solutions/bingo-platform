# Application deployment runbook

## Local backend and Admin frontend (macOS/Linux)

Run `./deployment/deploy-local.sh` from the repository root. It packages the
backend, installs Admin dependencies with `npm ci`, starts the backend with the
`dev` profile, waits for its health endpoint, and serves Admin through Vite.
Backend is at <http://localhost:8080> and Admin at <http://localhost:3000>.
Before building, the launcher stops existing TCP listeners on ports **8080**
and **3000**, first with SIGTERM and then SIGKILL if needed. It fails with a
clear error if a listener requires administrator privileges. MySQL on 3307
is left running. Ctrl+C stops both services and their child processes.

Prerequisites: Java 25+, Maven 3.9+, Node >=22.13.0 <23, npm 10+, Python 3, lsof,
and MySQL already running on host port **3307** (Docker mapping `3307:3306`). Copy
`bingo-backend/.env.example` to `bingo-backend/.env` if needed, then configure
`SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, and a private
`JWT_SECRET` of at least 32 UTF-8 bytes. Also configure
`BINGO_DEPOSIT_BANK_ENCRYPTION_KEY` using a stable Base64-encoded 32-byte key
for deposit receiving accounts. The `bingotest` schema must already exist and
the configured local account needs permission to run Flyway migrations. The
launcher reads database credentials from `.env` rather than putting them in
Java command-line arguments. Startup applies
pending migrations; Maven database tests are skipped. The launcher pins the
database to `localhost:3307/bingotest` and Admin to the local API even when other
targets are configured in environment files. The backend binds to `0.0.0.0`
for local mobile-device access; Admin remains on loopback. Use a trusted private
LAN and allow the backend through macOS Firewall. To restrict backend access to
this computer, start it with `LOCAL_BACKEND_BIND_ADDRESS=127.0.0.1`. Follow the
[local mobile installation instructions](mobile/README.md#local-backend-installations).

Use `./deployment/deploy-local.sh --check` to check prerequisites, MySQL TCP
connectivity, and available application ports without starting services or stopping existing listeners.
This does not validate database credentials or the schema. Local email flows
also need an SMTP sink such as Mailpit on port 1025 (inbox on port 8025).
Development account seeding remains controlled by `APP_DEV_SEED_ENABLED` in
the backend environment file. This launcher serves the Admin frontend;
the public marketing website and Flutter Player are separate applications.

`frontend-local.sh qa|prod` serves Admin against a hosted API;
`deployment/aws/*` and `deployment/admin/deploy-admin.sh` deploy to remote
hosts. The legacy `deploy-all.sh` references the removed
`deployment/backend/deploy-backend.sh`; use the local launcher above for local
work and the GitHub workflow below for hosted deployments.

Hosted test backend deployment is temporarily blocked: its legacy launcher
selects the production Spring profile. Restore it only after migrating and
verifying an isolated QA configuration. GitHub's protected `test` Environment
remains an approval boundary, not a Spring profile.

This file covers deployment operations only. The canonical
[deployment guide](../deployment-guide.md) is the source of truth for branch
mapping, public URLs, ports, schemas, host paths, Environment variables and
secrets, and mobile publishing configuration.

## Before the first deployment

1. Review the canonical guide and provision the shared host, per-environment
   backend/frontend layout, MySQL schemas/accounts, DNS, Nginx, and production
   TLS out of band. Application deployment does not provision infrastructure,
   configure DNS/firewall rules, install Nginx, or run Terraform.
2. Install test and production Nginx configurations separately using
   `deployment/aws/setup-test-web-host.sh` and
   `deployment/aws/setup-web-host.sh`. Both setup scripts use Certbot to issue
   separate certificates for their three public hosts, validate HTTPS health
   endpoints, and restore the previous Bingo Nginx configuration if setup
   fails. Before running the test setup, point all three test DNS records to
   the host and allow inbound HTTP/HTTPS for ACME validation and application
   traffic.
3. Configure the `test` and `prod` GitHub Environments, including required
   values and secrets. Restrict each Environment to its intended deployment
   branch and configure independent production approval before relying on a
   release gate.
4. Require the repository's PR validation checks before promoting code. The
   deploy package step does not run backend tests.

### Recreate an empty production database

The backend deployment does not create database/catalogs; Flyway creates tables
after the existing `bingo` database is reachable. If the production database is
absent, `python3 deployment/aws/provision-production-database.py` performs a
read-only connection check using the ignored `deployment/resources.txt` file.
Before using it, configure the file with the production `db url`, `db port`,
`db username`, and `db password`; a separate privileged `db bootstrap username`
and `db bootstrap password`; the explicit `db app account host`; and the
trusted `production db host`, `production db port`, `production db app username`,
and `production db app account host`. Those production values must match the
runtime database target and application account. The URL may name only the
`bingo` schema. The bootstrap account needs permission to create the database
and grant schema privileges; the application account must be a separate,
pre-created MySQL account.

To create `bingo` if absent and grant the explicit application account
privileges scoped to that database, run:

```sh
python3 deployment/aws/provision-production-database.py --apply --confirm-production
```

The script never drops a database or its data. It requires the EC2 host key to
be present in `~/.ssh/known_hosts`, ignores ambient MySQL option and login-path
files, uses TLS identity verification for RDS, and streams a temporary MySQL
client configuration over the pinned SSH connection. It verifies the explicit
schema grant and then tests connectivity with the application credentials.
After provisioning, deploy the backend from `release` to apply Flyway
migrations. Do not use the test ref or `bingotest` for this production
operation.

## Deployment operation

`.github/workflows/deploy.yml` automatically deploys production after pushes to
`release`. Test application deployment is available only by manually dispatching
the workflow from `develop`; merging to `develop` does not deploy or activate the
test environment. A manual production dispatch requires explicit confirmation. The workflow serializes
deployments because both lanes share host-level resources and selects only
affected server applications. Documentation and mobile-only changes do not
deploy server applications.

The workflow establishes strict SSH host checking from a runner-local
`known_hosts` file, transfers artifacts into private temporary staging
directories, and removes those artifacts during cleanup. The SSH deployment
account requires passwordless `sudo`. The workflow does not alter Nginx or
certificates or create DB users/grants. Before any production backend
deployment can repair Flyway history or start the new backend, it creates a
TLS-verified, compressed dump of the `bingo` database at
`/var/backups/bingo/mysql/` and verifies the gzip stream and SHA-256 checksum.
The dump and checksum are root-only; deployment stops if the backup cannot be
created or verified. These host-local backups are not automatically pruned, so
copy them to independently secured storage and manage retention there.
For a manual backend rollout from a trusted host when production settings are
already installed on the server, `DEPLOY_REUSE_REMOTE_ENV=true` preserves the
remote environment file and updates only the deployment-managed APK settings;
the normal Flyway preflight, health check, and rollback safeguards still run.
Administrator bootstrap is disabled on normal restarts and requires a
separately approved one-time deployment on an empty database. Configure its
recipient and authorization evidence only as described in the
[Admin bootstrap runbook](aws/ADMIN_BOOTSTRAP.md); do not leave bootstrap or
recovery controls enabled for ordinary deployments.
Test API, Admin, website, CORS, WebSocket, and mobile publishing URLs must use
HTTPS. After the test certificate and Nginx vhosts are installed and verified,
update the `test` GitHub Environment URL/origin variables to their HTTPS
origins before deploying applications or publishing test mobile builds.

## Monitor CPU and memory during a game

To sample host CPU/RAM and the backend service's CPU/RSS while running a
high-load game, use the SSH monitor from a trusted workstation:

```sh
BINGO_SERVER_SSH_KEY="$HOME/.ssh/bingo-server.pem" \
  bash deployment/aws/monitor-server.sh ubuntu@YOUR_SERVER 5 bingo-backend
```

Use an SSH host alias instead of `ubuntu@YOUR_SERVER` if configured. The key
argument is optional when SSH agent or `~/.ssh/config` already provides it.
Production uses `bingo-backend`; the test service is `bingo-backend-test`.
Press Ctrl+C to stop. The script prints readings every five seconds and saves
the raw CSV under `$TMPDIR` (or `/tmp`); pass a fourth argument to choose a
different CSV path. It requires a pinned server host key, uses only SSH plus
standard Ubuntu `/proc` and `systemctl` metrics, and does not install agents or
change the server.

## CloudWatch Agent

`aws/cloudwatch-agent-production.json` is for the production host only. Apply
it to `/opt/bingo`; do not install or start the CloudWatch Agent for the test
host at `/opt/bingotest`. The backend log source is
`/opt/bingo/logs/bingo-backend.log`.

## Verification and recovery

Follow the deployment run's health checks and inspect sanitized systemd logs
for backend, batch, Admin, and website failures. Backend promotion is guarded
by Flyway history checks. Failed application health checks may restore a
previous backend artifact only when the prior artifact was healthy and the
database schema did not advance; database migrations are never automatically
rolled back. Restore a pre-migration database dump only through a deliberate
recovery procedure after assessing writes made since the backup.
Frontend backups are retained for recovery. Fix the cause and redeploy through
the normal reviewed branch workflow rather than manually changing live files.

For store account creation, signing credentials, and direct-share Player
packages, see the [mobile publishing runbook](mobile/README.md). The canonical
guide remains authoritative for all mobile app IDs, backend URLs, build
variables, and required secret names.
