#!/usr/bin/env python3
"""Read-only structural checks for Sunset Bingo's QA agents and policies."""
from pathlib import Path
import argparse
import json
import re
import sys
import unicodedata
from urllib.parse import unquote

AGENTS = {
    "qa-orchestrator": "QA Orchestrator",
    "application-qa": "Application QA",
    "backend-integration-qa": "Backend & Integration QA",
    "financial-security-assurance-qa": "Financial, Security & Assurance QA",
}
SPECIALIZATION_MARKERS = {
    "qa-orchestrator": (
        "master test plan", "source fingerprint", "Application QA",
        "Backend & Integration QA", "Financial, Security & Assurance QA",
        "serialize", "performance/load testing is a separate execution lane",
        "unique scenarios", "cannot override a failed",
    ),
    "application-qa": (
        "React Admin", "Public Website", "Flutter Player",
        "Kotlin Payment Gateway", "Playwright MCP", "Mobile MCP",
        "Computer MCP", "emulator-5554", "emulator-5556",
        "web/admin/", "web/website/", "mobile/player/",
        "mobile/payment-gateway/", "gateway-runtime-evidence.json",
        "DEV-01", "physical-device acceptance", "SMS",
        "deposit-reference submission",
    ),
    "backend-integration-qa": (
        "Spring Boot", "OpenAPI", "MySQL", "Flyway", "WebSocket",
        "bingo_qa_test", "bingo_qa_maven_test", "performance/",
        "separate, explicitly approved lane", "concurrency",
        "resilience", "backend regression",
    ),
    "financial-security-assurance-qa": (
        "double-entry", "wallet", "idempotency", "permission-based RBAC",
        "Financial Integrity", "Security & Authorization",
        "Independent Regression", "Release Assurance", "financial/",
        "security/", "regression/", "release/",
        "distinct execution context or independent reviewer",
        "independently exercise the relevant client",
        "backend/API boundary",
        "cannot convert a failure or mandatory blocker into GO",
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


def markdown_anchors(source):
    anchors = set()
    counts = {}
    for heading in re.findall(r"(?m)^#{1,6}\s+(.+?)\s*#*\s*$", source):
        text = re.sub(r"`([^`]*)`", r"\1", heading).strip().lower()
        text = unicodedata.normalize("NFKD", text)
        text = "".join(
            char for char in text
            if char.isalnum() or char.isspace() or char == "-"
        )
        base = re.sub(r"\s+", "-", text).strip("-")
        count = counts.get(base, 0)
        counts[base] = count + 1
        anchors.add(base if count == 0 else f"{base}-{count}")
    return anchors


def check_markdown_links(path, source, root, errors):
    pattern = re.compile(r"!?\[[^\]]*\]\(([^)]+)\)")
    for match in pattern.finditer(source):
        target = match.group(1).strip()
        if target.startswith("<") and ">" in target:
            target = target[1:target.index(">")]
        else:
            target = target.split()[0]
        target = unquote(target)
        if not target or target.startswith(("https://", "http://", "mailto:", "data:")):
            continue
        target_path, separator, fragment = target.partition("#")
        if target_path:
            resolved = (root / path).parent.joinpath(target_path).resolve()
            if not resolved.is_file():
                errors.append(f"{path}: broken local link target {target_path}")
                continue
        else:
            resolved = (root / path).resolve()
        if separator and fragment and resolved.suffix.lower() == ".md":
            try:
                linked_source = resolved.read_text(encoding="utf-8-sig")
            except (OSError, UnicodeError) as exc:
                errors.append(f"{path}: cannot read link target {target_path}: {exc}")
                continue
            if fragment not in markdown_anchors(linked_source):
                errors.append(f"{path}: broken Markdown anchor {target}")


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
          "active agent files differ from the required four: "
          + ", ".join(sorted(actual_agents)))

    for stem, expected_name in AGENTS.items():
        path = f".github/agents/{stem}.agent.md"
        try:
            source = read(path)
            data, body = frontmatter(source)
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
            "http://10.0.2.2:8080", "local-functional", "qaDebug",
            "Performance/load testing is a separate gated lane",
            "Independent verification and release authority",
            "cannot override", "must not certify",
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
          "repository-wide instructions: missing QA guide reference")
    check("four maintained QA agents" in general,
          "repository-wide instructions: expected four-agent architecture")

    guide = read(GUIDE)
    for marker in (
        "Agent architecture", "Playwright MCP", "Mobile MCP", "checkpoint",
        "test-results/qa-runs/<RUN_ID>/", "validate-qa-agents.py",
        "financial/", "security/", "mobile/player/",
        "mobile/payment-gateway/", "Stable scenario ownership",
        "DEV-25", "Financial integrity gate",
    ):
        check(marker.lower() in guide.lower(), f"guide: missing {marker}")
    for name in AGENTS.values():
        check(name in guide, f"guide: missing {name}")

    platform_matrix = read("docs/qa/platform-e2e-scenario-matrix.md")
    platform_ids = re.findall(
        r"(?m)^\|\s*([A-Z][A-Z0-9]*-\d+)\s*\|", platform_matrix
    )
    device_matrix = read(
        "docs/qa/payment-gateway-physical-device-checklist-2026-12-26.md"
    )
    device_ids = re.findall(r"(?m)^\|\s*(DEV-\d+)\s*\|", device_matrix)
    ownership_section = re.search(
        r"(?ms)^## Stable scenario ownership\s*\n(.*?)(?=^## )", guide
    )
    check(ownership_section is not None,
          "guide: missing bounded stable scenario ownership section")
    if ownership_section:
        platform_owners = re.findall(
            r"(?m)^\|\s*([A-Z][A-Z0-9]*-\d+)\s*\|\s*([^|]+?)\s*\|",
            ownership_section.group(1),
        )
        platform_owners = [
            row for row in platform_owners if not row[0].startswith("DEV-")
        ]
        device_owners = re.findall(
            r"(?m)^\|\s*(DEV-\d+)\s*\|\s*([^|]+?)\s*\|",
            ownership_section.group(1),
        )
        expected_owner_names = set(AGENTS.values()) - {"QA Orchestrator"}
        for label, source_ids, owner_rows in (
            ("platform", platform_ids, platform_owners),
            ("device", device_ids, device_owners),
        ):
            ids = [row[0] for row in owner_rows]
            check(len(source_ids) == len(set(source_ids)),
                  f"{label} scenario source contains duplicate IDs")
            check(len(ids) == len(set(ids)),
                  f"{label} ownership map contains duplicate IDs")
            check(set(ids) == set(source_ids),
                  f"{label} ownership IDs do not match maintained scenario matrix")
            for scenario_id, owner in owner_rows:
                check(owner in expected_owner_names,
                      f"{label} scenario {scenario_id} has unknown owner {owner}")
        device_assurance = dict(re.findall(
            r"(?m)^\|\s*(DEV-\d+)\s*\|[^|]*\|\s*([^|]+?)\s*\|",
            ownership_section.group(1),
        ))
        for scenario_id in ("DEV-01", "DEV-02", "DEV-25"):
            check(device_assurance.get(scenario_id) == "Release evidence review",
                  f"device scenario {scenario_id}: missing independent release review")
        check(device_assurance.get("DEV-09") == "Security/privacy review",
              "device scenario DEV-09: missing independent security/privacy review")
        check(device_assurance.get("DEV-24") == "Financial integrity gate",
              "device scenario DEV-24: missing financial integrity gate")

    runbook = read("docs/qa/platform-e2e-runbook.md")
    for marker in (
        "Local synthetic credential policy", "No renewed approval is needed",
        "MCP arguments are visible in interaction records",
        "http://127.0.0.1:5174", "http://127.0.0.1:8080",
        "http://127.0.0.1:4321", "http://10.0.2.2:8080",
        "DPAPI-protected database verification",
        "Four-agent ownership and handoff",
        "Financial, Security & Assurance QA",
    ):
        check(marker in runbook, f"runbook: missing requirement {marker}")

    for path in (
        GUIDE, "docs/qa/platform-e2e-runbook.md",
        *[f".github/agents/{stem}.agent.md" for stem in AGENTS],
    ):
        source = read(path)
        check_markdown_links(path, source, root, errors)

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
            "com.bakaroo.bingogateway.qa", "local-functional",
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
    print("PASS: four QA agents, scenario ownership, shared safeguards, "
          "evidence paths and documentation links")
    print("Structural checks only; MCP connectivity and actual QA are not validated.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
