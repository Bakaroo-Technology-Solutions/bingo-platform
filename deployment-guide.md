# Deployment and Environment Guide

This guide is the environment and routing index for the platform. Follow the
[branch promotion and deployment policy](.github/BRANCH-AND-DEPLOYMENT-POLICY.md)
and the linked component runbooks before deploying. A configured workflow or
environment name is not proof that GitHub approvals, branch restrictions, or
secrets are configured correctly.

## Environment map

| Environment | Database target | Backend | Admin | Website |
|---|---|---|---|---|
| Windows local development | `localhost:3306/bingo` | `dev`, `localhost:8080` | `localhost:5173` | `localhost:4321` |
| Guarded local functional QA | `bingo_qa_test` through the guarded QA profile | `qa` (`local-functional` lane), `127.0.0.1:8080` | `127.0.0.1:5174` | Not part of the guarded Admin/Player backend run |
| macOS/Linux local launcher | `localhost:3307/bingotest` | `dev`, `localhost:8080` | `localhost:3000` | Separate application |
| Hosted test (`develop`) | `bingotest` on MySQL `:3306` | Backend deployment blocked until a separately isolated QA datasource and guarded `qa` lane are provisioned | `https://admin.test.bingo.bakaroo.com` | `https://test.bingo.bakaroo.com` |
| Hosted production (`release`) | `bingo` on MySQL `:3306` | `prod` profile, loopback `:8081` behind Nginx | `https://admin.bingo.bakaroo.com` | `https://bingo.bakaroo.com` |

Hosted API origins are `https://api.test.bingo.bakaroo.com` for test and
`https://api.bingo.bakaroo.com` for production. The hosted backend binds to
loopback and is reached through the matching HTTPS Nginx virtual host. Do not
confuse a local schema name with a hosted database: local `bingo` is not the
production `bingo` database.

## Windows local development

Use the development database and backend launcher from the repository root:

```powershell
.\scripts\Start-BingoBackendLocal.ps1
```

It explicitly selects profile `dev`, `localhost:3306/bingo`, and backend port
8080; it does not start MySQL. The effective target can be inspected without
starting Spring by adding `-ShowEffectiveConfig`.

In another terminal, start Admin in `bingo-admin`:

```powershell
npm ci
npm run dev -- --host 127.0.0.1 --port 5173 --strictPort
```

Set `VITE_API_BASE_URL=http://localhost:8080` in ignored
`bingo-admin/.env.local`. Vite's normal development port is 5173; pin it with
`--strictPort` when the expected origin matters. The public website is a
separate Astro application; from `bingo-website`, run `npm ci` and
`npm run dev -- --host 127.0.0.1 --port 4321 --strictPort`.

Player and Gateway are separate clients. The Player launcher uses the local
backend at port 8080 (Android uses ADB reverse forwarding). The Gateway
`devDebug` flavor defaults to `http://10.0.2.2:8080` from an Android
emulator; it has no runtime backend URL override. See the [Player guide](bingo-player/README.md)
and [Payment Gateway guide](bingo-payment-gateway/README.md).

For local email workflows, the backend guide describes the loopback Mailpit
SMTP sink (`127.0.0.1:1025`) and inbox (`127.0.0.1:8025`). Mailpit is optional
and captures locally; it does not relay messages.

## Guarded local functional QA

Functional QA is isolated from ordinary development. The backend launcher
requires a source-bound parent QA run, current readiness evidence, and verified
process ownership before reuse, restart, or stop. Use the existing lifecycle
script; do not start a QA backend directly with Maven or Java:

```powershell
.\scripts\qa\Start-AndroidTestBackend.ps1 -RunId <QA_PLATFORM_RUN_ID>
```

If a previous listener must be restarted, first positively identify its QA run
and supply that exact value as `-RestartOwnedRunId`; never stop an unrelated
listener. The guarded database target is `bingo_qa_test`, not `bingo`. Admin
for this runtime is started separately by
`scripts\qa\Start-AdminAgainstIsolatedBackend.ps1` and binds only to
`127.0.0.1:5174`. The launcher and
[platform E2E runbook](docs/qa/platform-e2e-runbook.md) enforce the current
source, readiness, database, and identity checks.

Keep the QA schemas distinct:

- `bingo_qa` is persistent and read-only for QA comparison.
- `bingo_qa_test` is the guarded functional QA database.
- `bingo_qa_maven_test` is disposable Maven integration-test storage only.

Verify database host, schema, account, grants, profile, migrations, and the
guard before execution. Never reset, migrate, drop, or repair a persistent QA
schema without the documented preservation procedure and explicit approval.
The historical V22-to-V40 schema runbook is not current migration
authorization; see the [QA index](docs/qa/README.md).

