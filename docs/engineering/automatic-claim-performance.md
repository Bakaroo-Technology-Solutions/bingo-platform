# Automatic claim processing performance

## Changes

Automatic winning claims now run on a dedicated, single-thread Spring task scheduler. The live game-start and draw scheduler no longer waits for claim evaluation, so a slow reconciliation cannot extend its fixed-delay cycle. Claim processing remains in the backend and uses the existing Admin Scheduled Processes health view.

For a session evaluation, configured patterns now share one ordered draw-history read, one sold-ticket read (with ticket owners fetched), and one parsed grid per ticket. Patterns still resolve independently at their earliest winning draw, and tied winning tickets remain in ascending ticket-ID order. Claim validation and persistence continue in the existing session transaction with the existing outbox behavior.

An active session stores the last successfully evaluated draw sequence and ticket count. If both remain unchanged, a lightweight non-locking probe skips history evaluation and avoids taking the game-session row lock. New draws or ticket sales invalidate the checkpoint. Failed evaluations do not advance it, so a later sweep or backend restart retries the work. Closed-session recovery remains governed by the existing completed-sweep marker and reconciliation flow.

## Verification and baseline

`GameWinnerServiceTest.batchEvaluationMatchesIndependentHistoricalEvaluationsAndLoadsSnapshotOnce` compares the batch result against independent full-history evaluation for four patterns over two tickets and 75 draws. It also verifies one ticket query and one draw-history query for the batch. Before this change, the implementation performed one ticket query and one draw-history query per pattern: for four patterns, those data reads were 8 versus 2 (75% fewer). The regression test confirms the new count; the old count is a source-level baseline, not a timed database benchmark. Existing cent-allocation tests continue to check financial conservation and stable ordering.

Focused tests run on 2026-12-20 with Maven/JDK 25:

```text
mvn "-Dtest=GameWinnerServiceTest,GameScheduledJobsTest,ScheduledProcessMonitoringServiceTest" test
Tests run: 14, Failures: 0, Errors: 0, Skipped: 0
```

The integration database is configured through `BINGO_MAVEN_MYSQL_*`; those variables are absent in this environment. No disposable MySQL instance or synthetic-load harness was available, so the requested 100/1,000/5,000-ticket datasets, 10 simultaneous games, concurrent Player/notification load, p50/p95 draw delay, lock contention, CPU, memory, and connection-pool measurements were not run. No latency or resource-use improvement is claimed from the query-count reduction alone.

## Follow-up load test

Run the same commit before and after against an isolated disposable MySQL schema. Seed 10 active games at each ticket cardinality (100, 1,000, and 5,000), configure multiple patterns, and issue concurrent Player reads/purchases and notification dispatch while the draw and claim schedulers run. Capture at least 30 minutes after warm-up. Compare p50/p95 draw scheduling delay, claim duration and creation latency, SQL query counts, session-row lock wait, CPU, heap, connection-pool occupancy, and retried/failed operations. Confirm each generated claim set and allocated amount against a full-history reference run before interpreting performance results.
