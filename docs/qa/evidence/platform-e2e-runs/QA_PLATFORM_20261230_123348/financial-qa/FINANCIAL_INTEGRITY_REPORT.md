# Financial Integrity Control / Reconciliation Precheck

**Status:** Bounded controls and aggregate checks **PASS**; transaction-level
verification, candidate-SMS behavior, and full reconciliation **BLOCKED**.
No financial transaction was attempted.

| Baseline | Value |
|---|---|
| Parent run | `QA_PLATFORM_20261230_123348` |
| Attempt | `financial-control-precheck-01` |
| Executed | `2026-12-30T12:47:43.2184527-05:00` |
| Source commit | `e58d792cdad724f8dc8723b3d6c58360ae14073d` |
| Parent source fingerprint | `2B5219C38B50F480480F911639E204E01F1A18777C5F303A5058D8740172AE0C` |
| Backend-only source fingerprint | `82ECAA2B3139627E13CD0090F2083DCFA582A61C9693EDC8A19DFE4A05B40F3D` |
| Backend artifact SHA-256 | `C47E1D0A9CD4F0E9C1D22A00DFD7DD32760B972F52475D9186080BECCF297D69` |
| Runtime | `android-test`; `http://127.0.0.1:8080`; `bingo_qa_test`; Flyway V172 |
| Runtime identity evidence | Parent `backend-identity.json`, PID 41432 and recorded start time matched the current loopback listener/process |

## Scope and safeguards

This was a bounded read-only precheck only. No application request, credentialed
UI action, financial posting, approval/rejection, fixture creation, provider
call, scheduler invocation, state mutation, concurrency/load/fault test, or
database write was performed. No application synthetic role credential was
used. The functional database verifier was loaded from the approved local
DPAPI-protected store into a PowerShell process and removed from that process
after the queries. No password, raw grant line, account/player identifier,
balance, payment reference, or row-level evidence was emitted or retained.

The parent run's guarded `FunctionalInfrastructure` and `Backend` preflights
were `READY`; its parent backend identity is bound to the requested commit and
fingerprint. Current listener/PID/start-time evidence matched that recorded
backend. The read-only verifier independently confirmed the exact local
schema/port, no active role, and only global `USAGE` plus schema-scoped
`SELECT`. All connected SQL used the process-scoped verifier.

## Current controls

| Control | Observed value | Status / boundary |
|---|---:|---|
| Runtime financial posting and simulation | Disabled | PASS — parent runtime identity, source/artifact bound |
| Runtime draw scheduler | Disabled | PASS — parent runtime identity; this does not assert every non-draw background process is disabled |
| Database deposit automation | Paused (`1`) | PASS — read-only singleton flag; unchanged on a second read |
| Database prize settlement | Disabled (`0`) | PASS — read-only singleton flag; unchanged on a second read |
| Gateway automatic matching | Enabled (`1`) | Observed only. Matching is not settlement authorization; candidate-SMS/no-credit behavior was not exercised. |

The posting and settlement controls remain fail-closed. The gateway matching
setting being enabled is not evidence that an event was trusted or credited.
No candidate event/match rows were present in the aggregate snapshot, but the
absence of a candidate simulator means the no-unsolicited-credit scenario is
not proven.

## Actual model and aggregate snapshot

The query discovered 62 finance/payment-related base tables, including
`wallets`, `wallet_transactions`, `deposit_claims`, deposit evidence and
accounting tables, `wallet_withdrawal_requests`, wallet-adjustment and transfer
tables, signup reward tables, prize entitlements, payment-gateway event/match
and reconciliation tables, and the financial ledger. Only table names and
aggregate counts were used; no row identifiers or monetary values were
selected.

| Aggregate | Count |
|---|---:|
| Wallet rows | 1 |
| Wallet transaction rows | 0 |
| Deposit claim / statement / verification / accounting-journal rows | 0 |
| Withdrawal request rows | 0 |
| Wallet adjustment request / journal rows | 0 |
| Wallet transfer rows | 0 |
| Signup reward policy / eligibility / grant rows | 0 |
| Prize entitlement rows | 0 |
| Gateway event / deposit-match rows | 0 |
| Ledger account definitions | 13 |
| Ledger journal / journal-line rows | 0 |
| Gateway processing-run rows | 4,919 |
| Gateway daily reconciliation report / finding rows | 1 / 9 |
| Gateway job-lease rows | 2 |

