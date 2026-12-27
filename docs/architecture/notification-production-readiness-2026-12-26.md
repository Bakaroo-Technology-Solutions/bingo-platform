# Notification System Production Readiness Review

Generated: 2026-12-26  
Branch: `functional-review`  
HEAD commit: `785f6f21ef931e297684e869d391d2f80d36e3fc`  
Verdict: **NO-GO for production**

Tests were run against the current working tree at the listed HEAD. The notification controller and its test have uncommitted changes; the commit SHA alone is not a complete snapshot of the tested code. No production service, database, Firebase project, player balance, or financial ledger was changed.

## Executive summary

- Corrected Admin push-provider health reporting. The Admin API previously reported `CONFIGURED` whenever external delivery was enabled, even when the only push sender was the unavailable no-op sender. It now reports `CONFIGURED` only when an available PUSH sender exists, `UNAVAILABLE` when external delivery is enabled without one, and preserves disabled/unknown states. Regression tests cover unavailable and configured senders.
- The focused backend notification unit suite passed 59/59 tests; scheduled game-reminder policy tests passed 6/6.
- A disposable, restricted MySQL 8 integration run applied migrations and ran four adjacent game, reward, and wallet suites. It had 127 passes, 12 failures, 36 errors, and 0 skips (exit code 1). The game operational-readiness class passed 62/62; the other suite failures are detailed below.
- Admin notification UI tests passed 5/5. Its authenticated Playwright test was skipped because disposable Admin credentials were not configured.
- Flutter analysis passed. The full Player suite reported 465 passed and 5 skipped; focused push, deduplication, and preference tests passed 7/7.
- No authorized Firebase QA configuration or physical handset was available. No actual FCM send, device receipt, lock-screen behavior, or physical-device acceptance is claimed.

## Implemented event catalog

The existing catalog documents are the detailed source of truth: [wallet notification events](wallet-notification-events.md), [game notification events](game-notification-events.md), [player/account/support events](../player-account-support-notifications.md), and the [notification timing policy](../notification-timing-policy.md).

| Domain | Persisted events and behavior |
|---|---|
| Deposits | `DEPOSIT_SUBMITTED`, `DEPOSIT_UNDER_REVIEW`, `DEPOSIT_COMPLETION_PENDING`, `DEPOSIT_APPROVED`, `DEPOSIT_REJECTED`, and `DEPOSIT_REOPENED`. Final approval/rejection notices follow the persisted business transition. |
| Withdrawals | `WITHDRAWAL_SUBMITTED`, `WITHDRAWAL_COMPLETION_PENDING`, `WITHDRAWAL_COMPLETED`, and `WITHDRAWAL_REJECTED`. Checker completion is represented by `WITHDRAWAL_COMPLETED`; there is no separate `WITHDRAWAL_APPROVED` event. Rejection includes the returned-funds outcome. |
| Wallet and rewards | `WALLET_TRANSFER_SENT` / `WALLET_TRANSFER_RECEIVED`; `WALLET_ADJUSTMENT_CREDITED` / `WALLET_ADJUSTMENT_DEBITED`; signup, referral, wallet-credit reward, and promotional reward events. Reward messages distinguish promotional balance from transferable funds. |
| Games and prizes | Availability/registration/next-game events; `GAME_STARTED`, configured ticket-sales closure, reschedule/delay, completion/results, reminders, ticket purchase, cancellation/refund, winning-ticket identification, manual/automatic claim submission, validation failure, approval, rejection, and expiry. `WIN_CLAIM_APPROVED` intentionally combines approval and prize credit; there is no duplicate `PRIZE_CREDITED` notice. |
| Account and support | Registration/status/verification transitions, private-game invitations and changes, support ticket creation/assignment/public reply/status changes, and the existing announcement compatibility event `ANNOUNCEMENT_PUBLISHED`. |

Notification events are written through the existing outbox in the source business transaction. Provider delivery runs separately; recipient scoping, event-key deduplication, bounded retries/leases, preference checks, and encrypted device-token handling remain in the existing implementation.

## Delivery and validation results

