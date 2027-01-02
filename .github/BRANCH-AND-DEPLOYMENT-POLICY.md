# Branch promotion and deployment policy

## Promotion and trigger matrix

| Action | Allowed source/context | Result |
| --- | --- | --- |
| Pull request to `develop` | Any non-protected feature/fix branch, including a fork | Allowed by Branch Promotion Policy; PR Validation Pipeline runs |
| Pull request to `release` | `Bakaroo-Technology-Solutions/bingo-platform:develop` only | Allowed; PR Validation Pipeline runs |
| Pull request to `main` | `Bakaroo-Technology-Solutions/bingo-platform:release` only | Allowed; PR Validation Pipeline runs |
| Pull request to any other target | No promotion policy applies | No release/deployment effect |
| Web/backend deployment from `develop` | Manual dispatch from `develop` in the canonical repository | Test environment only; never production; merging to `develop` does not deploy |
| Web/backend deployment from `release` | Canonical repository push or dispatch from `release` | Uses `prod`; GitHub currently does not enforce an Environment approval (release blocker) |
| Web/backend deployment from another branch, tag, or PR event | Not allowed | No deployment job |
| Android internal testing / iOS TestFlight upload | Push or manual dispatch from `develop` or `release` in the canonical repository | `develop` uses `test` and the test API; `release` uses `prod` and the production API. `prod` approval is intended but is not currently enforced. |
| Android production / iOS App Store submission | Manual dispatch from `release`, `confirm_production=true` | `prod` Environment approval is intended but is not currently enforced; provenance must be from a successful release-branch upload |

CI validation is separate from deployment. `PR Validation Pipeline` runs backend, Admin, website, and repository OSV checks against PRs to `develop`, `release`, and `main`; deployment-script validation runs for PRs that touch deployment-related files. `deploy.yml` responds to `release` pushes for automatic production deployment and to explicit dispatches from `develop` or confirmed dispatches from `release`; it never deploys from pull requests. Merging to `develop` does not activate or deploy the test environment. Before deployment, it independently requires backend integration tests against disposable MySQL (including Flyway and OpenAPI checks), Admin lint/tests/typecheck/build, website checks/build, and the repository OSV dependency scan. This keeps actual deployments out of PR readiness while validating code and deployment scripts before merge, then repeating acceptance checks before deploy. The backend deployment script keeps its Flyway compatibility preflight, failed-migration refusal, health checks, and schema-aware rollback behavior. Frontend deployment keeps URL preflight and backup directories. Keep these scripts as part of the deployment path.

## GitHub settings required outside workflow YAML

Configure repository rulesets/branch protection for `develop`, `release`, and `main`:

- Require pull requests; prohibit direct pushes, force pushes, and branch deletion. Do not grant bypass to admins or automation accounts except a separately reviewed break-glass process.
- Require the `Branch Promotion Policy` check and component/dependency checks, including backend, Admin, website, Player, Gateway, and OSV. Require at least one independent approval, dismiss stale approvals after new commits, and require approval of the most recent push.
- Apply the same protections to administrators and require conversation resolution. Limit who can modify rulesets and workflow files.
- Protect `.github/workflows/**`, deployment scripts, and this policy document with `CODEOWNERS` review from maintainers responsible for release/security policy.

Configure GitHub Environments:

- `test`: allow deployments from `develop` only; application deployment is manual from the Actions workflow. Scope test-only deployment/store credentials and variables here. Mobile internal-testing uploads are separate workflows and may still run automatically.
- `prod`: allow deployments from `release` only; require an Environment reviewer, enable prevention of self-review, and disable administrator bypass where available. Store production deployment/store secrets only in this Environment, not as repository-wide secrets.
- `admin-e2e`: allow `main` only; require an independent reviewer, prevent self-review, and scope the non-production Admin test account and API URL to this Environment.

The workflows request these Environment names; they do not prove that the Environments exist or that their protection rules and secrets are configured. The currently inspected branch ruleset requires only `Branch Promotion Policy`: it does not require independent review, stale-review dismissal, approval of the latest push, or the component/dependency check contexts. The `test` and `prod` Environments have no deployment branch restrictions or protection rules, so `prod` does not pause for approval. These missing repository settings are release blockers; the workflow gates do not replace authorization controls. In **Settings → Environments**, allow `develop` for `test` and `release` for `prod`; require an eligible reviewer and prevent self-review for `prod`. In the branch ruleset, require the component/dependency checks, an independent approval, stale-review dismissal, and approval of the latest push. For Graph email, check the deployment Environment's `APP_EMAIL_PROVIDER` and `APP_EMAIL_FROM` variables and, when provider is `graph`, the presence of `MICROSOFT_GRAPH_TENANT_ID`, `MICROSOFT_GRAPH_CLIENT_ID`, and `MICROSOFT_GRAPH_CLIENT_SECRET` secrets. Check names/presence only; never reveal secret values. If provider is `smtp`, verify `SPRING_MAIL_USERNAME` and `SPRING_MAIL_PASSWORD` instead. Do not configure both providers as a fallback.

The backend runs idempotent Admin email bootstrap on both deployment lanes. Configure each Environment's `ADMIN_BOOTSTRAP_EMAILS` variable with its intended comma-separated recipients. Missing accounts receive a password-setup email; existing email identities are skipped. This does not bypass the production Environment approval required for release deployments.

The browser E2E workflow requires `ADMIN_E2E_ENABLED=true`, `ADMIN_E2E_API_BASE_URL`, `ADMIN_E2E_ADMIN_EMAIL`, and `ADMIN_E2E_ADMIN_PASSWORD` in `admin-e2e`; the workflow rejects the production API host. The `admin-e2e` Environment was not present when checked and is optional for deployments. Both `test` and `prod` need the Android signing secrets, `GOOGLE_PLAY_JSON`, Apple signing secrets, and `APPSTORE_DEPLOYER_KEY`; environment-scoped values are exposed only after the referenced Environment's protection rules pass.

The backend and mobile production-candidate jobs use the protected `prod` Environment on `release`. Android production promotion and iOS App Store submission remain manual (`workflow_dispatch`), require `confirm_production=true`, and verify successful candidate-upload provenance from `release`.

The backend deployment validator requires database connection policy explicitly: both `test` and `prod` require `MYSQL_SSL_MODE=VERIFY_IDENTITY` and `MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL=false`. Missing or mismatched values stop deployment instead of being defaulted or silently replaced.


GitHub Environment reviewers, deployment branch policies, repository rulesets, bypass rights, and secret scoping are repository settings; workflow YAML can request an Environment but cannot create or guarantee those settings. Verify the settings after applying this policy. Protect the default branch and ensure changes to these workflow files themselves require review.

## Local validation

Run `python3 scripts/ci/validate-github-workflows.py` to parse every workflow and assert the production/deployment trigger matrix. The branch guard workflow includes source/target policy cases and is exercised by its `BRANCH_POLICY_TESTS_ONLY=1` mode when extracting/running the embedded Node check.
