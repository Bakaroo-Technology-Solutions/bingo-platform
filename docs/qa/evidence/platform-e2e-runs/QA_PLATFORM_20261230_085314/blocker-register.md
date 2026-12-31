# Environment and Approval Blocker Register

**Run:** `QA_PLATFORM_20261230_085314`  
**Rule:** these prerequisites and release gates are not product defects unless separate execution evidence proves incorrect product behavior.

| Blocker ID | Scope | State | Required next evidence/action |
|---|---|---|---|
| `ENV-MAVEN-001` | Maven integration database | BLOCKED | `bingo_qa_maven_test` was V18 while source requires V172. Keep migration/reset/destructive Maven tests out of scope until exact separate approval and guarded preparation. |
| `ADMIN-ENV-001` / `ADMIN-RUNNER-RAW-001` | Guarded Admin session-scheduling runner | BLOCKED | Runner's native MySQL output omits `--raw`, causing the read-only grant parser to reject the validated verifier. Fix through the normal runner change path, start a new source-bound run, then rerun `GAME-02`; do not bypass the guard. |
| `ADMIN-UI-RUNNER-02` | Authenticated Admin UI continuation | BLOCKED | Current local browser runner ended with an unattributable `SAFE_LOCAL_RUNNER_ERROR=Error`; no authenticated route/result record was retained. Diagnose the runner signal/correlation before another attempt. |
| `ADMIN-UI-DATA-02` | Admin list/pagination fixtures | BLOCKED | Read-only snapshot had one Player, insufficient for multi-page list behavior. Do not create business fixtures without approval. |
| `PLAYER-SESSION-001` | Player authenticated flows | BLOCKED | One verified login returned `409 PLAYER_ALREADY_LOGGED_IN`; no retry, sign-out, session invalidation, or replacement was performed. Provide a safe existing-session path or owner-approved resolution. |
| `PLAYER-FIXTURE-001` | Player registration/fixture | BLOCKED | No approved non-routable synthetic phone allocation or guarded in-process registration runner. Do not use an unallocated routable phone or alter auth/business rules. |
| `API-READONLY-001` | Authenticated API, pagination, filters, sorting, WebSocket | BLOCKED | Safe authenticated GET-only runner/current session unavailable; a later preflight also encountered an existing run-specific Flyway validation directory. Establish an approved fresh read-only path and capture authenticated outcomes. |
| `FIN-POSTING-001` | Rewards, wallet credit, settlement, withdrawal, reconciliation | BLOCKED | Positive posting is not authorized and runtime posting/simulation is disabled. Require separately provisioned approved financial environment/fixtures, scenario-specific approval, and immutable before/after reconciliation. |
| `PERF-LOCAL-001` | Capacity and resilience | BLOCKED | No separately approved disposable local target/configuration or complete financial invariant guard; `k6` was unavailable. No load or fault injection was run. |
| `GATEWAY-RUNTIME-001` | Formal Gateway runtime preflight | BLOCKED | Formal emulator probe failed because `toybox wget` was unavailable. A separate local shell HTTP fallback returned 200 but does not replace formal preflight or prove an app-level request. |
| `GATEWAY-ENROLL-001` | Gateway enrollment and assignment | BLOCKED | No approved enrollment permission, invitation/token handoff, synthetic receiving-account assignment, or assignment version. Keep current app NOT PROVISIONED; no provider or financial operation. |
| `SEC-AUTHZ-001` | Authenticated role-specific authorization | BLOCKED | Five unauthenticated protected GETs returned 401, but approved role-specific identities and authenticated navigation/API coverage were unavailable. |
| `RELEASE-OPS-001` | Immutable candidate and release controls | BLOCKED | Worktree is dirty; exact signed artifact provenance is absent; required independent review/Environment protection and production configuration evidence are incomplete. |
| `WEB-APPROVAL-01` | Public Website release | BLOCKED | Terms/Privacy remain drafts; verified support and release destinations and owner approvals are unavailable. No contact or destination was invented. |
| `RELEASE-DEVICE-001` | Physical device and recovery | BLOCKED | No company-device acceptance, representative data-bearing restore, measured RTO/RPO, or complete incident/recovery evidence. Emulator CI does not satisfy this gate. |

## Guardrails retained

- Maven and functional schemas remain separate; no schema was mutated to clear a readiness blocker.
- The shared backend was not stopped or restarted during specialist testing.
- No Player session was invalidated and no fresh account was provisioned.
- No provider, carrier, real notification, financial posting, remote application, or production operation was contacted or executed.
- Blocked evidence was not promoted to PASS because a related preflight or health probe succeeded.
