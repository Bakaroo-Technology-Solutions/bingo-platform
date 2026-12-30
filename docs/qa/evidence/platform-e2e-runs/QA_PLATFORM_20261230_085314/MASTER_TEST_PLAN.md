# Master Test Plan and Coverage

**Parent run:** `QA_PLATFORM_20261230_085314`  
**Baseline:** commit `5aff9836d25baf86acba3db2dd2fdfa7f50aec5`, parent fingerprint `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`

## Objective

Exercise the local Sunset Bingo platform across Admin, Player, backend API/WebSocket, Payment Gateway, financial controls, Website, security, performance, regression, and release/operations boundaries. Use the existing stable scenario IDs, the shared guarded backend identity, synthetic local accounts only, read-only or approved nonfinancial operations, and no remote application/provider traffic.

## Coverage model and acceptance

- Use the source inventory's stable IDs; repeated attempts retain their source references and do not inflate unique scenario totals.
- The consolidated matrix contains **125 unique IDs** from **147 source rows**. Status aggregation is conservative: `FAIL > BLOCKED > PASS > NOT_EXECUTED`.
- `PASS` is valid only for the specific evidence and boundary recorded in the source case. Static checks, preflight, health, or mocks do not satisfy a connected business-flow criterion.
- A full business E2E acceptance requires the applicable actual UI/API outcome, persisted state verification, relevant negative/authorization checks, and before/after invariants. Financial posting additionally requires separate scenario-specific approval and authorized fixtures.
- BLOCKED records an unmet approval, tooling, fixture, identity, or isolation prerequisite; it is not a product defect. FAIL records a verified incorrect outcome.
- Raw sensitive artifacts remain in approved ignored/protected storage. Only redacted, reviewable evidence is referenced here.

## Scenario areas

| Area | Planned/observed coverage | Acceptance status |
|---|---|---|
| Admin navigation and authentication | Local login/session behavior, selected input boundaries, routes, responsive/accessibility spot checks; two attempts. | Partial. Authenticated business page flows did not complete; most cases blocked. |
| Player registration and account | Existing account/session observation, emulator/build identity, fixture safety and reward precheck. | Blocked. No safe fresh fixture or authenticated Player session; no retry or invalidation. |
| Game lifecycle | Admin and Player game/session cases retained under stable IDs. | Blocked. No approved/successful authenticated path for the full lifecycle; no draw injection or ticket purchase. |
| Financial operations | Read-only control, grants, aggregate reward/ledger snapshot. | Bounded precheck passed. Posting, settlement, withdrawal, and full reconciliation not executed. |
| Backend API and WebSocket | Live OpenAPI GET, unauthenticated 401 checks, notification isolation configuration. | Snapshot parity failed; authenticated schemas, pagination/filter/sort, notification dispatch, and WebSocket behavior blocked/unexecuted. |
| Gateway | Local app/build/device inspection, provider catalog/read-only state, separate local health fallback. | Enrollment and authenticated app operations blocked; no provider/carrier traffic. |
| Security/RBAC | Five unauthenticated protected GETs plus static permission/configuration checks. | Bounded unauthenticated boundary passed; role-specific authenticated coverage blocked. |
| Website | Seven-route local browser smoke, FAQ interaction, responsive spot checks, links, tests, Astro check/build, privacy/deletion and content review. | Bounded Website checks passed; `WEB-CONT-001` failed; production content/contact approval remains blocked. |
| Resilience/performance | Readiness only. | Blocked before load/fault injection; no capacity claim. |
| Release/operations | Read-only repository/CI/control metadata and evidence review. | NO-GO; signing, protection, physical-device, recovery, and production configuration evidence is incomplete. |

## Regression execution

The regression attempt `candidate-retest-20261230-093748-29e2ea60` passed 13/13 focused commands with exit code 0. These included backend QA lifecycle/readiness/credential-store suites, related mocked policy/bootstrap checks, PowerShell syntax checks, and Website unit/link/Astro/build commands. No DB-backed Maven suite or shared-state business runner was used in that regression batch.

## Consolidated inventory

The machine-readable deduplicated inventory is [`test-case-matrix.csv`](test-case-matrix.csv). It includes scenario ID, requirement, component(s), aggregate status, evidence level(s), attempt count, and source inventory references. Source CSVs and specialist reports remain the detailed record for individual steps, expected/actual behavior, and evidence.

## Evidence and known gaps

- **Connected API:** OpenAPI and bounded unauthenticated responses were observed; authenticated response schemas and list semantics are not certified.
- **Real UI:** bounded Admin sign-in/session and Website route evidence exists; authenticated Admin business workflows and Player application flows are not accepted.
- **Device:** emulator evidence is not physical-device acceptance. No company Gateway device or carrier acceptance is claimed.
- **Financial:** no posting test, balance-change reconciliation, settlement, or withdrawal was executed.
- **External integrations:** no real provider, carrier, mail, or customer notification was contacted.
- **Performance/resilience:** no load, fault injection, capacity, or recovery claim is made.
- **Release:** a dirty worktree and missing signed release provenance and controls prevent a clean immutable release candidate.

## Resume conditions

Continue only in a new source-bound run after each required change or runtime identity change. Resolve the Admin runner parsing defect through the normal QA-script change/review path, then rerun the exact guarded case. Provide a safe authenticated Player route/session and fixture mechanism; an approved authenticated GET-only API runner; Gateway enrollment permission, local token handoff, synthetic assignment and app-level evidence; and an independently approved performance environment if capacity testing is required. Keep Maven migration work separate and non-destructive until separately authorized.
