# Financial Integrity Precheck

**Parent run:** `QA_PLATFORM_20261230_085314`  
**Attempt:** `financial-control-precheck-20261230-0931-01`  
**Executed:** `2026-12-30T09:33:13.949-05:00`  
**Source commit:** `5aff9836d25baf86acba3db2dd2fdfa7f50aec5`  
**Parent source fingerprint:** `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`  
**Scope:** bounded, read-only finance-control precheck only

## Outcome

**Read-only precheck: PASS. Positive posting and a new Player reward fixture:
BLOCKED.** This is not financial-posting approval, a financial transaction
test, a balance reconciliation, or an E2E PASS. The platform release decision
remains NO-GO as recorded by the current QA blockers and release-readiness
policy.

No application source, QA policy, runtime configuration, service, database
row, or parent/orchestrator checkpoint was changed. No application request,
financial posting, fixture creation, test runner, or provider call was made by
this attempt. Only SELECT/SHOW read-only database queries and local process/
source identity inspection were performed.

## Runtime and source identity

- The parent manifest records the requested source commit and full source
  fingerprint. The current `HEAD` matched the source commit.
- The backend-specific source fingerprint check returned
  `2E509856E4E03B8864D435C871D9A045B7B91BE073FC69846B457EB63F5A933C`, matching
  the parent backend identity's `backendSourceFingerprint`. This backend-only
  value is distinct from the parent manifest's full-repository fingerprint.
- The parent identity records the `android-test` profile, functional schema,
  Flyway V172, and `financialPostingAndSimulation=disabled`.
- The existing backend PID `27048` remained present with the recorded start
  time, and exactly one listener for that PID was observed on
  `127.0.0.1:8080`. It was not started, stopped, restarted, or modified.
- The worktree had 16 pre-existing tracked changes at inspection. This
  specialist did not modify them. The parent source fingerprint is taken from
  the parent manifest; it was not independently recomputed as a full-repository
  fingerprint by this attempt.

The runtime flag result is inherited from the verified parent backend identity
for this same process; this attempt did not query a configuration endpoint or
inspect secret-bearing process environment. The checked-in defaults also set
`app.qa.synthetic-financial-tests-enabled`, wallet deposit simulation, and
wallet adjustment simulation to `false`. The source defaults are corroborating
static evidence, not a substitute for the parent runtime record.

## Exact local read-only database identity

A fresh query through the protected local Functional verifier returned the
exact schema `bingo_qa_test`, authenticated account
`bingo_qa_functional_ro@127.0.0.1`, port `3306`, and active role `NONE`.
`SHOW GRANTS` was checked in-process; the result matched only global `USAGE`
and `SELECT` on the exact `bingo_qa_test` schema. No write privilege, active
role, or grant option was present. The credential remained in the local
DPAPI-protected store and was not output or retained in evidence.

## Campaign, reward, and ledger aggregate snapshot

The implemented campaign/reward model uses `signup_reward_policies` for
triggered promotional campaigns. The following aggregate-only query was run
against the verified read-only identity. It selected no player/account
identifiers, monetary values, balances, references, or transaction rows.

| Aggregate | Count |
|---|---:|
| Reward/campaign policy rows | 0 |
| Enabled policy rows | 0 |
| Enabled, effective, nonzero policy rows | 0 |
| Reward eligibility rows | 0 |
| Reward grant rows | 0 |
| Wallet transaction rows | 0 |
| Financial ledger account definitions | 13 |
| Financial ledger journal rows | 0 |
| Financial ledger journal-line rows | 0 |

The 13 ledger-account rows are chart-of-account definitions, not posted
financial activity. Zero journal and journal-line rows were observed at query
time. No wallet balances were selected. The zero aggregate counts do not
establish a per-player before/after delta and do not prove any account balance.

## Player fixture context and conclusions

The parent Player evidence records one local login attempt that returned
`409 PLAYER_ALREADY_LOGGED_IN`; it was not retried, no session was invalidated,
and no registration or reward fixture was created. This financial attempt did
not repeat that request. The current aggregate snapshot is consistent with no
reward policies, eligibilities, grants, wallet transactions, or ledger
journals in the queried tables at query time.

What can be concluded:

