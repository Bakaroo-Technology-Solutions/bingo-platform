# Sunset Bingo Financial Integrity Review

**Review date:** 2026-12-26  
**Branch:** `functional-review`  
**Financial readiness:** **NO-GO**

## Executive summary

The focused financial regression suites pass against a disposable MySQL 8
database, and one confirmed audit-attribution defect in session-cancellation
refunds was corrected. The review did not use production financial data or
modify persistent balances.

This is not a production reconciliation or release certification. A complete
single synthetic lifecycle spanning deposits, transfers, ticketing, prizes,
withdrawals, and cancellation was not executed. Historical production
reconciliation was not run, and there is no real independently trusted
payment-verification provider configured. Consequently, eligible SMS-matched
deposits remain unverified and cannot be automatically credited; the financial
ledger mappings and production posting controls remain subject to Finance
approval. These are release blockers, not conditions to bypass with synthetic
evidence.

## Changes and confirmed findings

1. **Cancellation reversal actor attribution — corrected.** The authorized
   cancellation actor is now forwarded from `BingoGameService` to
   `GameRefundService` and recorded on the linked ticket-sale reversal journal.
   The integration test exercises cancellation through the admin flow and
   verifies the journal's actor. Wallet refund amounts and the original
   transferable/promotional split are unchanged.
2. **Disposable MySQL test-port policy — corrected.** The Maven test guard can
   accept a non-default loopback port only when the isolated instance and port
   are explicitly approved. The dedicated `bingo_qa_maven_test` schema and
   `bingo_qa_maven_runner` account restrictions remain in force.
3. **Game integration assertions — made deterministic and session-scoped.**
   Tied-winner tickets now use an explicit winning card. Tests assert claims
   and sweep completion for their own session rather than treating
   application-wide sweep counts as session-local results.

No other confirmed production financial correctness defect was established by
this review's executed scope.

## Synthetic account balance evidence

The tied-winner integration scenario creates two synthetic players with
ETB 1,000.00 opening balances and buys one ETB 100.00 ticket per player. The
test asserts each balance is ETB 900.00 before automatic claim processing and
remains ETB 900.00 afterward. Claim detection creates reviewable claims but
does not credit either wallet.

| Synthetic account | Opening transferable balance | After one ticket | After claim detection | Difference caused by claim detection |
|---|---:|---:|---:|---:|
| Player A | ETB 1,000.00 | ETB 900.00 | ETB 900.00 | ETB 0.00 |
| Player B | ETB 1,000.00 | ETB 900.00 | ETB 900.00 | ETB 0.00 |

These are component-test balances, not a connected deposit-to-withdrawal
lifecycle or evidence of live funds.

## Ledger and reconciliation results

- `FinancialLedgerServiceTest`, `FinancialLedgerMutationIntegrationTest`,
  `FinancialLedgerIntegrityIntegrationTest`, and
  `FinancialLedgerBackfillParityIntegrationTest` passed.
- The integrity integration test deliberately seeds missing-line,
  unbalanced, synthetic, balanced, and wallet-difference fixtures; the
  read-only query service reports the expected exceptions and separates
  transferable from promotional liabilities.
- Dashboard integration tests passed. Financial flow aggregation excludes
  synthetic journals and does not treat deposit or wallet-liability postings
  as gaming revenue.
- Deposit, wallet, payment-gateway, game, and reporting integration tests
  passed in the isolated database. These cover component workflows and
  concurrency/idempotency cases; they do not prove that every listed domain
  reconciles together in a single scenario.

### Historical reconciliation inventory

This is the read-only inventory to run against an authorized, production
snapshot. **It was not executed against production.** No production database
connection or historical balances were available or used.

| Inventory area | Existing read-only evidence path | Result for production history |
|---|---|---|
| Missing-line and unbalanced journals by currency | `FinancialLedgerQueryService.unbalancedJournals` | Not assessed |
| Per-player transferable/promotional wallet-to-ledger differences | `FinancialLedgerQueryService.reconcileWallets` | Not assessed |
| Source-record coverage, duplicate candidates, and ambiguous backfill evidence | Read-only ledger-backfill report/preview | Not assessed |
| Provider statement coverage and gateway reconciliation exceptions | `PaymentGatewayFinancialReconciliationService` and provider reconciliation reports | Not assessed |
| Historical actor, reversal-link, and entitlement exceptions | Existing journal details, audit records, and historical recovery/reconciliation workflows | Not assessed |

Do not resolve any historical difference by changing a wallet balance or
rewriting a posted journal. Preserve the source record and audit evidence;
remediation requires independently reviewed, explicitly authorized postings.

## Test evidence

**Environment:** disposable local MySQL 8.0.36 on loopback port 3311, with only
the restricted test account granted access to `bingo_qa_maven_test`. The
connection used `serverTimezone=UTC`, matching the checked-in application
datasource configuration. Synthetic financial testing was enabled only for
this disposable test run. The temporary database container was removed after
the run; no existing MySQL service or database was used.

**Focused Maven regression command:** `mvn -Dtest=MavenTestDatabasePolicyTest,FinancialLedgerServiceTest,FinancialLedgerQueryServiceTest,FinancialLedgerDashboardOverviewTest,FinancialLedgerBackfillServiceTest,FinancialLedgerIntegrityIntegrationTest,FinancialLedgerMutationIntegrationTest,FinancialLedgerBackfillParityIntegrationTest,FinancialLedgerDashboardIntegrationTest,WalletIntegrationTest,PaymentGatewaySecurityIntegrationTest,PaymentGatewaySchemaIntegrationTest,DepositBankAccountIntegrationTest,GameOperationalReadinessIntegrationTest test`

| Suite | Tests | Passed | Failed | Errors | Skipped |
|---|---:|---:|---:|---:|---:|
| Focused financial, wallet, payment, and game regression group | 216 | 216 | 0 | 0 | 0 |
| Final game integration rerun after balance/assertion updates | 62 | 62 | 0 | 0 | 0 |

The focused group completed with Maven exit code 0. The game rerun also
completed with exit code 0. Surefire XML/text evidence is available in the
local `bingo-backend/target/surefire-reports/` build output and is not
committed as a separate log artifact.

The integration suites load the Spring application context and use real
MySQL. No standalone application/browser E2E or production provider
verification run was performed.

## Blockers and release decision

1. **No production-authorized independent deposit verifier is configured.**
   SMS is matching evidence only. Automatic deposit approval and wallet credit
   must remain disabled until a real authorized provider/evidence integration
   is approved and validated.
2. **No complete connected synthetic lifecycle was executed.** The passing
   component suites do not replace the requested end-to-end scenario across
   all financial domains.
3. **No historical production reconciliation was run.** Production balances
   and historical records remain unassessed.
4. **Finance has not approved the draft ledger/account mappings and release
   controls.**

**Decision: NO-GO for production financial posting or a claim of complete
financial reconciliation.** Continue to preserve fail-closed verification,
approval, emergency-suspension, and historical-remediation controls.
