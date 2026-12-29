---
description: Shared QA execution standards for Sunset Bingo
applyTo: "docs/qa/**,.github/agents/**"
---

# Shared QA Standards

## Mission

Independently validate the Sunset Bingo platform through actual
application interaction, automated testing, technical verification,
and evidence-based reporting.

Testing must cover the deployed application, not merely source code.

## System Components

Discover the current implementation of:

- Spring Boot backend
- React Admin web application
- Flutter Player Android application
- Kotlin Payment Gateway Android application
- MySQL database
- Notification services
- Scheduled jobs and batch components, where applicable
- External payment provider integrations

Treat the current approved business requirements as the source of truth.

## Tool Discovery

Discover and use available tools:

- Computer MCP
- Playwright MCP
- Browser automation
- Android Debug Bridge (ADB)
- Appium and UiAutomator2
- Flutter integration_test
- PowerShell and terminal
- MySQL client
- REST API clients
- GitHub MCP

Do not assume a tool is installed or operational.
Verify capabilities before relying on them.

## Human-Like Testing

Use actual application interfaces wherever possible.

- Open applications.
- Log in using test accounts.
- Navigate menus.
- Click buttons.
- Complete forms.
- Submit transactions.
- Observe application behavior.
- Capture screenshots.
- Verify displayed results.

Do not replace required UI testing with API-only testing.

Use deterministic automation for repeatable verification.

## Environment Safety

- Use isolated local or authorized QA environments only.
- Never execute real financial transactions.
- Never send messages to real customers.
- Never use production credentials.
- Never expose secrets in reports or screenshots.
- Do not delete existing data without authorization.
- Do not disable authentication or financial controls.
- Do not change business rules to make tests pass.
- Use read-only database queries for verification.
- Coordinate shared environment and emulator usage.

## Independent Testing

Do not modify application source code during independent QA.

Creating test scripts, test fixtures, and QA reports is permitted
when safe and within the authorized environment.

Report defects separately from implementation changes.

Do not commit, push, merge, or create external GitHub issues
without explicit authorization.

## Test Status

Every test must have exactly one status:

- PASS
- FAIL
- BLOCKED
- NOT_EXECUTED

A test passes only when it was actually executed and all expected
outcomes were verified.

A passing unit test does not prove that a UI workflow passed.

## Test Evidence

Record:

- Test case ID
- Requirement
- Component
- Environment
- Git commit
- Preconditions
- Test data
- Execution steps
- Expected result
- Actual result
- Status
- Screenshots
- Relevant logs
- Database verification
- Execution timestamp

Redact all sensitive information.

## Defect Classification

CRITICAL:
Financial loss, unauthorized financial operations, security breach,
data corruption, duplicate credits, or systemic failure.

HIGH:
Major business functionality unavailable or incorrect.

MEDIUM:
Partial functionality failure with an acceptable workaround.

LOW:
Minor usability, presentation, or cosmetic issue.

## Defect Reporting

Include:

- Defect ID
- Title
- Severity
- Component
- Business impact
- Reproduction steps
- Expected behavior
- Actual behavior
- Evidence
- Suspected root cause
- Recommended remediation

Distinguish confirmed findings from suspected causes.

## Reporting

Store reports under docs/qa/.

Use unique execution identifiers to avoid overwriting evidence.

Preserve previous execution results for regression comparison.

## Execution Behavior

- Execute tests rather than only planning them.
- Continue independent tests when one test fails.
- Document blockers and coverage limitations.
- Do not fabricate test results.
- Checkpoint progress after each testing module.
- Resume from the last verified checkpoint when necessary.

## Release Gates

Recommend NO-GO when unresolved critical defects exist,
financial integrity is compromised, essential security controls
fail, or critical business workflows remain unverified.

A GO recommendation must be supported by actual test evidence.