The gateway processing-run, reconciliation, and lease values are aggregate
counts only. Their records, result codes, and financial effects were not
inspected; the nine finding rows cannot be classified from this precheck.

## Aggregate integrity and boundary results

The actual source accounting mapping treats `PLAYER_WALLET_LIABILITY` and
`PLAYER_PROMOTIONAL_WALLET_LIABILITY` as the wallet liability accounts. The
wallet-to-ledger mismatch check followed the source reconciliation logic:
balances were compared internally in SQL, while only the mismatch count was
returned. No balances or player/account keys were projected.

| Check | Result | Status |
|---|---:|---|
| Journals with fewer than two lines or unequal debit/credit totals | 0 | PASS |
| Journal lines without a journal | 0 | PASS |
| Negative available-wallet balances | 0 | PASS |
| Wallet-to-nonsynthetic-ledger mismatch count | 0 | PASS, aggregate-only |
| Synthetic ledger journal rows | 0 | PASS, aggregate-only |
| Difference between two financial table-count / integrity snapshots, 2 seconds apart | None | PASS, aggregate-only |
| Difference between two database-control flag reads, 2 seconds apart | None | PASS |

These are point-in-time aggregate checks, not immutable row-level before/after
evidence. The repeated snapshots support that the selected aggregates and
control flags did not change during this attempt; they do not prove all rows,
all unrelated data, or balances were unchanged over a longer interval. No
financial writes were made by this specialist.

## Test outcomes

| Stable ID | Check | Status | Evidence level |
|---|---|---|---|
| `FIN-PRE-01` | Parent runtime identity and posting/draw-scheduler controls | PASS | CONNECTED_READ_ONLY |
| `FIN-PRE-02` | Exact functional verifier identity and grant scope | PASS | CONNECTED_READ_ONLY |
| `FIN-PRE-03` | Aggregate financial-model, journal-balance, negative-wallet, and wallet/ledger checks | PASS | CONNECTED_READ_ONLY_AGGREGATE |
| `FIN-PRE-04` | Repeated aggregate and control-flag state boundary | PASS | CONNECTED_READ_ONLY_AGGREGATE |
| `FIN-01` | Deposit posting / trusted-evidence reconciliation | BLOCKED | CONNECTED_READ_ONLY_PRECHECK |
| `FIN-PRE-05` | Candidate-SMS match produces no unsolicited credit | BLOCKED | CONNECTED_READ_ONLY_PRECHECK |
| `FIN-RECON-01` | Complete provider/gateway/deposit/wallet/ledger/admin reconciliation | BLOCKED | CONNECTED_READ_ONLY_PRECHECK |
| `FIN-PRE-06` | Current workspace still matches parent full-source fingerprint | BLOCKED | STATIC |

No positive financial scenario was executed or promoted to PASS. No unsolicited
credit test was performed; there was no approved run-specific local SMS/candidate
ingestion simulator or provider settlement simulator. The parent readiness
report records financial posting approval as blocked.

## Source-baseline boundary

The requested parent manifest and live backend identity remain tied to the
requested source fingerprint and artifact. A later independent workspace check
computed full-repository fingerprint
`CD5A115B709488A1CCEEE859F697D188BE3D90D97E02305E285DDE8E230355D0`, not the
parent fingerprint. Git status showed an untracked Player integration-test
file outside the QA-evidence exclusions; this specialist did not create, read,
or modify that file. Therefore the running backend identity is proven against
the parent artifact, but the current whole-worktree fingerprint is not the
parent fingerprint. Do not treat this as a source defect or silently rebase
this attempt; parent/orchestrator should resolve the changed workspace or
record a new baseline before further cross-component execution.

## Blockers and exact approvals required

