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
    require(set(deploy["on"]) == {"push", "workflow_dispatch"},
            "deployment workflow must support pushes and manual dispatch, but not run on PRs")
    require(deploy["on"]["push"].get("branches") == ["release"],
            "automatic deployments must be limited to production pushes on release")
    concurrency_group = deploy.get("concurrency", {}).get("group", "")
    require(concurrency_group == "bingo-deploy-shared-host",
            "shared-host deployments must serialize across branches")
    detect_job = deploy["jobs"]["detect-changes"]
    require("github.event_name == 'workflow_dispatch'" in detect_job.get("if", "")
            and "github.ref == 'refs/heads/develop'" in detect_job.get("if", ""),
            "test deployment from develop must require a manual workflow dispatch")
    require("environment" not in detect_job and "env" not in detect_job,
            "change detection must run without deployment environments or secrets")
    changes_step = next(step for step in detect_job["steps"] if step.get("name") == "Detect affected applications")
    require("github.event.before" in changes_step["env"]["GITHUB_EVENT_BEFORE"],
            "automatic deployments must detect the complete push range")
    require(detect_job.get("outputs", {}).get("any") == "${{ steps.changes.outputs.any }}",
            "change detection must expose whether any application needs deployment")

    deploy_job = deploy["jobs"]["build-and-deploy"]
    validation_job = deploy["jobs"]["predeployment-validation"]
    require(validation_job.get("needs") == "detect-changes"
            and validation_job.get("if") == "needs.detect-changes.outputs.any == 'true'",
            "deployment acceptance validation must run only after application changes are identified")
    validation_steps = {step.get("name"): step for step in validation_job.get("steps", [])}
    for required_step in (
        "Configure disposable MySQL and restrict test account",
        "Run backend integration tests, Flyway migrations, and OpenAPI contract checks",
        "Run Admin tests, lint, dependency audit, and production build",
        "Run website validation, dependency audit, and production build",
    ):
        require(required_step in validation_steps,
                f"deployment acceptance validation is missing {required_step}")
    require("bingo_qa_maven_test" in str(validation_job)
            and "bingo_qa_maven_runner" in str(validation_job),
            "deployment integration tests must use the disposable, schema-scoped MySQL account")
    dependency_scan = deploy["jobs"]["dependency-scan"]
    require("osv-scanner-action" in dependency_scan.get("uses", "")
            and "--recursive" in dependency_scan.get("with", {}).get("scan-args", ""),
            "deployment must pass the repository dependency scan")
    require("needs.detect-changes.result == 'success'" in dependency_scan.get("if", "")
            and "needs.detect-changes.outputs.any == 'true'" in dependency_scan.get("if", ""),
            "deployment dependency scanning must run only for detected application changes")
    require({"predeployment-validation", "dependency-scan"}.issubset(
        set(deploy["jobs"]["build-and-deploy"].get("needs", []))),
        "deployment must depend on acceptance tests and dependency scanning")
    deploy_gate = deploy_job["if"]
    for required in ("Bakaroo-Technology-Solutions/bingo-platform", "github.event_name == 'push'", "workflow_dispatch",
                     "refs/heads/develop", "refs/heads/release", "confirm_production"):
        require(required in deploy_gate, f"deploy job gate is missing {required}")
    require("pull_request" not in deploy_gate
            and "pull_request" not in detect_job.get("if", ""),
            "deployment and change detection must never run for pull requests")
    require("refs/heads/main" not in deploy_gate,
            "application deployment must promote production from release, not main")
    require("needs.detect-changes.outputs.any == 'true'" in deploy_gate,
            "deployment must be skipped when change detection finds no application changes")
    environment_expression = "${{ github.ref == 'refs/heads/release' && 'prod' || 'test' }}"
    require(deploy_job.get("environment") == environment_expression,
            "develop must use the test environment and release must use prod")
    require(not any("secrets." in str(value) for value in deploy_job.get("env", {}).values()),
            "deployment secrets must not be exposed to build and validation commands")
    for step_name in ("Configure SSH", "Validate deployment configuration", "Deploy backend"):
        step = next(step for step in deploy_job["steps"] if step.get("name") == step_name)
        require(any("secrets." in str(value) for value in step.get("env", {}).values()),
                f"{step_name} must receive only its required deployment secrets at step scope")
    trusted_ref_step = next(step for step in deploy_job["steps"] if step.get("name") == "Verify trusted deployment ref")
    require("Bakaroo-Technology-Solutions/bingo-platform" in trusted_ref_step["run"],
            "trusted deployment refs must be checked against the canonical repository")
    for key, value in {
        "DEPLOY_ENVIRONMENT": "${{ github.ref == 'refs/heads/release' && 'prod' || 'qa' }}",
        "MYSQL_DATABASE": "${{ github.ref == 'refs/heads/release' && 'bingo' || 'bingotest' }}",
        "SERVER_PORT": "${{ github.ref == 'refs/heads/release' && '8081' || '8091' }}",
        "MYSQL_SSL_MODE": "VERIFY_IDENTITY",
        "MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL": "false",
    }.items():
        require(deploy_job["env"].get(key) == value,
                f"deployment environment mapping is incorrect for {key}")
    ssh_step = next(step for step in deploy_job["steps"] if step.get("name") == "Configure SSH")
    ssh_env = ssh_step.get("env", {})
    config_step = next(step for step in deploy_job["steps"]
                       if step.get("name") == "Validate deployment configuration")
    config_env = config_step.get("env", {})
    require("LIGHTSAIL_HOST" in ssh_env["DEPLOY_HOST"]
            and "LIGHTSAIL_USER" in ssh_env["DEPLOY_USER"]
            and "LIGHTSAIL_SSH_KEY_B64" in ssh_env["DEPLOY_SSH_KEY_B64"]
            and "secrets.BINGO_FLOAT_BANK_ENCRYPTION_KEY" in config_env["BINGO_DEPOSIT_BANK_ENCRYPTION_KEY"],
            "production deployment must use the existing Lightsail SSH settings")
    require('ssh-keyscan -T 20 -H "$DEPLOY_HOST"' in ssh_step["run"],
            "deployment must obtain the SSH host key for the existing Lightsail host")
    require("APP_GAME_PAYOUTS_ENABLED" not in deploy_job["env"]
            and not any(step.get("name") == "Require payouts enabled before production promotion"
                        for step in deploy_job["steps"]),
            "payout enablement must be managed by the Admin policy, not deployment configuration")

    ci = workflows["pr-validation-pipeline.yml"]
    require(set(ci["on"]["pull_request"]["branches"]) >= {"develop", "release", "main"}, "CI must validate PRs to all promotion branches")
    pr_dependency_scan = ci["jobs"]["dependency-scan"]
    require("osv-scanner-action" in pr_dependency_scan.get("uses", "")
            and "if" not in pr_dependency_scan,
            "PR validation must scan dependencies for every pull request")

    player_ci = workflows["bingo-player-mobile-ci.yml"]
    require(set(player_ci["on"]["pull_request"].get("branches", [])) >= {"develop", "release", "main"}
            and "paths" not in player_ci["on"]["pull_request"],
            "Player CI must produce required checks for every protected-branch PR")
    gateway_ci = workflows["bingo-payment-gateway-ci.yml"]
    require("paths" not in gateway_ci["on"]["pull_request"],
            "Gateway CI must produce required checks for every protected-branch PR")
    require("Emulator instrumentation for QA gateway startup and persistence"
            in gateway_ci["jobs"]["instrumentation"].get("name", "")
            and ":app:connectedQaDebugAndroidTest"
            in str(gateway_ci["jobs"]["instrumentation"]),
            "Gateway CI must run QA flavor emulator instrumentation")

    admin_e2e = workflows["admin-browser-e2e.yml"]
    require(set(admin_e2e["on"]) == {"workflow_dispatch"}, "Admin browser E2E must be manually dispatched")
    admin_e2e_job = admin_e2e["jobs"]["chromium"]
    for required in ("Bakaroo-Technology-Solutions/bingo-platform", "refs/heads/main", "ADMIN_E2E_ENABLED"):
        require(required in admin_e2e_job["if"], f"Admin browser E2E gate is missing {required}")
    require(admin_e2e_job["environment"] == "admin-e2e", "Admin browser E2E must use its protected disposable environment")
    require("playwright install --with-deps chromium" in str(admin_e2e_job), "Admin browser E2E must install Chromium")

    guard = workflows["branch-flow-guard.yml"]
    require(set(guard["on"]) == {"pull_request"}, "branch policy must run only as a pull_request check")
    guard_text = (WORKFLOWS / "branch-flow-guard.yml").read_text(encoding="utf-8")
    require("const repository = 'Bakaroo-Technology-Solutions/bingo-platform';" in guard_text,
            "branch promotion policy must recognize the canonical repository")
    node_block = re.search(r"node <<'NODE'\n(.*?)\n\s+NODE", guard_text, re.DOTALL)
    require(node_block is not None, "branch guard must keep its executable policy cases")
    env = os.environ | {"BRANCH_POLICY_TESTS_ONLY": "1"}
    subprocess.run(["node", "-e", textwrap.dedent(node_block.group(1))], cwd=ROOT, env=env, check=True)

    production_workflows = (
        "bingo-player-android-production.yml",
        "bingo-player-ios-app-store.yml",
    )
    for name in production_workflows:
        workflow = workflows[name]
        require(set(workflow["on"]) == {"workflow_dispatch"}, f"{name}: production publication must be manually dispatched")
        job = next(iter(workflow["jobs"].values()))
        for required in (
            "Bakaroo-Technology-Solutions/bingo-platform",
            "workflow_dispatch",
            "refs/heads/release",
            "confirm_production",
        ):
            require(required in job["if"], f"{name}: production job gate is missing {required}")
        require(job["environment"] == "prod", f"{name}: production jobs must use the prod environment")
        require("--source-branch release" in str(job), f"{name}: provenance must be verified against release")
        require(job["env"].get("MOBILE_API_BASE_URL") == "https://api.bingo.bakaroo.com",
                f"{name}: production actions must use the production API")

    android_testing = workflows["bingo-player-android-internal-testing.yml"]
    apk_job = android_testing["jobs"]["build-and-publish-production-apk"]
    require(apk_job.get("needs") == "upload"
            and "github.ref == 'refs/heads/release'" in apk_job.get("if", ""),
            "Android APK publication must follow a successful release Play upload")
    require(apk_job.get("environment") == "prod",
            "Android APK publication must use the prod environment")
    apk_steps = "\n".join(step.get("run", "") for step in apk_job.get("steps", []))
    require("build-production-apk.sh" in apk_steps,
            "Android APK publication must use the production APK build script")
    apk_artifact_step = next((step for step in apk_job["steps"]
                              if step.get("name") == "Save APK build artifact for download"), None)
    require(apk_artifact_step is not None
            and apk_artifact_step.get("uses") == "actions/upload-artifact@v4"
            and apk_artifact_step.get("with", {}).get("retention-days") == "30"
            and apk_artifact_step.get("with", {}).get("if-no-files-found") == "error",
            "Android APK build must be downloadable as a 30-day GitHub artifact")
    step_names = [step.get("name") for step in apk_job["steps"]]
    require(step_names.index("Save APK build artifact for download")
            < step_names.index("Publish APK to the production download directory"),
            "Android APK artifact must be saved before server publication")
    apk_publisher = (ROOT / "deployment/mobile/publish-production-apk.sh").read_text(encoding="utf-8")
    require("publish-production-apk.sh" in apk_steps
            and "/api/v1/admin/player-app/apk" in apk_publisher
            and "APK_PUBLISH_ADMIN_EMAIL" in apk_job["env"]
            and "APK_PUBLISH_ADMIN_PASSWORD" in apk_job["env"],
            "Android APK publication must use the authenticated Admin APK upload endpoint")
    require("github.run_id" in apk_job["env"].get("SOURCE_WORKFLOW_RUN_ID", "")
            and "release_provenance.py verify" in apk_steps
            and "BINGO_BUILD_NUMBER" in apk_steps,
            "Android APK publication must use the verified release build's exact version code")

    for name, expected_runner in (
        ("bingo-player-ios-testflight.yml", "xcode-27"),
        ("bingo-player-ios-app-store.yml", "macos-15"),
    ):
        job = next(iter(workflows[name]["jobs"].values()))
        require(job.get("runs-on") == expected_runner,
                f"{name}: runner must be {expected_runner}")

    testflight_workflow = str(workflows["bingo-player-ios-testflight.yml"])
    require("xcrun --sdk iphoneos --show-sdk-version" in testflight_workflow,
            "iOS TestFlight workflow must inspect the selected iOS SDK")
    require("SDK_MAJOR < 27" in testflight_workflow,
            "iOS TestFlight uploads must fail if the selected SDK is below iOS 27")

    publishing_workflows = {
        "bingo-player-android-internal-testing.yml": (
            "ANDROID_PACKAGE_NAME",
            {"bingo-player/lib/**", "bingo-player/assets/**", "bingo-player/android/**",
             "bingo-player/pubspec.yaml", "bingo-player/pubspec.lock", "bingo-player/l10n.yaml",
             "deployment/mobile/build-production-apk.sh", "deployment/mobile/build-packages.sh",
             "deployment/mobile/prepare-android-signing.py", "deployment/mobile/verify-android-package.py",
             "deployment/mobile/release_provenance.py", "deployment/mobile/production.json",
             "deployment/mobile/android-signing-certificates.json", "deployment/mobile/publish-production-apk.sh",
             "deployment/lib/pinned-ssh-host.sh",
             ".github/workflows/bingo-player-android-internal-testing.yml"},
        ),
        "bingo-player-ios-testflight.yml": (
            "IOS_BUNDLE_ID",
            {"bingo-player/lib/**", "bingo-player/assets/**", "bingo-player/ios/**",
             "bingo-player/pubspec.yaml", "bingo-player/pubspec.lock", "bingo-player/l10n.yaml"},
        ),
    }
    publishing_app_ids = {
        "bingo-player-android-internal-testing.yml": {
            "develop": "test.com.bakaroo.bingo_app",
            "release": "com.bakaroo.bingo_app",
        },
        "bingo-player-ios-testflight.yml": {
            "develop": "test.com.bakaroo.bingo.bingoApp",
            "release": "com.bakaroo.bingo.bingoApp",
        },
    }
    for name, (app_id_variable, expected_paths) in publishing_workflows.items():
        workflow = workflows[name]
        require(set(workflow["on"]) == {"push", "workflow_dispatch"},
                f"{name}: store uploads must run on branch pushes and manual dispatch")
        require(workflow["on"]["push"].get("branches") == ["develop", "release"],
                f"{name}: uploads must be limited to develop and release")
        require(set(workflow["on"]["push"].get("paths", [])) == expected_paths,
                f"{name}: only that platform's packaged app inputs should trigger store uploads")
        job = next(iter(workflow["jobs"].values()))
        require(not any("secrets." in str(value) for value in job.get("env", {}).values()),
                f"{name}: signing and publishing secrets must not be job-wide")
        for required in (
            "Bakaroo-Technology-Solutions/bingo-platform",
            "refs/heads/develop",
            "refs/heads/release",
            "github.event_name == 'push'",
            "github.event_name == 'workflow_dispatch'",
        ):
            require(required in job["if"], f"{name}: store upload gate is missing {required}")
        require(
            job.get("environment") == "${{ github.ref == 'refs/heads/release' && 'prod' || 'test' }}",
            f"{name}: develop and release must use the test and prod environments respectively",
        )
        expected_api = (
            "${{ github.ref == 'refs/heads/release' && "
            "'https://api.bingo.bakaroo.com' || 'https://api.test.bingo.bakaroo.com' }}"
        )
        require(job["env"].get("MOBILE_API_BASE_URL") == expected_api,
                f"{name}: API URL must be selected from the branch")
        require(job["env"].get("MOBILE_ENVIRONMENT") ==
                "${{ github.ref == 'refs/heads/release' && 'prod' || 'qa' }}",
                f"{name}: Player environment must be selected from the branch")
        require('--dart-define=BINGO_ENVIRONMENT="${MOBILE_ENVIRONMENT}"' in str(job["steps"]),
                f"{name}: store build must compile the selected Player environment")
        require(
            job["env"].get("BINGO_TEST_ALLOW_INSECURE_HTTP") == "false",
            f"{name}: cleartext HTTP must be disabled for store builds",
        )
        require(job["env"].get(app_id_variable) == f"${{{{ vars.{app_id_variable} }}}}",
                f"{name}: app ID must come from the selected environment")
        validation_steps = [
            step.get("run", "")
            for step in job.get("steps", [])
            if step.get("name") == "Validate store release configuration"
        ]
        require(len(validation_steps) == 1, f"{name}: expected one store configuration guard")
        steps = job.get("steps", [])
        validation_index = next(
            (index for index, step in enumerate(steps)
             if step.get("name") == "Validate Player before release signing"),
            -1,
        )
        signing_index = next(
            (index for index, step in enumerate(steps)
             if step.get("name") in {"Prepare Android signing and Play credentials", "Prepare iOS signing assets"}),
            -1,
        )
        require(validation_index >= 0 and validation_index < signing_index
                and "flutter analyze" in steps[validation_index].get("run", "")
                and "flutter test" in steps[validation_index].get("run", ""),
                f"{name}: Player tests and analysis must pass before signing secrets are exposed")
        validation_script = validation_steps[0]
        for branch, expected_app_id in publishing_app_ids[name].items():
            arm_start = validation_script.find(f"{branch})")
            arm_end = validation_script.find(";;", arm_start)
            require(
                arm_start >= 0 and arm_end >= 0
                and f"expected_app_id='{expected_app_id}'" in validation_script[arm_start:arm_end],
                f"{name}: {branch} must select its registered app ID",
            )
        if name == "bingo-player-android-internal-testing.yml":
            require(
                job["env"].get("ORG_GRADLE_PROJECT_playerApplicationId")
                == "${{ vars.ANDROID_PACKAGE_NAME }}",
                f"{name}: Gradle must use the environment-selected package ID",
            )
        else:
            build_scripts = "\n".join(
                step.get("run", "") for step in job.get("steps", [])
            )
            require(
                'configure_ios_bundle_id.py "$IOS_BUNDLE_ID"' in build_scripts,
                f"{name}: Xcode must use the environment-selected bundle ID",
            )
        require("MOBILE_BUILD_NUMBER_BASE" in job["env"],
                f"{name}: unique build numbers must be based on MOBILE_BUILD_NUMBER_BASE")
        require("--base-number" in str(job) and "--run-number" in str(job),
                f"{name}: each upload must use a unique run-derived build number")
        require("inputs.mobile_api_base_url" not in str(workflow),
                f"{name}: users must not be able to override branch-specific API URLs")

    for workflow_name, step_name, secret_name in (
        ("bingo-player-android-production.yml", "Prepare Google Play credentials", "GOOGLE_PLAY_JSON"),
        ("bingo-player-ios-app-store.yml", "Prepare App Store Connect key", "APPSTORE_DEPLOYER_KEY"),
    ):
        job = next(iter(workflows[workflow_name]["jobs"].values()))
        require(not any("secrets." in str(value) for value in job.get("env", {}).values()),
                f"{workflow_name}: production publishing secrets must not be job-wide")
        credential_step = next(
            (step for step in job.get("steps", []) if step.get("name") == step_name),
            None,
        )
        require(credential_step is not None
                and "secrets." in str(credential_step.get("env", {}).get(secret_name, "")),
                f"{workflow_name}: store credentials must be scoped to their preparation step")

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
