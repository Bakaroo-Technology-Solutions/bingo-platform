#!/usr/bin/env python3
"""Read-only structural checks for Sunset Bingo's six QA agents and policies."""
from pathlib import Path
import argparse
import re
import sys

AGENTS = {
    "qa-orchestrator": "QA Orchestrator",
    "web-qa": "Web QA",
    "mobile-qa": "Mobile QA",
    "backend-qa": "Backend QA",
    "financial-security-qa": "Financial & Security QA",
    "regression-release-qa": "Regression & Release QA",
}
SUPERSEDED = (
    "admin-qa", "website-qa", "payment-gateway-qa", "performance-qa",
    "financial-qa", "security-qa", "regression-qa",
    "release-operations-qa",
)
SPECIALIZATION_MARKERS = {
    "qa-orchestrator": (
        "master test plan", "source fingerprint", "Web QA", "Mobile QA",
        "Backend QA", "Financial & Security QA", "Regression & Release QA",
        "serialize", "performance/load testing is a separate execution lane",
        "unique scenarios",
    ),
    "web-qa": (
        "http://127.0.0.1:5174", "http://127.0.0.1:4321", "Playwright",
        "web/admin/", "web/website/", "responsive", "accessibility",
        "localization", "protected routes", "role assignment reasons",
        "session scheduling", "campaign eligibility", "terms, privacy",
    ),
    "mobile-qa": (
        "Flutter Player", "Kotlin Payment Gateway", "emulator-5554",
        "emulator-5556", "mobile/player/", "mobile/payment-gateway/",
        "SMS ingestion", "deposit-reference", "push and in-app notifications",
        "session-replacement", "replay", "gateway-runtime-evidence.json",
        "screenshot path relative", "invalid codes/credentials",
        "insufficient balance", "Ethiopian/Gregorian calendars",
        "out-of-order", "device reboot",
    ),
    "backend-qa": (
        "Spring Boot", "OpenAPI", "MySQL", "Flyway", "scheduled-job",
        "WebSocket", "bingo_qa_test", "bingo_qa_maven_test",
        "performance/", "separate gated lane", "concurrency",
        "pagination/filter/sort", "authoritative draw", "outbox",
        "Hibernate schema validation", "latency",
    ),
    "financial-security-qa": (
        "double-entry", "wallet reconciliation", "idempotency",
        "permission-based RBAC", "financial/", "security/",
        "separate from security results", "separate from financial results",
        "independently verifies backend and client outcomes",
        "total debits equal credits", "concurrent duplicate references",
        "cross-account exposure",
    ),
    "regression-release-qa": (
        "regression", "release", "fix", "source fingerprints",
        "artifact provenance", "physical-device", "rollback",
        "GO/NO-GO", "must not independently certify", "VERIFIED_FIXED",
        "protected-branch checks", "APK/AAB", "observability/alerts",
    ),
}
SHARED = ".github/instructions/qa-common.instructions.md"
GUIDE = "docs/qa/QA_AGENTS_README.md"
LOCAL_PREFLIGHT = "scripts/qa/Test-LocalQAEnvironment.ps1"
POLICIES = [
    "docs/qa/README.md", "docs/qa/platform-e2e-runbook.md",
    "docs/qa/platform-e2e-scenario-matrix.md",
    "docs/qa/master-business-domain-inventory.md",
    "docs/qa/platform-release-readiness-2026-12-26.md",
    "docs/qa/financial-reconciliation.md",
    "docs/qa/test-data-registry.md", ".github/BRANCH-AND-DEPLOYMENT-POLICY.md",
    "scripts/qa/Start-AndroidTestBackend.ps1", LOCAL_PREFLIGHT,
]
BLOCKED_APPLICATION_HOSTS = (
    "admin.test.bingo.bakaroo.com",
    "test.bingo.bakaroo.com",
    "api.test.bingo.bakaroo.com",
    "admin.bingo.bakaroo.com",
    "api.bingo.bakaroo.com",
    "bingo.bakaroo.com",
)
EVIDENCE_DIRS = (
    "web/admin/", "web/website/", "mobile/player/",
    "mobile/payment-gateway/", "backend/", "performance/",
    "financial/", "security/", "regression/", "release/",
)
RUNNER_PATHS = {
    "scripts/qa/Invoke-AdminSessionSchedulingE2E.ps1": (
        "test-results/qa-runs/$parentrunid/web/admin",
    ),
    "scripts/qa/Invoke-AndroidPlayerFunctionalE2E.ps1": (
        "test-results/qa-runs/$parentrunid/mobile/player",
    ),
    "scripts/qa/Test-LocalQAEnvironment.ps1": (
        "mobile/player", "mobile/payment-gateway",
        "gateway-runtime-evidence.json",
    ),
    "scripts/qa/Compare-LocalOpenApiContract.ps1": (
        "test-results/qa-runs/$parentrunid/backend",
    ),
    "scripts/qa/Initialize-AndroidTestQaDatabase.ps1": (
        "backend/database-bootstrap",
    ),
    "scripts/qa/Test-LocalQaInitializationEntryPoints.ps1": (
        "backend/database-bootstrap/flyway-startup.stdout.log",
    ),
    "bingo-admin/playwright.config.ts": (
        "path.join(qaRunRoot, runId, 'web', 'admin')",
    ),
    "bingo-admin/tests/e2e/support/qaHelpers.ts": (
        "path.join(qaRunRoot, runId, 'web', 'admin')",
    ),
    "bingo-admin/tests/e2e/support/localE2e.ts": (
        "path.join(root, parentRunId, 'web', 'admin', runId)",
        "path.join(root, runId, 'web', 'admin')",
    ),
}