- The queried local functional-QA database identity is read-only and exactly
  scoped to `bingo_qa_test`.
- The same parent backend process is present; its parent identity record says
  financial posting/simulation is disabled.
- The aggregate reward and ledger state above was observed without retaining
  row-level evidence.
- This attempt performed no financial write.

What cannot be concluded:

- No immutable, player-specific before/after balance or transaction
  reconciliation was made; balances were intentionally not queried.
- Zero aggregate rows are not proof of a historical before/after invariant,
  exact-once behavior, balanced posting behavior under a transaction, or
  unchanged unrelated records outside the selected tables.
- No candidate SMS/provider match was inspected. No provider traffic was sent;
  absence of unsolicited credit from such a match was not tested.
- The Player registration/reward flow, positive signup reward, payment
  verification, prize settlement, and other financial posting scenarios were
  not executed.

## Test status and evidence levels

| Check/scenario | Status | Evidence level | Meaning |
|---|---|---|---|
| `FIN-PRE-01` Parent runtime and financial flags | PASS | CONNECTED_READ_ONLY | Same process identity verified; parent runtime record reports posting/simulation disabled. |
| `FIN-PRE-02` Functional read-only DB identity and grants | PASS | CONNECTED_READ_ONLY | Fresh identity and grant checks matched the exact local read-only contract. |
| `FIN-PRE-03` Campaign/reward/ledger aggregate snapshot | PASS | CONNECTED_READ_ONLY | Aggregate-only query completed; counts are not a before/after reconciliation. |
| `FIN-05` Positive signup-reward posting | BLOCKED | CONNECTED_READ_ONLY_PRECHECK | No separate financial authorization/environment/fixture approval; posting remains disabled. No posting was attempted. |
| Candidate-SMS no-credit verification | NOT_EXECUTED | NOT_EXECUTED | No candidate match or provider evidence was inspected or generated. |

The three PASS results apply only to the bounded precheck checks above. They do
not promote any financial scenario or parent Player workflow to PASS.

## Blockers and release implication

1. Positive reward/posting scenarios still require a separately authorized
   financial environment, approved synthetic fixtures, and scenario-specific
   Finance/Product/Security/Operations approval, plus immutable reconciliation.
2. No approved fresh Player fixture was created. The existing session conflict
   and absence of reward configuration remain fixture/readiness limitations,
   not a confirmed financial defect.
3. Full reconciliation cannot be established from aggregate counts alone.

No confirmed financial defect was found in this bounded precheck. Recommend
**NO-GO** for financial posting and complete financial certification until the
listed approvals and reconciliation evidence exist.

## Supporting read-only queries

Identity and grant checks:

```sql
SELECT DATABASE(), CURRENT_USER(), @@hostname, @@port, CURRENT_ROLE();
SHOW GRANTS FOR CURRENT_USER();
```

Aggregate-only state query:

```sql
SELECT 'signup_reward_policies_total', COUNT(*) FROM signup_reward_policies
UNION ALL
SELECT 'signup_reward_policies_enabled', COUNT(*)
  FROM signup_reward_policies WHERE enabled = 1
UNION ALL
SELECT 'signup_reward_policies_active_nonzero', COUNT(*)
  FROM signup_reward_policies
 WHERE enabled = 1 AND reward_amount > 0
   AND effective_from <= CURRENT_TIMESTAMP
   AND (effective_until IS NULL OR effective_until > CURRENT_TIMESTAMP)
UNION ALL
SELECT 'signup_reward_eligibilities', COUNT(*) FROM signup_reward_eligibilities
UNION ALL
SELECT 'signup_reward_grants', COUNT(*) FROM signup_reward_grants
UNION ALL
SELECT 'wallet_transactions', COUNT(*) FROM wallet_transactions
UNION ALL
SELECT 'financial_ledger_accounts', COUNT(*) FROM financial_ledger_accounts
UNION ALL
SELECT 'financial_ledger_journals', COUNT(*) FROM financial_ledger_journals
UNION ALL
SELECT 'financial_ledger_journal_lines', COUNT(*)
  FROM financial_ledger_journal_lines;
```

No raw database output, credentials, customer/account row values, balances,
transaction evidence, screenshots, or logs are stored in `redacted-evidence/`.
