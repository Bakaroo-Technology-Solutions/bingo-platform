#!/usr/bin/env python3
"""Read-only structural checks for Sunset Bingo QA configuration.
Requires Python 3. Uses PyYAML when installed; otherwise accepts only the
shipped simple scalar frontmatter (fails closed for advanced YAML).
"""
from pathlib import Path
import argparse
import re
import sys

AGENTS = {
    "qa-orchestrator": "QA Orchestrator", "admin-qa": "Admin QA",
    "mobile-qa": "Mobile QA", "payment-gateway-qa": "Payment Gateway QA",
    "financial-qa": "Financial QA", "security-qa": "Security QA",
    "regression-qa": "Regression QA", "backend-qa": "Backend QA",
    "website-qa": "Website QA", "performance-qa": "Performance QA",
    "release-operations-qa": "Release and Operations QA",
}
SHARED = ".github/instructions/qa-common.instructions.md"
GUIDE = "docs/qa/QA_AGENTS_README.md"
LOCAL_PREFLIGHT = "scripts/qa/Test-LocalQAEnvironment.ps1"
LOCAL_AGENT_MARKER = "Local-only application testing"
CREDENTIAL_POLICY_MARKER = "Local synthetic credential policy"
CREDENTIAL_POLICY_REQUIREMENTS = (
    "ongoing use of dedicated synthetic local QA application credentials",
    "Git-ignored local files",
    "tool/server's handling and retention",
    "Tool arguments are visible in interaction records",
    "do not pass credentials through MCP",
    "reads the ignored file in-process",
    "database verification credentials remain protected using DPAPI",
)
BLOCKED_APPLICATION_HOSTS = (
    "admin.test.bingo.bakaroo.com",
    "test.bingo.bakaroo.com",
    "api.test.bingo.bakaroo.com",
    "admin.bingo.bakaroo.com",
    "api.bingo.bakaroo.com",
    "bingo.bakaroo.com",
)
POLICIES = [
    "docs/qa/README.md", "docs/qa/platform-e2e-runbook.md",
    "docs/qa/platform-e2e-scenario-matrix.md",
    "docs/qa/master-business-domain-inventory.md",
    "docs/qa/qa-blockers-and-approvals.md", "docs/qa/financial-reconciliation.md",
    "docs/qa/test-data-registry.md", ".github/BRANCH-AND-DEPLOYMENT-POLICY.md",
    "scripts/qa/Start-AndroidTestBackend.ps1",
    LOCAL_PREFLIGHT,
]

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
            m = re.fullmatch(r'([A-Za-z][A-Za-z0-9_-]*): ([^\n]+)', line)
            if not m or m[1] not in ("name", "description", "applyTo"):
                raise ValueError("advanced YAML detected; install PyYAML to validate")
            key, value = m.groups()
            if key in data:
                raise ValueError("duplicate frontmatter key: " + key)
            if value.startswith('"') and value.endswith('"'):
                import json
                value = json.loads(value)
            elif any(c in value for c in ("#", ": ", "[", "]", "{", "}")):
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
        UniqueLoader.add_constructor(yaml.resolver.BaseResolver.DEFAULT_MAPPING_TAG, mapping)
        data = yaml.load(header, Loader=UniqueLoader)
    if not isinstance(data, dict):
        raise ValueError("frontmatter must be a mapping")
    return data, "\n".join(lines[end+1:])

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument("--require-repo", action="store_true",
                        help="also require existing repository policy/runner files")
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
    seen = set()
    for stem, name in AGENTS.items():
        path = f".github/agents/{stem}.agent.md"
        try:
            data, body = frontmatter(read(path))
            check(data.get("name") == name, f"{path}: expected name {name}")
            check(name not in seen, f"{path}: duplicate name {name}")
            seen.add(name)
            check(isinstance(data.get("description"), str) and bool(data["description"].strip()), f"{path}: missing description")
            for marker in (SHARED, "RUN_DIR", "checkpoint.json"):
                check(marker in body, f"{path}: missing {marker}")
            check(len(body.splitlines()) >= 35, f"{path}: incomplete agent body")
            check(LOCAL_AGENT_MARKER in body,
                  f"{path}: missing local-only application policy")
            check(CREDENTIAL_POLICY_MARKER in body,
                  f"{path}: missing shared synthetic credential policy")
            check("Test-LocalQAEnvironment.ps1" in body,
                  f"{path}: missing local QA preflight reference")
            check(re.search(r"fall\s+back", body, re.IGNORECASE) is not None,
                  f"{path}: must explicitly prohibit remote fallback")
            if stem == "qa-orchestrator":
                for specialist in set(AGENTS.values()) - {name}:
                    check(specialist in body, f"{path}: orchestration missing {specialist}")
        except Exception as exc:
            errors.append(f"{path}: {exc}")
    try:
        meta, shared = frontmatter(read(SHARED))
        check(bool(meta.get("description")) and isinstance(meta.get("applyTo"), str),
              "shared instructions: missing description/applyTo")
        for marker in POLICIES + ["bingo_qa_maven_test", "bingo_qa_test",
                                  "BLOCKED", "NOT_EXECUTED", "RUN_DIR", "checkpoint.json",
                                  "untrusted evidence", "separately provisioned",
                                  "Local-only application policy",
                                  "http://127.0.0.1:5174", "http://127.0.0.1:8080",
                                  "http://127.0.0.1:4321", "http://10.0.2.2:8080",
                                  "android-test", "localDebug", "fall back"]:
            check(marker in shared, f"shared instructions: missing {marker}")
        normalized_shared = " ".join(shared.split())
        for marker in (CREDENTIAL_POLICY_MARKER,) + CREDENTIAL_POLICY_REQUIREMENTS:
            check(marker in normalized_shared,
                  f"shared instructions: missing credential policy requirement {marker}")
        for host in BLOCKED_APPLICATION_HOSTS:
            check(host in shared, f"shared instructions: missing prohibited host {host}")
    except Exception as exc:
        errors.append(f"{SHARED}: {exc}")
    general = read(".github/copilot-instructions.md")
    check(SHARED in general, "repository-wide instructions: missing shared QA reference")
    check("QA application testing is local-only" in general,
          "repository-wide instructions: missing local-only QA policy")
    check(CREDENTIAL_POLICY_MARKER in general,
          "repository-wide instructions: missing synthetic credential policy reference")
    check("without repeated approval for routine authentication" in general,
          "repository-wide instructions: missing ongoing local-auth authorization")
    guide = read(GUIDE)
    for marker in ("Sequential execution", "Delegated execution", "@playwright/mcp",
                   "@mobilenext/mobile-mcp", "checkpoint.json", "--require-repo",
                   "Local-only application architecture", "Local startup sequence",
                   "Emulator allocation and troubleshooting", "Test-LocalQAEnvironment.ps1",
                   "com.bakaroo.bingogateway.local", "bingo_qa_test",
                   CREDENTIAL_POLICY_MARKER, "arguments are visible in interaction records",
                   "http://127.0.0.1:4321"):
        check(marker in guide, f"guide: missing {marker}")
    runbook = read("docs/qa/platform-e2e-runbook.md")
    for marker in (CREDENTIAL_POLICY_MARKER, "No renewed approval is needed",
                   "MCP arguments are visible in interaction records",
                   "http://127.0.0.1:5174", "http://127.0.0.1:8080",
                   "http://127.0.0.1:4321", "http://10.0.2.2:8080",
                   "DPAPI-protected database verification"):
        check(marker in runbook, f"runbook: missing credential policy requirement {marker}")
    for host in BLOCKED_APPLICATION_HOSTS:
        check(host in guide, f"guide: missing prohibited host {host}")
    for name in AGENTS.values():
        check(name in guide, f"guide: missing {name}")
    if args.require_repo:
        for path in POLICIES:
            check((root/path).is_file(), f"repository policy/runner missing: {path}")
        for path in ("scripts/qa/LocalQAReadinessPolicy.psm1",
                     "scripts/qa/Test-LocalQAReadinessPolicy.ps1"):
            check((root/path).is_file(), f"local QA readiness policy/test missing: {path}")
        check("QA_AGENTS_README.md" in read("docs/qa/README.md"),
              "documentation index: add link to QA_AGENTS_README.md")
        preflight = read(LOCAL_PREFLIGHT)
        for marker in ("PASS", "FAIL", "BLOCKED", r"10\.0\.2\.2:8080",
                       "bingo_qa_test", "bingo_qa_maven_test",
                       "com.bakaroo.bingogateway.local", "android-test",
                       "RequestedScope", "OutputFormat", "readiness.json",
                       "remediation-report.md",
                       "FinancialScenarios", "Get-LocalQaFunctionalDatabaseComponent",
                       "Gateway Java runtime", "Player ADB reverse policy",
                       "Player runtime destination",
                       "Gateway runtime configuration"):
            check(marker in preflight, f"local preflight: missing {marker}")
    if errors:
        for message in errors:
            print("FAIL:", message, file=sys.stderr)
        return 1
    print("PASS: 11 QA agents, local-only and synthetic credential policies, repository instructions, QA guide"
          + (", and repository references." if args.require_repo else "."))
    print("Structural checks only; local MCP connectivity and actual QA are not validated.")
    return 0

if __name__ == "__main__":
    sys.exit(main())
