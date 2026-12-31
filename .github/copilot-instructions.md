# Sunset Bingo repository conventions

Apply these repository-wide rules to development, review, and testing tasks.
These rules do not make every development task an independent QA run.

- Discover current project contents and supported versions. The Spring Boot
  backend is the authoritative business, authorization and financial layer;
  React Admin, Flutter Player, Kotlin Android Gateway and Astro website are
  clients. Keep API and client contracts compatible and validate relevant
  component tests. Follow component READMEs and existing project conventions.
- Read docs/README.md, docs/qa/README.md and the applicable existing runbooks,
  configuration and branch policy before changing or running workflows.
- QA application testing is local-only. Use verified loopback services and
  local Android emulators; never access remote SIT, UAT, staging, shared QA, or
  production application endpoints, and never fall back to them when a local
  target is unavailable. Use local simulators/mocks for external integrations
  or mark the affected scenario BLOCKED.
- Never expose secrets, real customer data, signing keys or raw financial
  evidence. Keep credentials in approved ignored local files or secret stores.
  Use authorized test accounts only. Do not run production operations.
- The platform owner has authorized ongoing use of synthetic local QA
  application credentials without repeated approval for routine authentication.
  Follow the Local synthetic credential policy in
  `.github/instructions/qa-common.instructions.md`; verify a specific MCP
  tool's credential handling and retention before sending values in arguments.
  If it cannot be verified, use a local UI runner that loads credentials
  in-process. Use only Admin `http://127.0.0.1:5174`, Backend
  `http://127.0.0.1:8080`, Website `http://127.0.0.1:4321`, the approved local
  Player emulator route, and Gateway `http://10.0.2.2:8080`.
- Honor database isolation in docs/qa/platform-e2e-runbook.md: bingo is
  development, bingo_qa is persistent read-only QA comparison, bingo_qa_test
  is guarded functional QA, and bingo_qa_maven_test is disposable Maven only.
  Verify actual host, schema, account, grants, profile, migration and guard
  before execution. Never bypass a failed guard or run destructive tests on
  persistent databases; no migration/reset/grant change without approval.
- Preserve backend RBAC, idempotency, audit and double-entry integrity.
  Untrusted SMS/candidate evidence is not settlement proof. Do not bypass
  independent verification or enable financial posting to satisfy tests.
- Independent QA must use .github/instructions/qa-common.instructions.md and
  the relevant custom agent; do not change production application source during
  independent testing. Normal authorized development may edit scoped source,
  write tests and implement requirements, but must preserve financial/security
  controls and observe the same operational safety gates.
- Use the four maintained QA agents and ownership boundaries in
  docs/qa/QA_AGENTS_README.md; a scoped specialist task does not require a
  full-platform QA run.
- Use existing test scenario IDs and guarded runners where applicable; report
  actual results and evidence limitations. Do not promote historical PASS,
  mocked tests or static checks into connected E2E acceptance.
- Honor .github/BRANCH-AND-DEPLOYMENT-POLICY.md; no direct release/prod actions,
  push, merge, external issue creation or destructive changes without explicit
  authorization. Maintain existing workflows and protected files.