def frontmatter(source):
    lines = source.splitlines()
    if not lines or lines[0] != "---" or "---" not in lines[1:]:
        raise ValueError("missing YAML frontmatter delimiters")
    end = lines.index("---", 1)
    header = "\n".join(lines[1:end])
    try:
        import yaml
    except ImportError:
        data = {}
        for line in header.splitlines():
            if not line.strip():
                continue
            match = re.fullmatch(r"([A-Za-z][A-Za-z0-9_-]*): ([^\n]+)", line)
            if not match or match[1] not in ("name", "description", "applyTo"):
                raise ValueError("advanced YAML detected; install PyYAML to validate")
            key, value = match.groups()
            if key in data:
                raise ValueError("duplicate frontmatter key: " + key)
            if value.startswith('"') and value.endswith('"'):
                import json
                value = json.loads(value)
            elif any(char in value for char in ("#", ": ", "[", "]", "{", "}")):
                raise ValueError("non-simple YAML; install PyYAML to validate")
            data[key] = value
    else:
        class UniqueLoader(yaml.SafeLoader):
            pass

        def mapping(loader, node, deep=False):
            result = {}
            for key_node, value_node in node.value:
                key = loader.construct_object(key_node, deep=deep)
                if key in result:
                    raise ValueError("duplicate frontmatter key: " + str(key))
                result[key] = loader.construct_object(value_node, deep=deep)
            return result

        UniqueLoader.add_constructor(
            yaml.resolver.BaseResolver.DEFAULT_MAPPING_TAG, mapping
        )
        data = yaml.load(header, Loader=UniqueLoader)
    if not isinstance(data, dict):
        raise ValueError("frontmatter must be a mapping")
    return data, "\n".join(lines[end + 1:])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument(
        "--require-repo", action="store_true",
        help="also require repository policy, runner and evidence-path files",
    )
    args = parser.parse_args()
    root = args.root.resolve()
    errors = []

    def read(path):
        try:
            return (root / path).read_text(encoding="utf-8-sig")
        except (OSError, UnicodeError) as exc:
            errors.append(f"{path}: {exc}")
            return ""

    def check(condition, message):
        if not condition:
            errors.append(message)

    actual_agents = {
        path.name[:-len(".agent.md")]
        for path in (root / ".github/agents").glob("*.agent.md")
    }
    check(actual_agents == set(AGENTS),
          "active agent files differ from the required six: "
          + ", ".join(sorted(actual_agents)))
    for stem in SUPERSEDED:
        check(not (root / f".github/agents/{stem}.agent.md").exists(),
              f"superseded agent definition remains: {stem}.agent.md")

    for stem, expected_name in AGENTS.items():
        path = f".github/agents/{stem}.agent.md"
        try:
            data, body = frontmatter(read(path))
            check(data.get("name") == expected_name,
                  f"{path}: expected name {expected_name}")
            check(isinstance(data.get("description"), str)
                  and bool(data["description"].strip()),
                  f"{path}: missing description")
            normalized = " ".join(body.split())
            for marker in (SHARED, "RUN_DIR/", "checkpoint"):
                check(marker.lower() in normalized.lower(),
                      f"{path}: missing {marker}")
            for marker in SPECIALIZATION_MARKERS[stem]:
                check(marker.lower() in normalized.lower(),
                      f"{path}: missing responsibility {marker}")
            check("docs/qa/evidence/" not in body,
                  f"{path}: routine evidence must not target tracked QA evidence")
        except Exception as exc:
            errors.append(f"{path}: {exc}")

    try:
        metadata, shared = frontmatter(read(SHARED))
        normalized_shared = " ".join(shared.split())
        check(bool(metadata.get("description"))
              and isinstance(metadata.get("applyTo"), str),
              "shared instructions: missing description/applyTo")
        check("scripts/qa/**" in metadata.get("applyTo", ""),
              "shared instructions: QA policy must apply to scripts/qa")
        for marker in (
            *POLICIES, "bingo_qa_maven_test", "bingo_qa_test", "BLOCKED",
            "NOT_EXECUTED", "RUN_DIR", "test-results/qa-runs/<RUN_ID>/",
            "checkpoint.json", "source_fingerprint", "artifact_ids",
            "untrusted evidence", "separately provisioned",
            "Local-only application policy", "http://127.0.0.1:5174",
            "http://127.0.0.1:8080", "http://127.0.0.1:4321",
            "http://10.0.2.2:8080", "android-test", "localDebug",
            "Performance/load testing is a separate gated lane",
            "test-results/qa-runs/<RUN_ID>/",
        ):
            check(marker.lower() in normalized_shared.lower(),
                  f"shared instructions: missing {marker}")
        for marker in EVIDENCE_DIRS:
            check(marker.lower() in normalized_shared.lower(),
                  f"shared instructions: missing evidence path {marker}")
        for marker in (
            "Local synthetic credential policy",
            "ongoing use of dedicated synthetic local QA application credentials",
            "Git-ignored local files", "tool/server's handling and retention",
            "Tool arguments are visible in interaction records",
            "do not pass credentials through MCP",
            "reads the ignored file in-process",
            "database verification credentials remain protected using DPAPI",
        ):
            check(marker.lower() in normalized_shared.lower(),
                  f"shared instructions: missing credential policy requirement {marker}")
        for host in BLOCKED_APPLICATION_HOSTS:
            check(host in shared,
                  f"shared instructions: missing prohibited host {host}")
    except Exception as exc:
        errors.append(f"{SHARED}: {exc}")

    general = read(".github/copilot-instructions.md")
    check(SHARED in general,
          "repository-wide instructions: missing shared QA reference")
    check("QA application testing is local-only" in general,
          "repository-wide instructions: missing local-only QA policy")
    check(GUIDE in general,
          "repository-wide instructions: missing six-agent guide reference")

    guide = read(GUIDE)
    for marker in (
        "Agent architecture", "Playwright MCP", "Mobile MCP", "checkpoint",
        "test-results/qa-runs/<RUN_ID>/", "validate-qa-agents.py",
        "financial/", "security/", "mobile/player/",
        "mobile/payment-gateway/",
    ):
        check(marker.lower() in guide.lower(), f"guide: missing {marker}")
    for name in AGENTS.values():
        check(name in guide, f"guide: missing {name}")
    for name in (
        "Admin QA", "Website QA", "Payment Gateway QA", "Performance QA",
        "Financial QA", "Security QA", "Regression QA",
        "Release and Operations QA",
    ):
        check(f"| {name} |" not in guide,
              f"guide: obsolete agent role remains: {name}")

    runbook = read("docs/qa/platform-e2e-runbook.md")
    for marker in (
        "Local synthetic credential policy", "No renewed approval is needed",
        "MCP arguments are visible in interaction records",
        "http://127.0.0.1:5174", "http://127.0.0.1:8080",
        "http://127.0.0.1:4321", "http://10.0.2.2:8080",
        "DPAPI-protected database verification",
    ):
        check(marker in runbook, f"runbook: missing requirement {marker}")

    if args.require_repo:
        for path in POLICIES:
            check((root / path).is_file(),
                  f"repository policy/runner missing: {path}")
        check("QA_AGENTS_README.md" in read("docs/qa/README.md"),
              "documentation index: add link to QA_AGENTS_README.md")
        preflight = read(LOCAL_PREFLIGHT)
        for marker in (
            "PASS", "FAIL", "BLOCKED", r"10\.0\.2\.2:8080",
            "bingo_qa_test", "bingo_qa_maven_test",
            "com.bakaroo.bingogateway.local", "android-test",
            "RequestedScope", "OutputFormat", "readiness.json",
            "remediation-report.md", "FinancialScenarios",
            "Get-LocalQaFunctionalDatabaseComponent", "Gateway Java runtime",
            "Player ADB reverse policy", "Player runtime destination",
            "Gateway runtime configuration", r"mobile\player",
        ):
            check(marker in preflight,
                  f"local preflight: missing {marker}")
        ignored = read(".gitignore")
        check(re.search(r"(?m)^\s*(?:/)?test-results/(?:qa-runs/)?\s*$", ignored)
              is not None, ".gitignore: test-results/qa-runs must be ignored")
        for path, markers in RUNNER_PATHS.items():
            normalized = read(path).replace("\\", "/").lower()
            for marker in markers:
                check(marker.lower() in normalized,
                      f"{path}: missing expected evidence location {marker}")

    if errors:
        for message in errors:
            print("FAIL:", message, file=sys.stderr)
        return 1
    print("PASS: six QA agents, coverage ownership, shared safeguards, "
          "evidence paths and repository references"
          + ("." if args.require_repo else "."))
    print("Structural checks only; MCP connectivity and actual QA are not validated.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