1. **`FIN-POSTING-001` — positive posting remains unauthorized.** Before any
   deposit, withdrawal, adjustment, transfer, reward, claim, prize, or other
   positive posting scenario, obtain:
   - written **Finance/Accounting** approval of the transaction-specific
     accounting rules, source evidence, amounts/precision, reversals, exact-once
     semantics, and reconciliation;
   - **Product** approval of eligibility, lifecycle, limits, and expected
     outcomes;
   - **Security** approval of role separation, authorization, audit, and
     approved synthetic identities;
   - **Operations** approval of a separately provisioned isolated local test
     environment, external-service isolation, recovery boundaries, and retained
     evidence;
   - **DBA** provisioning/approval of the exact isolated schema, scoped
     identities/grants, current migration state, and approved fixtures. A
     persistent `bingo_qa_test` schema is not itself a financial approval.
2. **`FIN-SMS-SIM-001` — no-credit behavior is not provable.** The
   **Payment Gateway owner** and **Operations** must approve/provide a local
   synthetic candidate-ingestion simulator; **Product, Finance/Accounting, and
   Security** must approve expected matching-versus-settlement behavior and
   authorization/audit boundaries. Keep posting disabled. Do not use a real
   carrier, SMS provider, or payment provider.
3. **`FIN-RECON-001` — full reconciliation remains incomplete.** **Finance/
   Accounting** must approve the ledger mapping and reconciliation rules;
   **Product, Security, Operations, and DBA** must approve the scenario,
   fixtures, isolation, and read-only before/after evidence. Gateway/provider
   evidence and administrative reports must be locally simulated or otherwise
   remain untested; no external provider call is authorized.
4. **`FIN-BASELINE-001` — current workspace fingerprint drift.** The
   **orchestrator/repository owner** must resolve the unrelated untracked source
   file or establish a new source-bound run before subsequent work. No source
   changes are requested by this report.

## Defects and release implication

No confirmed financial defect was established by this bounded precheck. The
aggregate findings and current gateway matching setting are not, by themselves,
evidence of an accounting defect. They do not establish posting behavior under
candidate input, retries, concurrent requests, notification failures, or
recovery.

Recommend **NO-GO** for financial posting and complete financial certification
until the above approvals, authorized isolated fixtures, candidate no-credit
evidence, immutable transaction-level reconciliation, and current source
baseline are available. This precheck does not change the parent platform
release decision.

## Supporting read-only queries

Protected verifier identity/grants:

```sql
SELECT DATABASE(), CURRENT_USER(), @@port, CURRENT_ROLE();
SHOW GRANTS FOR CURRENT_USER();
```

The 62-table inventory used `information_schema.tables` filtered to finance,
wallet, deposit, withdrawal, transfer, reward, prize, ledger, statement, and
gateway table names. It generated a `COUNT(*)` for each returned base table.

Journal and negative-wallet aggregate checks:

```sql
SELECT COUNT(*)
FROM (
  SELECT j.id
  FROM financial_ledger_journals j
  LEFT JOIN financial_ledger_journal_lines l ON l.journal_id = j.id
  GROUP BY j.id
  HAVING COUNT(l.id) < 2
     OR ROUND(COALESCE(SUM(l.debit_amount), 0.00), 2)
        <> ROUND(COALESCE(SUM(l.credit_amount), 0.00), 2)
) bad;

SELECT COUNT(*)
FROM wallets
WHERE available_balance < 0;
```

Wallet-to-ledger aggregate mismatch logic follows
`FinancialLedgerBackfillService.countWalletMismatches`: compare transferable
and promotional wallet balances to the corresponding owner/currency ledger
totals, return only the number of mismatching owner/currency keys. Account
values and keys were not retained.

## Evidence locations

- Parent backend identity: `../backend-identity.json`
- Parent guarded backend preflight: `../attempts/Backend-poststart-01/readiness.json`
- Run manifest: `../run-manifest.json`
- Redacted evidence directory: `redacted-evidence/` (no row-level evidence retained)
- Raw DB output/logs: none created by this attempt
