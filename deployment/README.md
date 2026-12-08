# Application deployment runbook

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

## Deployment operation

`.github/workflows/deploy.yml` deploys application changes after pushes to the
deployment branches. A manual dispatch is available for a test redeployment;
production dispatch requires explicit confirmation. The workflow serializes
deployments because both lanes share host-level resources and selects only
affected server applications. Documentation and mobile-only changes do not
deploy server applications.

The workflow establishes strict SSH host checking from a runner-local
`known_hosts` file, transfers artifacts into private temporary staging
directories, and removes those artifacts during cleanup. The SSH deployment
account requires passwordless `sudo`. The workflow does not alter Nginx or
certificates, and it does not migrate database data or create DB users/grants.
Test API, Admin, website, CORS, WebSocket, and mobile publishing URLs must use
HTTPS. After the test certificate and Nginx vhosts are installed and verified,
update the `test` GitHub Environment URL/origin variables to their HTTPS
origins before deploying applications or publishing test mobile builds.

## Verification and recovery

Follow the deployment run's health checks and inspect sanitized systemd logs
for backend, batch, Admin, and website failures. Backend promotion is guarded
by Flyway history checks. Failed application health checks may restore a
previous backend artifact only when the prior artifact was healthy and the
database schema did not advance; database migrations are never automatically
rolled back. Take an appropriate database snapshot before risky migrations.
Frontend backups are retained for recovery. Fix the cause and redeploy through
the normal reviewed branch workflow rather than manually changing live files.

For store account creation, signing credentials, and direct-share Player
packages, see the [mobile publishing runbook](mobile/README.md). The canonical
guide remains authoritative for all mobile app IDs, backend URLs, build
variables, and required secret names.
