# Sunset Bingo Performance and Concurrency Assessment

**Assessment date:** 2026-12-26  
**Repository:** `Bakaroo-Technology-Solutions/bingo-platform`  
**Branch / HEAD:** `functional-review` / `785f6f21ef931e297684e869d391d2f80d36e3fc`  
**Source state:** The worktree was already dirty before this assessment, including game draw, claim, scheduler, and monitoring files. This report describes the inspected worktree; the results must not be attributed to the HEAD commit alone. This assessment made no application or load-harness code changes.

## Executive verdict

**NO-GO to declaring 1,000 concurrent players supported.** Capacity at 100, 250, 500, and 1,000 players is unmeasured, not demonstrated to fail. No workload was sent: the approved disposable-target flag, target identity, resource ceilings, fixtures, and performance-only credentials were absent, and `k6` was not installed. The existing runner refused at its first approval gate before making a target request.

No measured application bottleneck or financial/draw correctness defect was established. Consequently, no production optimization is justified by this assessment. The identified issues are acceptance-coverage and measurement gaps that must be closed before a capacity claim.

## Environment and execution evidence

| Check | Result |
|---|---|
| Current branch and HEAD | `functional-review`, `785f6f21ef931e297684e869d391d2f80d36e3fc` |
| Worktree | Dirty before assessment; see source-state note above |
| Docker daemon | Available; this does not establish that any running service is an approved target |
| k6 | Not installed |
| Disposable approval, origin, VU/RPS/DB ceilings | Not configured |
| Synthetic-player fixture and pinned k6 version | Not configured |
| Performance guard token and MySQL URL/username/password | Not configured; schema/server identity was not verified |
| Runner preflight | Invoked for the 100-player read mode; refused with “Set DISPOSABLE_TARGET_APPROVED=YES only after independently verifying a disposable environment.” No k6 process or API request followed |

No application startup, database connection, k6 run, or resource sampling was attempted. No production, shared-QA, or unverified local target was contacted.

### Staged workload results

| Concurrent players | Status | VUs / requests | Result |
|---:|---|---:|---|
| 100 | BLOCKED | 0 / 0 | Approval and prerequisites absent |
| 250 | BLOCKED | 0 / 0 | Approval and prerequisites absent |
| 500 | BLOCKED | 0 / 0 | Approval and prerequisites absent |
| 1,000 | BLOCKED | 0 / 0 | Approval and prerequisites absent |

**Load-test totals:** 0 executed, 0 passed, 0 failed, 4 blocked. These are blocked stages, not successful tests. No latency, throughput, resource, recovery, or financial-under-load result is available; therefore no graphs or before/after measurements can be supplied.

## Existing load-test configuration

The existing [player-backend performance README](../../performance/player-backend/README.md), [k6 scenario](../../performance/player-backend/k6/game-load.js), and [PowerShell runner](../../scripts/performance/Invoke-PlayerBackendLoad.ps1) provide a useful guarded foundation:

- The runner accepts only 100, 250, 500, or 1,000 players, requires explicit VU/RPS/database connection ceilings and a pinned k6 release, and requires synthetic fixtures outside the repository.
- Backend identity is guarded by a dedicated `bingo_perf_<run>` schema, server UUID, restricted `bingo_perf_runner` account, schema-only grants, and an Hikari ceiling. The target endpoint is limited to the `performance-test` profile and requires a separate performance-only token.
- The k6 read mode exercises session retrieval, ordered REST draw replay, and authenticated STOMP draw subscriptions. Mutation modes include ticket purchase, idempotent retry, claim submission/retry, prize-entitlement settlement race, and expired JWT checks.
- Read runs configure an RPS cap and emit request, WebSocket-connect/reconnect, and draw-delivery trend statistics. The runner records host CPU and available memory every five seconds and optionally samples explicitly named containers.
- [The MySQL resource snapshot](../../performance/player-backend/mysql/resource-snapshot.sql) and [run reconciliation SQL](../../performance/player-backend/mysql/reconcile-run.sql) are read-only.

### Acceptance and coverage gaps

1. The k6 thresholds currently assert selected correctness counters, but do not gate request p50/p95/p99, error rate, throughput, WebSocket delivery/reconnect latency, or scheduler/claim delay against owner-approved targets. The README explicitly says no capacity target has yet been set or met.
2. CPU and available-memory readings are recorded, not enforced as abort ceilings. The run configuration has VU, RPS, and DB connection caps, but no CPU or memory cap. JVM/GC, Hikari utilization, DB CPU/memory/disk, and query-per-event measurements require separate monitoring not supplied by this runner.
3. `performance-test` sets `app.jobs.enabled: false`; it cannot exercise scheduled live draws or automatic claim creation. Do not enable jobs in this guarded profile as an ad hoc workaround. A scheduler-enabled, isolated test design must retain the database identity guard.
4. The k6 run accepts one `SESSION_ID`; it does not demonstrate multiple simultaneous game sessions. There are no current workload modes for concurrent authentication, lobby refresh, bulk purchases, claim approval, wallet refresh, notification delivery, or payment-gateway ingestion.
5. REST replay checks ordered continuity when replay is invoked. WebSocket sequence gaps are recorded, but they do not have a threshold, and the scenario does not perform a recovery replay after a live WebSocket gap. Draw-sequence recovery therefore remains unverified.
6. The read-only reconciliation checks selected duplicate purchase/prize postings and claim/entitlement cardinality. It does not, by itself, prove balanced journals, full wallet-to-ledger reconciliation, player/session limits, prize allocation correctness, or all financial-operation origins under load.

