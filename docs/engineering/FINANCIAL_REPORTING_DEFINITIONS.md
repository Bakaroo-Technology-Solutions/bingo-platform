# Financial Reporting Definitions

## Authority and limitation

The current ledger is an operational double-entry subledger. `docs/finance-ledger.md` marks its chart/mapping as an implementation draft, not Finance approval or production release authorization. Flyway V81 creates the double-entry tables; V84 adds audited backfill plans. `/api/v1/admin/finance/ledger/*` provides journal, trial-balance, wallet-reconciliation, line-less/unbalanced-journal diagnostic and backfill-preview views. Their existence does not prove complete historical coverage, bank settlement, statutory treatment, tax compliance or approved recognition policy.

The definitions below distinguish business events based on repository evidence. They do not replace Finance-approved accounting policy. Keep amounts separated by currency.

## Metric definitions

| Metric | Safe definition / formula | Authority and limitation |
|---|---|---|
| Gross ticket sales | Sum actual ticket purchase amounts charged, by currency and purchase time. Prefer posted `TICKET_SALES_REVENUE` credits; report cash/promotional tender split if recorded. | Snapshot price × count is an estimate when tender/posting evidence is absent. Existing game performance uses ticket price snapshots and filters refunded tickets. |
| Ticket refunds/reversals | Sum refund/reversal amounts linked to original purchase, gross and separately; net ticket receipts = gross posted ticket revenue − linked posted reversals. | Wallet refund credit or ticket state alone is not necessarily a journal reversal. Link original source and funding split. |
| Actual platform revenue | Finance-approved revenue account credits/debits net of approved reversals, for the approved recognition period/currency. | No approved commission/revenue policy or complete cost model was evidenced. Do not substitute deposits, wallet credits, gross sales or retention. |
| Actual platform commission | Sum commission amounts recognized and posted under an approved commission model. | No current platform commission model/source found. Legacy agent module was removed by V59/V67; do not recreate agent commission reporting. |
| Required retention/funding threshold | Current game report service computes `max(ceil(netTicketSales × minimum_house_margin_bps / 10,000, cent), minimum_platform_fee_snapshot)` using session snapshots. | Configured minimum threshold, not actual commission/revenue/profit. |
| Player deposit | Distinguish submitted cash amount, calculated wallet credit, and ledger-posted credit. Statement match/verification is separate receipt evidence. | `deposit_claims`, receiving account, statement entries, verification attempts and journals. Completed approved posting affects wallet liability; never revenue. |
| Player withdrawal | Distinguish request amount, reserved/payable amount, completed external payout, and rejected/reversed release. | `wallet_withdrawal_requests` plus wallet/ledger evidence. Approval is not proof of external cash leaving a bank. |
| Cash wallet liability | Current transferable player balance in `wallets`; ledger equivalent is player-wallet liability credit balance. | Reconcile by player/currency. Current balance is point-in-time; historical balance requires complete posted ledger and approved opening. |
| Promotional wallet liability | Current promotional balance owed/usable under applicable rules; ledger equivalent is promotional-wallet liability. | Keep separate from cash. Expiry/eligibility affects obligation. Policy configuration is not itself a posted liability. |
| Available vs restricted balance | Report only balances explicitly stored and named. Restricted amount requires authoritative hold/reservation record and definition. | Do not infer `wallet balance - available` absent verified fields. |
| Prize obligation | Eligible authoritative entitlement amount not yet settled to wallet or finally dispositioned. | `bingo_prize_entitlements` and `PRIZE_PAYABLE` ledger. An invalid/submitted claim is not payable. |
| Outstanding withdrawal obligation | Amount reserved for requests whose authoritative state keeps funds withheld, without completed payout or release. | Derive from request status plus reserve/payout/reversal journals; confirm included states in `WithdrawalService`. |
| Campaign expense | Approved reward amount actually granted and posted under approved accounting mapping. | Configured value, eligible population and unclaimed potential awards are not realized expense. |
| Internal wallet movement | Transfer between player liabilities or wallet buckets; not external cash flow or platform revenue. | Transfer records and paired journal lines. |
| External cash inflow/outflow | Verified external receipt/payout supported by bank/provider statement evidence and matched transaction/account. | Deposit-side evidence exists; comprehensive withdrawal settlement evidence is not demonstrated. Wallet activity alone cannot establish cash flow. |
| Financial adjustment | Approved adjustment with request, maker/checker evidence and clearing counterpart, separate from revenue/expense pending approved classification. | Adjustment requests/journals. Clearing is not a plug for unexplained variance. |
| Trial balance | By account/currency/cutoff: total debits and credits; net = debit − credit; complete ledger debits and credits agree per currency. | Query exists; balance alone does not prove source completeness. Disclose synthetic rows/backfill coverage. |
| Journal integrity exceptions | For each posted journal, `total debits = sum(line debit_amount)` and `total credits = sum(line credit_amount)`. Flag `MISSING_LINES` when line count is zero; otherwise flag `DEBITS_DO_NOT_EQUAL_CREDITS` when the totals differ. Difference is debits minus credits. | Read-only ADMIN diagnostic at `/api/v1/admin/finance/ledger/integrity/unbalanced-journals`; optional currency filter. Successful journal, trial-balance, wallet-reconciliation, backfill-preview, and integrity report calls are audited with actor, report identifier, safe scope, and result count. No financial CSV export is provided. It does not check expected source coverage, duplicate source keys, reversal equivalence, or historical posting completeness. A clean result is not proof that all source events were posted. |
| Profitability | Finance-approved recognized revenue − approved expenses on same basis/period/currency. | Not reliably calculable: commission/revenue, operating costs and approved policy are incomplete/absent. Do not publish estimate. |