## Alternate macOS/Linux local workflow

`./deployment/deploy-local.sh` is a distinct workflow, not the Windows local
development target above. It requires the existing `bingotest` schema on
`localhost:3307`, starts the `dev` backend on port 8080 bound to `0.0.0.0` by
default, and serves Admin on loopback port 3000. Before a normal launch it
stops existing listeners on ports 8080 and 3000; `--check` only checks
prerequisites and availability. Keep MySQL running and use a trusted private
LAN if physical devices need backend access. Restrict the backend to loopback
with `LOCAL_BACKEND_BIND_ADDRESS=127.0.0.1` when LAN access is not intended.
Consult the [deployment operations runbook](deployment/README.md) and
[mobile local-install guide](deployment/mobile/README.md) before using it.

## Hosted deployment lanes

The deployment workflow is restricted to the canonical repository:

| Branch | Lane | Database | Backend port | Backend host path | Static host path |
|---|---|---|---:|---|---|
| `develop` | Test | `bingotest` | 8091 | `/opt/bingotest` | `/var/www/bingotest` |
| `release` | Production | `bingo` | 8081 | `/opt/bingo` | `/var/www/bingo` |

The hosted backend uses the `prod` Spring profile in both lanes, with
Flyway-managed schema changes and Hibernate `validate`. Database transport
must use `MYSQL_SSL_MODE=VERIFY_IDENTITY` and
`MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL=false`. The deployment workflow runs the
backend integration, Admin, website, and dependency checks before deployment.
It serializes deployments because test and production share host-level
resources.

The public origins are:

| Lane | Website | Admin | API |
|---|---|---|---|
| Test | `https://test.bingo.bakaroo.com` | `https://admin.test.bingo.bakaroo.com` | `https://api.test.bingo.bakaroo.com` |
| Production | `https://bingo.bakaroo.com` | `https://admin.bingo.bakaroo.com` | `https://api.bingo.bakaroo.com` |

Environment variables `PUBLIC_SITE_URL`, `ADMIN_PUBLIC_URL`, and
`VITE_API_BASE_URL` must match the selected lane. Backend CORS, WebSocket
origins, and activation URLs must also match the frontend origins. Production
Player and Gateway API builds use the production API; test builds use the test
API. See the [branch policy](.github/BRANCH-AND-DEPLOYMENT-POLICY.md),
[operations runbook](deployment/README.md), [Player release guide](deployment/mobile/README.md),
and [Gateway release guide](bingo-payment-gateway/README.md) for controlled
publishing and host operations.

The `develop` lane is test-only. `release` deploys production; a workflow
environment label is not an approval gate by itself. The current repository
policy records missing environment protection and branch-check settings as
release blockers. Verify required reviewers, self-review prevention,
deployment branch restrictions, rulesets, and required checks in GitHub before
relying on them. Do not deploy from feature branches, tags, or pull-request
events.

## Configuration and secret handling

- Keep local backend secrets and credentials only in the ignored
  `bingo-backend/.env`; use `.env.example` as the key inventory. Never commit
  JWT secrets, database passwords, deposit-encryption keys, or provider
  credentials.
- Keep isolated functional-QA configuration and protected verifier material
  in the approved ignored/local stores defined by
  `.github/instructions/qa-common.instructions.md` and the QA runbook. Never
  copy verifier credentials into a backend process or reports.
- Hosted backend settings belong in the `test` or `prod` GitHub Environment.
  Supply only the approved environment-specific database account and required
  secrets. Keep SMTP/Graph or FCM credentials scoped to the lane that uses
  them; do not configure both email providers as fallback.
- Admin's `VITE_API_BASE_URL` is a public build-time API origin, not a secret.
- Website release links, support channels, and indexing are public settings.
  Keep the site non-indexable and platform destinations unavailable until the
  corresponding public release is approved. Use only approved support
  contacts and destinations; see the [website guide](bingo-website/README.md).
- Do not enable financial posting, real provider settlement, or live external
  delivery to make a local or test workflow pass.

## Release controls

Pull requests promote `feature/fix -> develop -> release -> main` under the
[branch policy](.github/BRANCH-AND-DEPLOYMENT-POLICY.md). CI validation and
deployment are separate. Production Android/iOS promotion is manual and
requires verified release-branch upload provenance and the documented
confirmation input; actual GitHub Environment approval must be configured
independently. Do not create or replace production signing keys.

For exact backend, Admin, website, Player, Gateway, and infrastructure checks,
follow the component READMEs and runbooks linked above. Preserve run-bound QA,
financial, security, and release evidence; historical PASS results are not
current certification.