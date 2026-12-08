#!/usr/bin/env python3
"""Validate workflow YAML and the repository's branch/deployment trigger matrix."""

from pathlib import Path
import os
import re
import subprocess
import sys
import textwrap
import json

import yaml


ROOT = Path(__file__).resolve().parents[2]
WORKFLOWS = ROOT / ".github" / "workflows"


def load(path):
    # BaseLoader preserves GitHub's `on` key as a string instead of YAML 1.1 bool.
    value = yaml.load(path.read_text(encoding="utf-8"), Loader=yaml.BaseLoader)
    if not isinstance(value, dict) or not isinstance(value.get("on"), dict):
        raise AssertionError(f"{path.name}: expected a workflow mapping with an on trigger")
    return value


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def main():
    workflows = {path.name: load(path) for path in sorted(WORKFLOWS.glob("*.yml"))}
    deploy = workflows["deploy.yml"]
    require(set(deploy["on"]) == {"push", "workflow_dispatch"}, "web/backend deployment must support branch pushes and manual dispatch")
    require(deploy["on"]["push"].get("branches") == ["develop", "release"],
            "automatic test and production deployments must be limited to develop and release")
    require(deploy.get("concurrency", {}).get("group") == "bingo-deploy-shared-host",
            "shared-host deployments must serialize across branches")
    deploy_job = deploy["jobs"]["build-and-deploy"]
    deploy_gate = deploy_job["if"]
    for required in ("equar/bingo-platform", "github.event_name == 'push'", "workflow_dispatch",
                     "refs/heads/develop", "refs/heads/release", "confirm_production"):
        require(required in deploy_gate, f"deploy job gate is missing {required}")
    require("refs/heads/main" not in deploy_gate,
            "application deployment must promote production from release, not main")
    environment_expression = "${{ github.ref == 'refs/heads/release' && 'prod' || 'test' }}"
    require(deploy_job.get("environment") == environment_expression,
            "develop must use the test environment and release must use prod")
    for key, value in {
        "DEPLOY_ENVIRONMENT": environment_expression,
        "ALLOW_INSECURE_HTTP": "${{ github.ref == 'refs/heads/release' && 'false' || 'true' }}",
        "MYSQL_DATABASE": "${{ github.ref == 'refs/heads/release' && 'bingo' || 'bingotest' }}",
        "SERVER_PORT": "${{ github.ref == 'refs/heads/release' && '8081' || '8091' }}",
        "MYSQL_SSL_MODE": "VERIFY_IDENTITY",
        "MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL": "false",
    }.items():
        require(deploy_job["env"].get(key) == value, f"deployment environment mapping is incorrect for {key}")
    require("LIGHTSAIL_HOST" in deploy_job["env"]["DEPLOY_HOST"]
            and "LIGHTSAIL_USER" in deploy_job["env"]["DEPLOY_USER"]
            and "LIGHTSAIL_SSH_KEY_B64" in deploy_job["env"]["DEPLOY_SSH_KEY_B64"]
            and "secrets.BINGO_FLOAT_BANK_ENCRYPTION_KEY" in deploy_job["env"]["BINGO_DEPOSIT_BANK_ENCRYPTION_KEY"],
            "production deployment must use the existing Lightsail SSH settings")
    ssh_step = next(step for step in deploy_job["steps"] if step.get("name") == "Configure SSH")
    require('ssh-keyscan -T 20 -H "$DEPLOY_HOST"' in ssh_step["run"],
            "deployment must obtain the SSH host key for the existing Lightsail host")
    changes_step = next(step for step in deploy_job["steps"] if step.get("name") == "Detect affected applications")
    require("github.event.before" in changes_step["env"]["GITHUB_EVENT_BEFORE"],
            "automatic deployments must detect the complete push range")
    payout_step = next(step for step in deploy_job["steps"] if step.get("name") == "Require payouts enabled before production promotion")
    require("refs/heads/release" in payout_step.get("if", "") and "steps.changes.outputs.any" in payout_step.get("if", ""),
            "production payout gate must apply only to changed applications deployed from release")

    ci = workflows["pr-validation-pipeline.yml"]
    require(set(ci["on"]["pull_request"]["branches"]) >= {"develop", "release", "main"}, "CI must validate PRs to all promotion branches")

    admin_e2e = workflows["admin-browser-e2e.yml"]
    require(set(admin_e2e["on"]) == {"workflow_dispatch"}, "Admin browser E2E must be manually dispatched")
    admin_e2e_job = admin_e2e["jobs"]["chromium"]
    for required in ("equar/bingo-platform", "refs/heads/main", "ADMIN_E2E_ENABLED"):
        require(required in admin_e2e_job["if"], f"Admin browser E2E gate is missing {required}")
    require(admin_e2e_job["environment"] == "admin-e2e", "Admin browser E2E must use its protected disposable environment")
    require("playwright install --with-deps chromium" in str(admin_e2e_job), "Admin browser E2E must install Chromium")

    guard = workflows["branch-flow-guard.yml"]
    require(set(guard["on"]) == {"pull_request"}, "branch policy must run only as a pull_request check")
    guard_text = (WORKFLOWS / "branch-flow-guard.yml").read_text(encoding="utf-8")
    node_block = re.search(r"node <<'NODE'\n(.*?)\n\s+NODE", guard_text, re.DOTALL)
    require(node_block is not None, "branch guard must keep its executable policy cases")
    env = os.environ | {"BRANCH_POLICY_TESTS_ONLY": "1"}
    subprocess.run(["node", "-e", textwrap.dedent(node_block.group(1))], cwd=ROOT, env=env, check=True)

    production_workflows = {
        "bingo-player-android-production.yml": "bingo-app-android-production",
        "bingo-player-ios-app-store.yml": "bingo-app-ios-production",
    }
    for name, environment in production_workflows.items():
        workflow = workflows[name]
        require(set(workflow["on"]) == {"workflow_dispatch"}, f"{name}: production publication must be manually dispatched")
        job = next(iter(workflow["jobs"].values()))
        for required in ("equar/bingo-platform", "workflow_dispatch", "refs/heads/main", "confirm_production"):
            require(required in job["if"], f"{name}: production job gate is missing {required}")
        require(job["environment"] == environment, f"{name}: expected protected environment {environment}")
        require("--source-branch main" in str(job), f"{name}: provenance must be verified against main")

    for name in ("bingo-player-android-internal-testing.yml", "bingo-player-ios-testflight.yml"):
        workflow = workflows[name]
        require(set(workflow["on"]) == {"workflow_dispatch"}, f"{name}: store upload must not run on pushes or pull requests")
        job = next(iter(workflow["jobs"].values()))
        require("equar/bingo-platform" in job["if"] and "refs/heads/main" in job["if"], f"{name}: secret-bearing upload must run only from main in the canonical repository")
        expected_environment = {
            "bingo-player-android-internal-testing.yml": "bingo-app-android-internal",
            "bingo-player-ios-testflight.yml": "bingo-app-ios-testflight",
        }[name]
        require(job.get("environment") == expected_environment, f"{name}: signing credentials must be scoped to {expected_environment}")

    for name, workflow in workflows.items():
        require("pull_request_target" not in workflow["on"], f"{name}: pull_request_target is not allowed")

    launch = json.loads((ROOT / ".vscode" / "launch.json").read_text(encoding="utf-8"))
    configurations = launch["configurations"]
    require({entry["name"] for entry in configurations} == {
        "Bingo Player — Android emulator", "Bingo Player — Chrome", "Bingo Player — Windows"
    }, "VS Code must expose only the supported Player Android, Chrome, and Windows targets")
    require(all("bingo-player" in entry["program"] and "bingo-player" in entry["cwd"] for entry in configurations),
            "every VS Code Flutter launch target must resolve to bingo-player")
    by_name = {entry["name"]: entry for entry in configurations}
    require("--web-port=5180" in by_name["Bingo Player — Chrome"]["toolArgs"],
            "Player Chrome launch must retain its configured development port")
    require("deviceId" not in by_name["Bingo Player — Android emulator"]
            and by_name["Bingo Player — Windows"]["deviceId"] == "windows",
            "Player Android emulator and Windows launches must remain selectable")

    component_runner = (ROOT / "scripts/ci/run-component-checks.mjs").read_text(encoding="utf-8")
    hook = (ROOT / "scripts/hooks/Invoke-BingoGitChecks.ps1").read_text(encoding="utf-8")
    require("case 'deployment': runDeployment()" in component_runner and "terraform" not in component_runner.lower(),
            "deployment checks must not require Terraform")
    require("deployment/(aws|mobile)" in hook and "validate-application-deployment" in hook,
            "deployment changes must map to deployment checks in local hooks")

    print(f"Validated YAML for {len(workflows)} workflows, promotion policy, Player launch targets, and deployment mappings.")


if __name__ == "__main__":
    try:
        main()
    except (AssertionError, KeyError, yaml.YAMLError) as error:
        print(f"Workflow validation failed: {error}", file=sys.stderr)
        raise SystemExit(1)