## Source-level architecture review

### WebSocket delivery and authorization

- The backend uses Spring’s in-process simple broker for `/topic` and `/queue`, with a one-thread heartbeat scheduler ([`GameWebSocketConfig`](../../bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/game/websocket/GameWebSocketConfig.java#L33)).
- STOMP CONNECT validates the bearer token; subscriptions validate current account/session state and game access. A separate outbound interceptor checks current user/session state before protected deliveries ([JWT interceptor](../../bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/game/websocket/GameWebSocketJwtChannelInterceptor.java), [revocation interceptor](../../bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/game/websocket/GameWebSocketRevocationChannelInterceptor.java)).
- The outbound path calls `loadById`, which calls `userRepository.findById`, for each protected delivery. This is a query-amplification risk to measure at fan-out; no per-event query count or broadcast latency was captured. Do not weaken revocation checks based on this source-only observation.
- Draw events are broadcast after transaction commit ([`GameDrawBroadcastListener`](../../bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/game/websocket/GameDrawBroadcastListener.java#L17)). Multi-instance broker behavior and cross-node fan-out are not established by the current in-process broker configuration.

### Draw and claim processing

- The live draw path uses `SecureRandom`, locks the game-session row, checks prior draws, persists the next draw, and publishes after the transaction. Database uniqueness constraints protect session sequence, number, and operation identity ([`GameLiveDrawService`](../../bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/game/websocket/GameLiveDrawService.java), [`DrawEvent`](../../bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/game/entity/DrawEvent.java#L19)).
- Source inspection shows each draw may read the last draw, count events, and load ordered history to select from remaining numbers; it may also inspect accepted claims. This is a measurement target, not a confirmed bottleneck.
- Automatic claims run on a dedicated single-thread scheduler and process session IDs in pages; active-session sequence/ticket-count checkpoints can skip unchanged evaluations ([scheduler](../../bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/game/service/AutomaticClaimSchedulerConfiguration.java#L19), [`BingoGameService`](../../bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/game/service/BingoGameService.java#L1407)).
- The earlier [automatic-claim performance note](./automatic-claim-performance.md) records a source/test query-count reduction for four patterns (8 data reads to 2) and a focused test run dated 2026-12-20. It explicitly characterizes that as a query-count baseline, not timed database evidence. It is not a benchmark for this assessment.

## Findings and severity

| Severity | Finding | Classification / impact |
|---|---|---|
| High | No approved isolated target, thresholds, or k6 installation; all capacity stages blocked | Acceptance blocker; no capacity or production-readiness claim is supportable |
| High | Scheduled draws and automatic claims are disabled in the performance profile | Required scheduled-game scenarios cannot be measured with the current profile |
| Medium | Latency/error/recovery thresholds are incomplete, and WebSocket gaps are observational only | A nominally successful run would not establish all requested acceptance criteria |
| Medium | Current scenario set covers one prepared session and a subset of player/game mutations | Requested multi-game, bulk, admin, notification, wallet, and gateway workloads remain uncovered |
| Informational | Outbound authorization re-loads account state per protected delivery; game draw path performs several history reads | Potential hotspots only; no optimization recommended absent measurements |

No application defect was confirmed by runtime evidence. No financial or gameplay correctness result is claimed.

## Recommendations and release gates

1. Obtain written approval from the performance-environment owner for a dedicated backend and disposable MySQL server/schema, including exact target identity, restricted account, permitted run window, synthetic fixtures, and total connection budget.
2. Agree and record latency percentiles, minimum throughput, maximum error rate, recovery criteria, and CPU/memory/database ceilings before any run. Do not infer these from this assessment or select them after seeing results.
3. Install and pin the approved k6 release; add enforceable acceptance thresholds and resource-ceiling handling before calling the stages pass/fail. Arrange protected monitoring for JVM/GC, Hikari, database CPU/I/O/locks, and WebSocket/query metrics.
4. Design an isolated scheduler-enabled scenario that proves automated draw and claim timing without weakening the performance database guard. Extend fixtures and scenarios for multiple sessions, bulk purchases, claim approval, wallet/notification flows, and gateway ingestion only where those components are part of the approved isolated stack.
5. Exercise WebSocket interruption and reconnect, then replay REST history and reconcile the recovered sequence. Reconcile all relevant journals, wallet balances, ticket limits, claim entitlements, and prize credits with read-only checks after mutation stages.
6. Advance strictly 100 → 250 → 500 → 1,000 only after the prior stage meets the pre-approved correctness and resource gates. Stop on any breached limit.
7. Keep the current simple broker until measurements justify a scaling change. Treat multi-instance WebSocket fan-out as unproven; evaluate a shared broker only if measured capacity or deployment requirements establish the need.

## Final status

- **Measured supported capacity:** None established.
- **Confirmed application bottleneck / improvement:** None established; no optimization implemented.
- **Performance results and graphs:** Not available; no workload ran.
- **Readiness for a 1,000-player capacity claim:** **NO-GO / UNMEASURED**.
