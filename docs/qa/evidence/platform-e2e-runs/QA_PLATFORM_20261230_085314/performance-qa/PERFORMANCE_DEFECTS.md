# Performance QA Blockers and Defects

- **Parent run:** `QA_PLATFORM_20261230_085314`
- **Attempt:** `perf-readiness-20261230-01`
- **Source commit:** `5aff9836d25baf86acba3db2dd2fdfa7f50aec5`
- **Source fingerprint:** `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`

## Confirmed defects

None established. No workload or application behavior was executed.

## Readiness blockers (not application defects)

| ID | Status | Evidence / impact | Required resolution |
|---|---|---|---|
| PERF-BLOCK-TARGET-01 | BLOCKED | The parent checkpoint identifies only the functional `android-test` / `bingo_qa_test` target. No separately approved local disposable performance target or target identity evidence is present. Load against the functional target is prohibited. | Provision and document an independently approved isolated local performance backend/database, exact loopback URL, profile, restricted account, schema, and MySQL server identity. |
| PERF-BLOCK-HARNESS-01 | BLOCKED | Repository harness files exist, but `k6` is unavailable and required run-scoped target, resource, session/WebSocket, fixture, and pinned-version configuration is absent. | Make the reviewed pinned harness and synthetic fixtures available only after target approval. |
| PERF-BLOCK-FIN-01 | BLOCKED | Existing source SQL/counters are partial scaffolding, not an active parent-run guard. Financial QA checkpoint records missing separate authorization, approved fixture/environment, and immutable player-specific reconciliation. | Require separately authorized trusted fixtures and read-only before/after wallet, transaction, journal, and relevant business invariants for any approved mutation run. |

No remediation was attempted. No source, policy, parent checkpoint, or other
report was changed.
