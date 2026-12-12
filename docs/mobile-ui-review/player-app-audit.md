# Bingo Player App Audit

## Scope and baseline

Reviewed the Flutter player app's screen inventory, navigation shell, shared
theme/widgets, HTTP clients and error mapping, wallet mutation flows, secure
pending-request storage, live-game transport/controller, and representative
screen and recovery tests. The repository inventory contains 77 Dart source
files, 46 unit/widget test files, and 35 integration-test files.

Baseline checks on Flutter 3.41.2 / Dart 3.11.0: `flutter analyze` passed and
`flutter test --reporter compact` passed (337 passed, 5 skipped). No Android or
iOS production build was run during the baseline review.

## Prioritized findings

### Critical

No confirmed Critical-severity issue was found in the reviewed source.

### High

1. **Resolved — deposit and transfer recovery across process death.**
   Their exact request and idempotency key are now saved in secure storage
   before submission, restored on re-entry, and reused after an unknown outcome.
   The transfer also retains recipient confirmation details. A storage
   restore/save failure blocks submission and exposes a retry action.

2. **Resolved — pending support-ticket restoration safety.**
   Restore failures are caught and shown with a retry action; the form remains
   disabled until secure restoration succeeds. Create/reply requests are
   persisted before submission and reuse their key when the result is unknown.

3. **Resolved — malformed live-game frame containment.**
   STOMP draw decoding and heartbeat/send failures now flow through the
   transport error callback; draw session, sequence, number and timestamp are
   validated before delivery.

4. **Resolved — mutation response validation.**
   Deposit, transfer, withdrawal and ticket-purchase success payloads are
   checked against the submitted operation. Invalid success payloads are
   reported as outcome-unknown so the persisted idempotency key is retained
   instead of presenting a false success.

### Medium

1. **Partially resolved — app-level error fallback/reporting.**
   Global Flutter and platform error handlers now log sanitized error type and
   stack metadata locally, and a generic widget fallback replaces framework
   error details in the UI. No approved crash-reporting provider or endpoint
   exists; remote crash reporting still requires configuration and privacy
   approval.

2. **Partially resolved — request timeout and cancellation policy.**
   The shared Dio client now has a 20-second send timeout in addition to connect
   and receive timeouts. Requests are not yet cancelled when their owning screen
   is disposed. Financial mutations are not automatically retried and use
   outcome-unknown recovery.

3. **Partially resolved — consistent loading/error behavior.**
   Game history now has an actionable retry state. Profile, balance, banner and
   contact-content failures show retryable notices instead of disappearing.
   Error presentation remains screen-specific elsewhere; a full application-
   wide migration to the shared `AppStatusView` is still outstanding.

4. **Partially resolved — visual consistency.**
   Spacing and radius tokens now feed the shared theme and `SectionCard`; the
   home screen uses solid navy/orange surfaces, smaller primary actions, tighter
   feature-card spacing and reduced padding. Other screens still contain
   one-off spacing/radius values.

5. **Some player-facing labels and times bypass localization/conventions.**
   Game rules and prize-claim labels contain English literals
   ([ticket_preview_screen.dart](../../bingo-player/lib/src/features/lobby/presentation/ticket_preview_screen.dart#L35),
   [game_history_screen.dart](../../bingo-player/lib/src/features/player_content/presentation/game_history_screen.dart#L249)).
   Wallet dates use device-local formatting rather than the app's shared
   Ethiopian/device date-time helper. These labels and wallet dates remain
   follow-up work.

### Low

1. **Navigation is predictable but route handling is distributed.**
   Four retained nested navigators preserve tab state and system-back behavior;
   individual screens push `MaterialPageRoute`s directly. This works for the
   current in-app flows, but a centralized route/deep-link policy is not evident
   in the root app configuration. Referral links are a separate existing
   integration and should remain intact.

2. **Physical-device reliability/performance remains unmeasured.**
   Widget tests cover small phones, large text, landscape, tablets, and keyboard
   layouts, but they do not establish frame time, memory-pressure behavior, or
   screen-reader behavior on supported hardware.

## Existing safeguards retained

- Secure auth-session restoration and explicit API error normalization.
- Financial transport failures are classified as outcome-unknown; automatic
  retries are not performed for mutations.
- Withdrawals and support submissions persist idempotency keys and requests.
- Live games already reconnect with bounded backoff, poll authoritative
  snapshots, recover draw gaps, and reject duplicate sequences.
- Nested tab navigators preserve state; current-tab reselection returns to root
  and system back returns to Home from other tabs.
- Android API 24 and iOS 15 compatibility targets are documented and must be
  preserved.

## Remediation and validation

- Added durable secure-storage recovery for deposit and transfer submissions,
  response validation for financial mutations and ticket purchases, support
  restore gating, STOMP payload/heartbeat guards, global sanitized local error
  handling, a 20-second send timeout, retryable history/profile states, and
  shared spacing/radius tokens.
- Reduced the Home screen's visual weight: removed gradients and the large
  shadow, reduced the primary action and feature-card padding, and retained the
  existing navy/orange identity. Existing nested-tab navigation behavior was
  preserved.
- Removed redundant helper copy across Home, Profile, and game settings,
  including Auto-mark, account deletion, Leaderboard, Play & Win, and multi-card
  selection. Kept instructions that clarify empty states or non-obvious actions.
- Flutter 3.41.2 / Dart 3.11.0: `flutter analyze` passed; the complete Flutter
  test suite passed (343 passed, 5 skipped).
- Android release app bundle and iOS release app (unsigned) built successfully.
  Builds used a placeholder API base URL; iOS still requires normal signing
  before device distribution.

## Remaining risks and recommendations

- Configure an approved crash-reporting destination and verify its data
  minimization/retention policy before enabling remote telemetry.
- Add cancellation tokens to screen-owned read requests where stale responses
  can still update state. Do not apply generic retries to financial mutations.
- Complete localization/device-time cleanup, broad shared error-state
  adoption, and physical-device accessibility/performance checks.