## Draft posting model in repository documentation

`docs/finance-ledger.md` describes these draft mappings:

- Confirmed deposit: debit bank cash, credit player cash-wallet liability.
- Withdrawal request: debit player liability, credit withdrawal payable; verified payout: debit payable, credit bank cash; rejected unpaid request reverses reservation.
- Ticket purchase: debit relevant cash/promotional wallet liability and credit ticket sales revenue; canceled purchase reverses original split.
- Eligible prize: debit prize expense, credit prize payable; settlement debits payable and credits player wallet liability.
- Promotional award: debit promotional reward expense, credit promotional wallet liability.
- Internal transfer moves wallet liabilities; it is not revenue or external cash movement.
- Adjustment uses clearing only with controlled evidence; never create unexplained balancing entries.

These are draft mappings and do not establish production approval. Synthetic/test evidence must be labeled and must not be treated as bank proof.

## Unsafe shortcuts rejected

- Deposits, wallet credits and incoming transaction volume are not revenue.
- Gross ticket sales are not automatically platform revenue, commission or profit.
- Required retention/minimum margin/minimum platform fee is not actual commission collected.
- Net ticket sales minus settled prizes is not complete margin/profit.
- A submitted claim is not a prize payable until validated and entitlement-backed.
- Approved withdrawal is not completed cash outflow.
- Promotional configuration is not expense until awarded/posted under approved policy.
- A zero reconciliation difference does not prove completeness if events are missing from both sides.
- Historic balances must not be fabricated from incomplete transactions or unapproved opening balances.

## Measures not currently reliable

1. Actual commission, net revenue, gross margin and profitability.
2. Fully evidenced cash flow by account, including completed withdrawal settlement.
3. Reconciled historical wallet/ledger balances before complete journal coverage and approved openings.
4. Statutory income statement, balance sheet, tax or regulatory statements.
5. Complete campaign expense and outstanding reward obligation absent grant/posting reconciliation.
6. Financial processing failure rates absent durable failed-attempt evidence.

## Required disclosures

Every financial output should state date basis, inclusive/exclusive period, timezone, currency, generated time, posting coverage, synthetic-row handling, unresolved exceptions, and whether values are workflow, snapshot estimate, posted journal or externally settled amounts. Drilldowns should link source and journal; exports must be masked and permission/audit controlled.
