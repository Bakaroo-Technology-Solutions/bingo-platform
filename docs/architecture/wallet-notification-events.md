# Wallet notification event integration

This implementation uses the V88/V89 notification outbox and templates, V90 financial channel defaults, and V92 wallet/reward defaults and templates. Notification writes occur through `NotificationEventService.enqueueTemplated` inside the existing financial transaction. Recipient expansion is limited to the financial event owner. These notification writes do not invoke providers or change financial statuses, balances, accounting, eligibility, or existing idempotency controls.

| Notification event | Source and transition | Idempotency key | Default channels |
| --- | --- | --- | --- |
| `DEPOSIT_SUBMITTED` | `WalletService.submitDeposit` after the new PENDING claim is saved | `deposit:{claimId}:submitted` | In-app |
| `DEPOSIT_UNDER_REVIEW` | `DepositFinancialService.verifyOnce` after a PENDING claim’s verification attempt is stored | `deposit:{claimId}:under-review` | In-app |
| `DEPOSIT_COMPLETION_PENDING` | `DepositFinancialService.approve` after an ordinary PENDING claim becomes COMPLETION_PENDING | `deposit:{claimId}:completion-pending` | In-app |
| `DEPOSIT_APPROVED` | `DepositFinancialService.confirmApproval` after accounting journal, financial ledger, wallet transaction/credit, APPROVED status and audit entry have all been written | `deposit:{claimId}:approved` | In-app, push |
| `DEPOSIT_REJECTED` | `DepositFinancialService.reject` after the claim’s REJECTED transition and audit entry | `deposit:{claimId}:rejected:{transitionInstant}` | In-app, push |
| `DEPOSIT_REOPENED` | `DepositFinancialService.approve` only when an administrator resubmits a REJECTED claim and it becomes COMPLETION_PENDING | `deposit:{claimId}:reopened:{transitionInstant}` | In-app, push |
| `WITHDRAWAL_SUBMITTED` | `WithdrawalService.submit` after request creation, wallet reservation/debit and financial ledger posting | `withdrawal:{requestId}:submitted` | In-app |
| `WITHDRAWAL_COMPLETION_PENDING` | `WithdrawalService.submitCompletion` after maker submission and suspense ledger posting | `withdrawal:{requestId}:completion-pending` | In-app |
| `WITHDRAWAL_COMPLETED` | `WithdrawalService.complete` after checker transition and final financial ledger posting | `withdrawal:{requestId}:completed` | In-app, push |
| `WITHDRAWAL_REJECTED` | `WithdrawalService.reject` after the refund wallet transaction, refund ledger entry and REJECTED status are saved | `withdrawal:{requestId}:rejected` | In-app, push |
| `WALLET_TRANSFER_SENT` | `WalletTransferService.executeTransfer` after both wallet transactions and the transfer ledger post | `wallet-transfer:{transferId}:sent` | In-app, push |
| `WALLET_TRANSFER_RECEIVED` | Same committed transfer, recipient-only event | `wallet-transfer:{transferId}:received` | In-app, push |
| `WALLET_ADJUSTMENT_CREDITED` / `WALLET_ADJUSTMENT_DEBITED` | `WalletAdjustmentService.approve` after the authorized posting, wallet transaction, financial ledger post, and APPROVED status | `wallet-adjustment:{requestId}:posted` | In-app, push |
| `SIGNUP_REWARD_CREDITED` | `SignupRewardService.grantForNewPlayer` after grant, promotional balance transaction, and ledger posting | `reward-grant:{grantId}:credited` | In-app, push |
| `REFERRAL_REWARD_CREDITED` | `SignupRewardService.awardAutomaticCampaign` for a REFERRAL trigger | `reward-grant:{grantId}:credited` | In-app, push |
| `WALLET_CREDIT_REWARD_GRANTED` | `SignupRewardService.awardAutomaticCampaign` for a WALLET_CREDIT trigger, after threshold eligibility and grant posting | `reward-grant:{grantId}:credited` | In-app, push |
| `PROMOTIONAL_REWARD_CREDITED` | `SignupRewardService.awardManualCampaign` after grant, promotional balance transaction, and ledger posting | `reward-grant:{grantId}:credited` | In-app, push |
| `DAILY_CHALLENGE_REWARD_CLAIMED` | `PlayerProgressService.claim` after the existing points claim is persisted | `daily-challenge:{playerId}:{businessDate}:{challengeCode}` | In-app, push |

Reopening is represented by the existing transition from REJECTED to COMPLETION_PENDING. It does not create a new deposit status. A reopened claim emits only DEPOSIT_REOPENED for that transition, not a second completion-pending notice. Withdrawal rejection is one combined message that confirms the rejection and restoration of funds; no separate refund notice is created.

Submitted amounts use localized number formatting and the stored currency code. Rejection reasons are converted from the existing enums into approved public reason codes; OTHER and internal notes map to a generic safe reason. Payment references, payout account details, phone numbers, evidence and staff review notes are excluded. Push snapshots use generic outcome text.

Transfer notices contain no sender/recipient name, phone number, or note and use `/wallet` as the client destination. Reward templates explicitly say the credit went to promotional balance; the wallet-credit-trigger template does not encourage further deposits. Daily challenges award community points, not wallet funds, and link to `/challenges`. Adjustment push copy is generic. `WALLET_TRANSFER_FAILED` has no persistent failed player outcome in the current atomic transfer flow, and `WALLET_TRANSACTION_REVERSED` is not emitted: the inspected reversal is part of ticket refunds already reported by `TICKET_REFUNDED`. No notification-only failure or reversal status was added.

V90 seeds event/channel behavior. In-app is always recorded. Push defaults on only for final financial outcomes and reopened deposits; PUSH category rules and player preferences can still disable it. The global external-delivery switch, environment-specific Firebase credentials, and token-protection keys are required for actual push sends. The FCM sender is implemented, but production/provider delivery was not exercised in the current QA environment. EMAIL has no notification sender yet.

## Tests

`WalletIntegrationTest` asserts transactional event creation, owner targeting, status timing, rejected-deposit reopening, idempotent submissions, combined withdrawal rejection/refund, and rollback. Its concurrent maker/checker coverage also asserts one completion-pending and one final approval event. Reward service unit tests cover notification type and destination. The latest retained component results and MySQL limitations are in the [2026-12-26 notification production-readiness report](./notification-production-readiness-2026-12-26.md); those results are tied to that report's tested source baseline.
