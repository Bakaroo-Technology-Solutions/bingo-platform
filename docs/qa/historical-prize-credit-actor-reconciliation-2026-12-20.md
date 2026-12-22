# Historical Prize-Credit Actor Reconciliation Evidence

**Report date:** 2026-12-20
**Scope:** Historical wallet-credit recovery actor identity and journal reconciliation.
**Status:** Code-path defect confirmed and corrected; real-MySQL regression execution blocked by unavailable approved test database.

## Finding

Historical recovery validated a `PRIZE_WALLET_CREDIT` journal using the original claim reviewer (`bingo_win_claims.reviewed_by_user_id`). The recovery posting itself uses the entitlement settlement actor (`bingo_prize_entitlements.settled_by_user_id`), which is the Admin performing the actual credit. When those Admins differ, the journal correctly records the recovering Admin, but a subsequent recovery/reconciliation builds an expected posting with the reviewer and reports an actor mismatch.

The recovery flow now:

1. Validates the prize liability journal against the original claim reviewer.
2. Validates an existing payout journal against the entitlement's recorded settlement actor.
3. If the settlement actor is absent, validates all journal fields against the journal's recorded actor; the recorded actor must exist and be non-null.
4. Requires matching approved claim, entitlement, wallet transaction, and journal evidence before treating a credit as already complete.
5. Blocks conflicting/missing wallet or journal evidence rather than posting a second credit.
6. Keeps the settlement actor on the entitlement, the settlement actor on the immutable payout journal, and the recovery administrator on the audit entry. Audit metadata names all three roles explicitly.

The financial ledger backfill assessment now expects the claim reviewer for the liability posting and the entitlement settlement actor for the wallet-credit posting. Session settlement reconciliation reports actor mismatches for both journal stages. No historical journal is updated or deleted.

## Identity and record evidence

| Record | Authoritative identity |
|---|---|
| Approved claim | Original reviewer: `reviewed_by_user_id` |
| Prize liability journal | Original reviewer |
| Entitlement settlement metadata | Actual settlement actor: `settled_by_user_id` |
| Wallet-credit journal | Actual settlement actor: `actor_user_id` |
| Recovery audit entry | Administrator performing the current recovery/reconciliation; metadata also names reviewer and settlement actor |

Existing Admin entitlement detail already exposes “Reviewed by” and “Credited by”; no UI/API contract change was necessary.

## Regression coverage added

Real-MySQL tests in `GameOperationalReadinessIntegrationTest` cover:

- A claim reviewed by Admin A and recovered by Admin B, followed by recovery/reconciliation from A and a third Admin.
- Normal approval by Admin A immediately credits the wallet; Admin B's later reconciliation creates no second credit.
- Same-key replay, different-key retry, and concurrent recovery by distinct Admins.
- Reconciliation of an existing credit when the entitlement has no settlement actor, using the journal's actor without duplicating the credit.
- Missing payout journal, missing wallet transaction, mismatched amount, and mismatched currency.
- A recorded entitlement actor that conflicts with the journal actor; the recovery is blocked and neither record is overwritten.
- Transaction rollback when journal posting fails after the wallet write is attempted.
- Balanced payout journal lines, one wallet transaction, operation ID, amount, currency, settlement actor, and unchanged promotional balance.
- Reconciliation report visibility for a settlement-actor mismatch.

The tests are added as runnable integration tests, but could not execute here. The test class inherits `MySqlIntegrationTest`, which requires the explicitly isolated local MySQL 8 settings; no Testcontainers fallback is implicit.

## Validation evidence

| Check | Result |
|---|---|
| `mvn -f bingo-backend\pom.xml '-Dtest=FinancialLedgerBackfillServiceTest,WinClaimSessionSecurityTest,GameScheduledJobsTest' test` | **PASS** — exit code 0; 19 tests passed, 0 failed, 0 errors, 0 skipped. Maven compiled all 144 backend test source files, including the new MySQL integration tests. |
| Real-MySQL `GameOperationalReadinessIntegrationTest` execution | **BLOCKED** — attempted; exit code 1 before tests executed. The harness reported `BINGO_MAVEN_MYSQL_URL is required; integration tests never use Testcontainers implicitly`. The URL, username, and password are unset; Docker is unavailable. |
| Historical database reconciliation counts | **NOT ASSESSED** — no database snapshot was available. No production or QA data was accessed. |

No migration or database/API schema change was required. The implementation preserves immediate wallet credit on normal claim approval, the emergency prize-credit control, and existing journal immutability.

## Remaining verification

Run the new integration scenarios against the approved disposable MySQL 8 database. Review resulting test output and reconciliation rows before deployment. Until that is done, actor-specific recovery behavior is code-reviewed and compilation/unit-tested, but not confirmed by a real MySQL execution in this environment.
