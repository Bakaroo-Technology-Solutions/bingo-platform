# Scheduler Regression Results

## Focused automated results

| Validation | Result |
|---|---|
| Maven focused unit tests: `AndroidTestScheduledJobSafetyGuardTest`, `GameScheduledJobsTest`, `AuditLogAspectTest` | **PASS** - 26 tests, 0 failures, 0 errors, 0 skipped. |
| `Test-AndroidTestBackendPolicy.ps1` | **PASS** - datasource, identity and Functional/Maven Flyway history policy regressions. |
| `Test-AndroidTestE2EPolicy.ps1` | **PASS** - rejects missing/unsafe configuration and unverified runtime identity; status reporting distinguishes completed, failed and unreached markers. |
| `python scripts/qa/validate-qa-agents.py --require-repo` | **PASS** - structural repository validation; does not certify local MCP connectivity or application behavior. |
| `git diff --check` | **PASS**. |
| Guarded start and same-parent Backend preflight | **PASS** - android-test, bingo_qa_test V172, backend readiness READY, all effective state-changing job flags false. |
| Live stopped and fresh-runtime observations | **PASS** - see [scheduler-isolation-report.md](./scheduler-isolation-report.md). |

The focused unit command was:

```powershell
mvn -f .\bingo-backend\pom.xml '-Dtest=AndroidTestScheduledJobSafetyGuardTest,GameScheduledJobsTest,AuditLogAspectTest' test
```

The test classes cover:

- ordinary android-test defaults disable all 11 state-changing controls;
- contradictory global controls, missing job flags, enabled financial
  simulation and enabled external delivery fail closed;
- explicitly authorized isolated job tests require the exact run ID, exact
  allowlist and `bingo_qa_test` identity;
- disabling state-changing game jobs prevents automatic session starts,
  draws, claim processing and overdue reports; independent job controls remain
  testable;
- non-QA scheduling defaults remain enabled;
- scheduled polling and in-memory health snapshots are not falsely written
  as mutation-audit records.

Deposit/withdrawal settlement and financial posting were not invoked. The
android-test safety guard rejects financial posting/simulation controls, and
the live runtime reports `scheduledJobsMayPostFunds=false`. No real payment
provider or external notification provider was contacted.

## Integration boundary

No Maven integration test or schema operation was run. The separate
`bingo_qa_maven_test` database remains at Flyway V18 while the source is V172.
No migration, reset, drop, grant change or repair was performed. That blocker
does not invalidate the focused unit tests or the live functional-database
isolation evidence.

## Requested regression assertions

| Assertion | Evidence |
|---|---|
| 1. Ordinary android-test startup disables state-changing jobs. | Profile YAML, fail-closed guard test, live runtime identity. |
| 2. No unauthorized session starts automatically. | Independent session-start flag false; game-job unit test; 309-second live state snapshot unchanged. |
| 3. No unauthorized automatic draw occurs. | Draw flag false; game-job unit test; draw event count/max ID unchanged. |
| 4. No unauthorized claim sweep occurs. | Claim flag false; game-job unit test; audit action count unchanged. |
| 5. No unauthorized policy activation occurs. | Policy flag false; missing-setting/allowlist guard tests; audit count unchanged. |
| 6. No unauthorized deposit or withdrawal processing occurs. | Matching/reconciliation/retention and simulation controls false; no scheduled withdrawal processor found; no posting attempted. |
| 7. No unauthorized notification delivery occurs. | Dispatch/reminder, external-delivery and FCM false; loopback-only SMTP sink. |
| 8. Financial posting remains disabled. | Guard tests and live `scheduledJobsMayPostFunds=false`; wallet/ledger aggregates unchanged. |
| 9. Unsafe QA configuration fails closed. | Contradictory controls, absent per-job flag and enabled financial/external controls are rejected by unit tests. |
| 10. Explicitly authorized isolated scheduler scenarios remain testable. | Exact-run/exact-allowlist/isolated-schema unit tests. No scheduled scenario was enabled in the live run. |
| 11. Non-QA scheduling defaults remain unchanged. | Focused `nonQaSchedulingDefaultsRemainEnabled` regression passes. |

These are focused automated and local runtime checks, not a resumption of the
125-case platform functional test inventory.