| Area | Result | Evidence and limitation |
|---|---|---|
| Backend notification and support unit tests | PASS | 59 passed, 0 failed, 0 skipped; includes Admin push-health regression tests, templates/localization, recipient/outbox behavior, retries, preferences, token security, and support notification handling. |
| Game reminder policy | PASS | 6 passed, 0 failed, 0 skipped. |
| MySQL game operational readiness | PASS | 62 passed, 0 failed, 0 skipped, including cancellation/refund and claim approval scenarios. |
| MySQL reward posting | PARTIAL | 13 passed, 2 failed, 0 skipped. Referral/reward integration ran, but two campaign API assertions failed. |
| MySQL wallet integration | FAIL | 52 passed, 10 failed, 1 error, 0 skipped. Failures include missing expected response JSON paths in deposit, transfer, reconciliation, and withdrawal cases; the wallet-adjustment case errors because posting is disabled by the existing finance/accounting control. |
| MySQL game integration | BLOCKED | 0 passed, 35 errors, 0 skipped. Every test setup failed while its fixture attempted to fund players through wallet adjustment posting, which is intentionally disabled pending approved finance/accounting policy. The control was not weakened to make tests pass. |
| Admin notification component tests | PASS | 5 passed, 0 failed. |
| Admin notification Playwright | BLOCKED/SKIPPED | 1 skipped, exit code 0. `BINGO_E2E_ADMIN_EMAIL` and `BINGO_E2E_ADMIN_PASSWORD` were unset. The test uses mocked API routes and does not establish backend-to-provider acceptance. |
| Flutter analysis | PASS | `flutter analyze`: no issues. |
| Flutter full suite | PARTIAL | 465 passed, 5 skipped, 0 failed. Skipped tests are not counted as passes. |
| Flutter push/preferences focus | PASS | 7 passed, 0 failed, covering disabled Firebase configuration, nonblocking unavailable FCM, duplicate event suppression/account change, and preference behavior. |
| Firebase provider / device delivery | UNVERIFIED | Firebase QA configuration and application credentials were unset. No provider send was attempted. |
| Physical-device acceptance | BLOCKED | Flutter detected four Android emulators, but no physical company handset. Emulator discovery is not physical-device acceptance. |

The MySQL batch used only a fresh restricted disposable schema and synthetic fixtures, with external delivery and FCM disabled. Migrations completed. The temporary container was removed after the run. The Maven batch exit code was 1.

## Failures requiring follow-up

1. `BingoGameIntegrationTest` cannot set up players because its funding helper calls `WalletAdjustmentService.approve`, which correctly rejects posting while the finance/accounting control is disabled. Preserve that control; update the test fixture using an approved isolated synthetic-funding mechanism in a separate task.
2. `WalletIntegrationTest` had 10 assertion failures and one wallet-adjustment error. Assertions expected response fields such as `status`, `amount`, `id`, and `normalizedTelebirrReference`; one additional failure observed a missing transfer replay record. These failures are outside the notification-health change and were not altered here.
3. `SignupRewardPostingIntegrationTest` had two campaign API assertion failures (`$.id` and a historical campaign result under `$.content`). These failures are outside the notification-health change and were not altered here.

No evidence from these adjacent-suite failures establishes an incorrect notification posting; however, they prevent a clean full business-producer integration verdict.

## Gaps and acceptance limits

- **Prolonged deposit processing:** the catalog has `DEPOSIT_UNDER_REVIEW` at verification time, but no later SLA-based prolonged-processing event. No approved delay threshold was found, so no arbitrary timer or notification was introduced. Product/operations must approve the threshold before adding one.
- **Firebase:** actual delivery, invalid/expired-token responses from FCM, provider retries, delivery acknowledgement, and handset receipt remain unverified. Missing Firebase configuration safely keeps this environment from sending.
- **Player device lifecycle:** foreground/background/terminated delivery, token replacement across multiple installations, logout/account switching on-device, offline queueing, reboot, and notification deep links were not exercised on a physical device.
- **Admin operations:** authenticated journeys for templates, rules, broadcasts, failed-delivery retry, and staff permission enforcement remain unverified; the browser test was skipped for missing credentials.
- **Locale acceptance:** English/Amharic/Tigrinya rendering is covered by backend template tests, but visual/device rendering in all three locales was not performed.
- **Monitoring and operations:** no live provider backlog, device heartbeat, delivery latency, or reconciliation metric was observed against a configured QA provider.

## Security and operational decision

The no-op sender remains unavailable, push stays disabled when provider configuration is absent, notification content is recipient-scoped, and financial notifications do not include private provider references or staff-only notes in their public copy. Automated token and authorization-related unit coverage passed, but this is not equivalent to a full authenticated Admin/Player E2E or real-provider security acceptance.

**Final decision: NO-GO.** The Admin status defect is fixed and covered, but production readiness is blocked by the non-green MySQL producer batch, missing authenticated Admin E2E credentials, absent authorized Firebase QA configuration, and absent physical-device acceptance. Do not treat mocked sender tests, Flutter unit tests, or emulator availability as proof of actual FCM delivery.
