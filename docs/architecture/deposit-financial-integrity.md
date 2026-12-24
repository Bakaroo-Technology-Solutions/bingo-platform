# Deposit Lifecycle and Financial Integrity

## Release position

Automatic deposit approval is unavailable. The backend has no registered implementation of `DepositPaymentVerificationProvider`, and gateway SMS evidence is explicitly unverified. The current supported credit path is staff-entered statement evidence followed by separated verification and maker/checker approval. This is a controlled manual workflow, not an authoritative provider-settlement integration.

Do not enable automatic approval or treat an SMS match as settlement confirmation. Production reconciliation findings require authorized Finance and Operations review; this review did not query or change production financial records.

## Deposit states and transitions

```mermaid
stateDiagram-v2
    [*] --> PENDING: Player submits claim
    PENDING --> PENDING: SMS-assisted match / evidence review
    PENDING --> COMPLETION_PENDING: Authorized staff submits approval
    REJECTED --> COMPLETION_PENDING: Admin resubmits for approval
    PENDING --> REJECTED: Authorized staff rejects
    COMPLETION_PENDING --> REJECTED: Authorized staff rejects
    COMPLETION_PENDING --> APPROVED: Distinct active Admin confirms eligible evidence
    APPROVED --> [*]: Wallet and ledger posting committed
```

`DepositClaimStatus` has four persisted values: `PENDING`, `COMPLETION_PENDING`, `APPROVED`, and `REJECTED`. Payment matching and payment verification are separate evidence dimensions; neither creates a fifth deposit status.

| State | Meaning |
|---|---|
| `PENDING` | Claim received; may be waiting for payment evidence, SMS-assisted matched, or under review. No wallet credit. |
| `COMPLETION_PENDING` | A staff maker submitted approval; final confirmation and posting have not completed. No wallet credit. |
| `APPROVED` | Final confirmation and wallet/ledger posting committed in the same transaction. |
| `REJECTED` | Staff rejected the claim. An Admin may resubmit it for approval; the claim is not credited merely by reopening it. |

The Player history UI distinguishes SMS-assisted matching from final approval. `COMPLETION_PENDING` now says it is awaiting final administrator confirmation; `APPROVED` continues to state that the wallet was credited.

## Evidence and posting path

1. **Gateway capture:** `PaymentSmsReceiver` accepts only configured provider sender IDs (including the configured Telebirr ID `127`), parses eligible incoming payment messages, fingerprints and encrypts the event payload, and stores it in Room. If the receiving SIM assignment is not authorized, it stores the event for review rather than uploading it.
2. **Durable gateway upload:** `GatewaySyncWorker` submits queued events using signed requests. It marks an event delivered only when the server returns its durable-acceptance ID; transient network/ack failures retry, and configuration or assignment problems block or quarantine events without deleting the local record.
3. **Player submission:** `WalletService` stores the claim, normalized reference, selected receiving account and payer fingerprint. A submission does not credit the wallet.
4. **Backend ingestion and matching:** The server accepts SMS-derived events as `TELEBIRR_SMS_UNTRUSTED`, `UNVERIFIED`, and settlement `UNKNOWN`. It checks the receiving account, reference, amount, currency, payer evidence and conflicting claims. Sender ID `127`, SMS receipt, a masked payer number, and an exact reference match are not settlement proof. A successful match selects the event and changes the claim's verification mode to `SMS_ASSISTED`; it does not mark the event verified, create a verification attempt, or post money.
5. **Verification:** No production implementation of `DepositPaymentVerificationProvider` was found. The current manual path records a bank-statement row through staff reconciliation and validates exact reference, receiving account, amount, currency, and `SETTLED` state. A distinct authorized staff member verifies it. This is staff-entered evidence, not an authenticated provider API or settlement-file feed.
6. **Approval:** An authorized maker submits the matching payment reference and reason, moving the claim to `COMPLETION_PENDING`. A different active Admin must confirm. Confirmation fails closed for `AUTOMATIC_VERIFIED`, missing or stale evidence, mismatches, open payment conflicts, invalid/reversed settlement evidence, or separation-of-duties violations.
7. **Posting:** Confirmation runs transactionally. It creates the deposit accounting journal and balanced lines, posts the double-entry financial ledger, updates the wallet, inserts the wallet transaction, changes the claim to `APPROVED`, records audit data, and queues the player notification. A required ledger failure rolls back the transaction rather than leaving a wallet-only or ledger-only credit.

## Duplicate, concurrency, retry, and reversal controls

- Deposit claim references are unique after normalization; gateway provider references are unique per receiving account. Statement evidence is checked against the claim's receiving account and reference.
- Gateway event/reference uniqueness, one-to-one match selection, and the matching outbox prevent repeat ingestion or selection from creating duplicate matches. Matching is recoverable through the durable outbox.
- Verification, approval, and posting use idempotency keys and row/reference locking. The financial ledger has a unique `(source_type, source_id, event_type)` source-event key; wallet credit transactions reference the deposit claim and are written in the same transaction.
- Concurrent maker/checker actions serialize on the claim/reference; a second confirmation requires the existing posting rather than creating another credit.
- Open gateway payment conflicts block approval. A known reversal blocks an unposted claim. A reversal discovered after an existing credit is surfaced by the reconciliation finding `REVERSAL_REQUIRES_AUTHORIZED_RECONCILIATION`; the gateway processor does not silently rewrite the historical wallet or ledger posting. Any corrective action requires an authorized, audited reconciliation.
- Retrying after a transactional posting failure is safe with the same idempotency key because the failed transaction leaves no partial deposit posting or consumed confirmation record.

## Read-only diagnostics and limits

Use the Admin wallet reconciliation endpoint (`GET /api/v1/admin/finance/ledger/wallet-reconciliation`) to compare wallet balances with ledger liabilities, and the Admin deposit verification-discrepancy endpoint (`GET /api/v1/admin/deposits/verification-discrepancies`) to identify approved claims with incomplete or mismatched evidence. They report exceptions; they do not silently repair historical records. The request may still create its normal audit record.

`FinancialLedgerIntegrityIntegrationTest` uses isolated synthetic rows to exercise wallet/ledger reconciliation. That does not establish whether production has discrepancies. No production query, data repair, reversal, or backfill was performed as part of this review.

## Required prerequisite for automatic approval

Before automatic crediting can be authorized, register and review a trusted provider implementation that authenticates a provider API or settlement file and verifies provider, receiving account, normalized transaction reference, amount, currency, transaction time, and settlement/reversal status. Finance, Security, and Operations must approve the verification policy, exception handling, operational monitoring, recovery procedure, and production rollout. Until then, keep automatic approval unavailable.
