# Administrative Endpoint-to-Permission Inventory

Review date: 2026-12-26  
Branch: `functional-review`  
Reviewed HEAD: `785f6f21ef931e297684e869d391d2f80d36e3fc`

This method-level inventory covers 248 administrative controller methods across 32 feature controllers. Listed line numbers point to the method mapping/authorization annotation in the controller. Routes include their class-level prefix. Except where noted, all `/api/v1/admin/**` routes also require the global `STAFF_IDENTITY` gate in `bingo-backend/src/main/java/com/bakaroo/bingo/backend/config/SecurityConfig.java:123`.

“Either” indicates `hasAnyAuthority`; “both” indicates conjunctive authority checks.

## Accounting, reports, dashboard, and admin reads

### `AdminDashboardFinancialController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/accounting/controller/AdminDashboardFinancialController.java`

- `GET /api/v1/admin/dashboard/finance` (L22); `GET /api/v1/admin/dashboard/finance/trends` (L28) -> `FINANCE_LEDGER_VIEW`

### `AdminFinancialLedgerController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/accounting/controller/AdminFinancialLedgerController.java`

- `GET /api/v1/admin/finance/ledger/journals` (L47); `GET /api/v1/admin/finance/ledger/journals/{journalId}` (L62); `GET /api/v1/admin/finance/ledger/trial-balance` (L71); `GET /api/v1/admin/finance/ledger/wallet-reconciliation` (L86); `GET /api/v1/admin/finance/ledger/integrity/unbalanced-journals` (L99) -> `FINANCE_LEDGER_VIEW`
- `GET /api/v1/admin/finance/ledger/backfill/report` (L113) -> `FINANCE_LEDGER_BACKFILL_PREVIEW`
- `POST /api/v1/admin/finance/ledger/backfill/plans` (L125) -> `FINANCE_LEDGER_BACKFILL_PREPARE`
- `POST /api/v1/admin/finance/ledger/backfill/plans/{planId}/approve` (L132) -> `FINANCE_LEDGER_BACKFILL_APPROVE`
- `POST /api/v1/admin/finance/ledger/backfill/apply` (L140) -> `FINANCE_LEDGER_BACKFILL_EXECUTE`

### `AdminGamePerformanceReportController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/admin/controller/AdminGamePerformanceReportController.java`

- `GET /api/v1/admin/reports/game-performance` (L27) -> `REPORT_VIEW`

### `AdminPlayerAccountController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/admin/controller/AdminPlayerAccountController.java`

- `PUT /api/v1/admin/players/{playerId}/status` (L25) -> `PLAYER_STATUS_MANAGE`

### `AdminPlayerActivityController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/admin/controller/AdminPlayerActivityController.java`

- `GET /api/v1/admin/players/{playerId}/wallet-transactions` (L39) -> `FINANCE_LEDGER_VIEW`
- `GET /api/v1/admin/players/{playerId}/deposits` (L47) -> `FINANCE_DEPOSIT_VIEW`
- `GET /api/v1/admin/players/{playerId}/support-tickets` (L56) -> `SUPPORT_TICKET_VIEW`
- `GET /api/v1/admin/players/{playerId}/tickets` (L64) -> `GAME_TICKET_VIEW`
- `GET /api/v1/admin/players/{playerId}/win-claims` (L72) -> `GAME_CLAIM_REVIEW`

### `AdminPlayerVerificationController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/admin/controller/AdminPlayerVerificationController.java`

- `GET /api/v1/admin/player-verifications` (L39); `GET /api/v1/admin/players/{playerId}/verification/reviews` (L48); `GET /api/v1/admin/player-verifications/report` (L54); `POST /api/v1/admin/players/{playerId}/verification/reviews` (L66) -> `PLAYER_VERIFY`

### `AdminReadController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/admin/controller/AdminReadController.java`

- `GET /api/v1/admin/dashboard/metrics` (L36); `GET /api/v1/admin/dashboard/trends` (L43) -> `DASHBOARD_VIEW`
- `GET /api/v1/admin/players` (L53); `GET /api/v1/admin/players/{playerId}` (L61) -> `PLAYER_VIEW`
- `GET /api/v1/admin/sessions` (L67); `GET /api/v1/admin/sessions/live` (L77) -> `GAME_SESSION_VIEW`
- `GET /api/v1/admin/audit-logs` (L83); `GET /api/v1/admin/reports/audit-activity` (L103); `GET /api/v1/admin/audit-logs/{auditLogId}` (L126) -> `ADMIN_AUDIT_VIEW`
- `GET /api/v1/admin/reports/sessions` (L114) -> `REPORT_VIEW`
- `GET /api/v1/admin/review-queue` (L132) -> `SUPPORT_TICKET_VIEW`

### Dashboard controllers

- `DashboardAnalyticsController.java` (`bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/admin/controller/DashboardAnalyticsController.java`): `GET /api/v1/admin/dashboard/analytics` (L19) -> `DASHBOARD_VIEW`
- `DashboardGameOperationsController.java` (`bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/admin/controller/DashboardGameOperationsController.java`): `GET /api/v1/admin/dashboard/game-operations` (L20) -> `DASHBOARD_VIEW`
- `DashboardSystemHealthController.java` (`bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/admin/controller/DashboardSystemHealthController.java`): `GET /api/v1/admin/dashboard/system-health` (L20) -> `DASHBOARD_SYSTEM_HEALTH_VIEW`

### `ScheduledProcessController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/admin/controller/ScheduledProcessController.java`

- `GET /api/v1/admin/scheduled-processes` (L32); `PATCH /api/v1/admin/scheduled-processes/{processId}` (L38) -> `ADMIN_SCHEDULER_MANAGE`

### `SessionTicketLookupController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/admin/controller/SessionTicketLookupController.java`

- `GET /api/v1/admin/support/session-tickets/sessions` (L34); `GET /api/v1/admin/support/session-tickets/sessions/{sessionId}/tickets` (L44) -> `GAME_TICKET_VIEW`

## Authentication, user administration, roles, and community

### `AdminAuthController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/auth/controller/AdminAuthController.java`

- `POST /api/v1/admin/login` (L31); `POST /api/v1/admin/activate` (L38); `POST /api/v1/admin/activate/validate` (L45); `POST /api/v1/admin/reset-password` (L53); `POST /api/v1/admin/reset-password/validate` (L60) -> no method permission annotation; explicitly `permitAll` in `SecurityConfig.java:107-116`, with credential/token validation in the service.
- `PUT /api/v1/admin/me/password` (L67) -> no method permission annotation; global `STAFF_IDENTITY` gate; password checks and token revocation in `AdminAuthService.java:152-170`.

### `AdminUserController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/auth/controller/AdminUserController.java`

- `GET /api/v1/admin/users` (L33); `GET /api/v1/admin/users/{userId}` (L42) -> `ADMIN_USER_VIEW`
- `POST /api/v1/admin/users` (L48) -> `ADMIN_USER_CREATE`
- `POST /api/v1/admin/users/{userId}/resend-activation` (L55); `POST /api/v1/admin/users/{userId}/reset-password` (L63); `PUT /api/v1/admin/users/{userId}` (L71) -> `ADMIN_USER_STATUS_MANAGE`

### `StaffRoleController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/auth/controller/StaffRoleController.java`

- `GET /api/v1/admin/roles/permissions` (L43); `GET /api/v1/admin/roles` (L55) -> either `ADMIN_ROLE_VIEW` or `ADMIN_ROLE_ASSIGN`
- `GET /api/v1/admin/roles/assignment-reasons` (L49); `PUT /api/v1/admin/roles/users/{userId}` (L93); `GET /api/v1/admin/roles/access-requests` (L102); `POST /api/v1/admin/roles/access-requests/{requestId}/cancel` (L129) -> `ADMIN_ROLE_ASSIGN`
- `GET /api/v1/admin/roles/{roleKey}` (L61) -> `ADMIN_ROLE_VIEW`
- `POST /api/v1/admin/roles` (L67); `PUT /api/v1/admin/roles/{roleKey}` (L75); `DELETE /api/v1/admin/roles/{roleKey}` (L84) -> `ADMIN_ROLE_MANAGE`
- `POST /api/v1/admin/roles/access-requests/{requestId}/approve` (L109); `POST /api/v1/admin/roles/access-requests/{requestId}/reject` (L119) -> both `ADMIN_ROLE_ASSIGN` and `ADMIN_ROLE_ASSIGN_SENSITIVE`

### `CommunityAdminController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/community/controller/CommunityAdminController.java`

- `GET /api/v1/admin/community/summary` (L25); `GET /api/v1/admin/community/private-games` (L31); `POST /api/v1/admin/community/private-games/{id}/disable` (L37) -> `PLAYER_COMMUNITY_MODERATE`

## Game administration

### `AdminGameController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/game/controller/AdminGameController.java`

- `POST /api/v1/admin/historical-win-claim-recovery/assessments` (L122); `GET /api/v1/admin/historical-win-claim-recovery/assessments/{assessmentId}` (L132); `POST /api/v1/admin/historical-win-claim-recovery/assessments/{assessmentId}/process` (L140) -> `GAME_CLAIM_RECOVERY`
- `GET /api/v1/admin/game-policy/scheduled-start` (L150); `PUT /api/v1/admin/game-policy/scheduled-start` (L190); `GET /api/v1/admin/game-policy/draw` (L201); `GET /api/v1/admin/game-policy/draw/history` (L207); `POST /api/v1/admin/game-policy/draw/validate` (L213); `POST /api/v1/admin/game-policy/draw/versions` (L220); `POST /api/v1/admin/game-policy/draw/versions/{version}/activate` (L231); `GET /api/v1/admin/game-policy/private-games` (L242); `GET /api/v1/admin/game-policy/private-games/history` (L248); `POST /api/v1/admin/game-policy/private-games/policies` (L255); `POST /api/v1/admin/game-policy/private-games/policies/{policyId}/activate` (L266); `POST /api/v1/admin/game-policy/private-games/policies/{policyId}/deactivate` (L278) -> `GAME_POLICY_MANAGE`
- `GET /api/v1/admin/game-policy/prize-credit-control` (L156); `PUT /api/v1/admin/game-policy/prize-credit-control` (L162); `POST /api/v1/admin/prize-entitlements/{id}/recover-credit` (L170) -> `FINANCE_PRIZE_CREDIT_CONTROL`
- `GET /api/v1/admin/sessions/{sessionId}/settlement-reconciliation` (L182) -> `FINANCE_LEDGER_VIEW`
- `GET /api/v1/admin/rooms` (L290); `GET /api/v1/admin/rooms/{id}` (L297); `POST /api/v1/admin/rooms` (L303); `PUT /api/v1/admin/rooms/{id}` (L310) -> `GAME_ROOM_MANAGE`
- `GET /api/v1/admin/sessions/{id}` (L317); `GET /api/v1/admin/sessions/{id}/winners` (L323) -> `GAME_SESSION_VIEW`
- `GET /api/v1/admin/tickets/{id}` (L329) -> `GAME_TICKET_VIEW`
- `POST /api/v1/admin/rooms/{id}/sessions` (L335) -> `GAME_SESSION_CREATE`
- `PUT /api/v1/admin/sessions/{id}` (L343) -> `GAME_SESSION_UPDATE`
- `PUT /api/v1/admin/sessions/{id}/state` (L351) -> any of `GAME_SESSION_UPDATE`, `GAME_SESSION_START`, or `GAME_SESSION_CANCEL`
- `POST /api/v1/admin/sessions/{id}/draws` (L359) -> `GAME_SESSION_START`
- `GET /api/v1/admin/win-claims` (L373); `GET /api/v1/admin/win-claims/{id}` (L385); `GET /api/v1/admin/unclaimed-wins` (L413); `GET /api/v1/admin/prize-entitlements/{id}` (L430); `GET /api/v1/admin/prize-entitlements/report` (L436) -> `GAME_CLAIM_REVIEW`
- `POST /api/v1/admin/win-claims/{id}/approve` (L391) -> `GAME_CLAIM_APPROVE`
- `POST /api/v1/admin/win-claims/{id}/reject` (L402); `POST /api/v1/admin/unclaimed-wins/{ticketId}/{pattern}/expire` (L419) -> `GAME_CLAIM_REJECT`

## Notifications and Player-app administration

### `AdminGameReminderController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/notification/controller/AdminGameReminderController.java`

- `GET /api/v1/admin/game-reminders` (L26); `PUT /api/v1/admin/game-reminders` (L28); `PUT /api/v1/admin/game-reminders/rooms/{roomId}` (L37); `GET /api/v1/admin/game-reminders/rooms/{roomId}` (L44) -> `NOTIFICATION_RULE_MANAGE`

### `AdminNotificationController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/notification/controller/AdminNotificationController.java`

- `GET /api/v1/admin/notifications/overview` (L36); `GET /api/v1/admin/notifications/history` (L76); `GET /api/v1/admin/notifications/history/{notificationId}` (L152); `GET /api/v1/admin/notifications/failed-deliveries` (L208) -> `NOTIFICATION_VIEW`
- `GET /api/v1/admin/notifications/templates` (L98); `POST /api/v1/admin/notifications/templates/{eventType}/{locale}` (L108); `PUT /api/v1/admin/notifications/templates/{id}/active` (L169) -> `NOTIFICATION_TEMPLATE_MANAGE`
- `GET /api/v1/admin/notifications/rules` (L178); `GET /api/v1/admin/notifications/event-defaults` (L180); `PUT /api/v1/admin/notifications/event-defaults/{eventType}/{channel}` (L182); `PUT /api/v1/admin/notifications/rules/{category}/{channel}` (L193) -> `NOTIFICATION_RULE_MANAGE`
- `POST /api/v1/admin/notifications/deliveries/{id}/retry` (L228) -> `NOTIFICATION_RETRY`

### Player-app controllers

- `AdminPlayerApkController.java` (`bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/playerapp/controller/AdminPlayerApkController.java`): `GET /api/v1/admin/player-app/apk` (L25); `POST /api/v1/admin/player-app/apk` (L31) -> `ADMIN_APK_MANAGE`
- `AdminPlayerAppController.java` (`bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/playerapp/controller/AdminPlayerAppController.java`):
  - `GET /api/v1/admin/player-app/content` (L41); `PUT /api/v1/admin/player-app/content` (L47); `GET /api/v1/admin/player-app/session-duration` (L54); `PUT /api/v1/admin/player-app/session-duration` (L60); `GET /api/v1/admin/player-app/banners` (L78); `POST /api/v1/admin/player-app/messages/{id}/image` (L84) -> `ADMIN_PLAYER_APP_MANAGE`
  - `GET /api/v1/admin/player-app/messages` (L68); `POST /api/v1/admin/player-app/messages` (L92); `PUT /api/v1/admin/player-app/messages/{id}` (L99); `DELETE /api/v1/admin/player-app/messages/{id}` (L107) -> either `ADMIN_PLAYER_APP_MANAGE` or `NOTIFICATION_BROADCAST_MANAGE`; carousel content is additionally filtered for broadcast-only staff.

## Reporting and support

### `ReportingController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/reporting/api/ReportingController.java`

- `GET /api/v1/admin/reporting/categories` (L51); `GET /api/v1/admin/reporting/reports` (L57); `GET /api/v1/admin/reporting/reports/{reportId}` (L63); `GET /api/v1/admin/reporting/reports/{reportId}/filters` (L69) -> either `REPORT_VIEW` or `REPORT_SCHEDULE_MANAGE`
- `POST /api/v1/admin/reporting/reports/{reportId}/execute` (L75) -> `REPORT_VIEW`
- `POST /api/v1/admin/reporting/reports/{reportId}/export` (L84) -> `REPORT_EXPORT`

### `ReportManagementController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/reporting/api/ReportManagementController.java`

- `GET /api/v1/admin/reporting/saved-configurations` (L36); `POST /api/v1/admin/reporting/saved-configurations` (L39); `PUT /api/v1/admin/reporting/saved-configurations/{id}` (L42); `DELETE /api/v1/admin/reporting/saved-configurations/{id}` (L45); `POST /api/v1/admin/reporting/saved-configurations/{id}/duplicate` (L48); `GET /api/v1/admin/reporting/schedules` (L69); `POST /api/v1/admin/reporting/schedules` (L72); `PUT /api/v1/admin/reporting/schedules/{id}` (L75); `DELETE /api/v1/admin/reporting/schedules/{id}` (L78); `PUT /api/v1/admin/reporting/schedules/{id}/enabled` (L81); `POST /api/v1/admin/reporting/schedules/{id}/run` (L84); `GET /api/v1/admin/reporting/schedules/{id}/executions` (L87) -> `REPORT_SCHEDULE_MANAGE`
- `POST /api/v1/admin/reporting/saved-configurations/{id}/execute` (L51) -> `REPORT_VIEW`
- `GET /api/v1/admin/reporting/executions/{executionId}/download` (L90) -> `REPORT_EXPORT`

### `AdminSupportController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/support/controller/AdminSupportController.java`

- `GET /api/v1/admin/support/tickets` (L46); `GET /api/v1/admin/support/tickets/report` (L58); `GET /api/v1/admin/support/tickets/assignees` (L70); `GET /api/v1/admin/support/tickets/{ticketId}` (L76) -> `SUPPORT_TICKET_VIEW`
- `POST /api/v1/admin/support/tickets/{ticketId}/assign` (L82); `POST /api/v1/admin/support/tickets/{ticketId}/messages` (L92); `POST /api/v1/admin/support/tickets/{ticketId}/notes` (L102) -> `SUPPORT_TICKET_RESPOND`
- `PUT /api/v1/admin/support/tickets/{ticketId}/status` (L112) -> either `SUPPORT_TICKET_RESPOND` or `SUPPORT_TICKET_RESOLVE`

## Deposits, gateway, wallet, and financial operations

### `AdminDepositController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/wallet/controller/AdminDepositController.java`

- `GET /api/v1/admin/deposits/automation-control` (L60); `POST /api/v1/admin/deposits/automation-control` (L66) -> `FINANCE_DEPOSIT_POLICY_MANAGE`
- `GET /api/v1/admin/deposits` (L74); `GET /api/v1/admin/deposits/{id}` (L83); `GET /api/v1/admin/deposits/{id}/payment-evidence` (L89); `GET /api/v1/admin/deposits/report` (L96); `GET /api/v1/admin/deposits/{id}/statement-entries` (L162); `GET /api/v1/admin/deposits/{id}/verifications` (L182); `GET /api/v1/admin/deposits/{id}/posting` (L189) -> `FINANCE_DEPOSIT_VIEW`
- `POST /api/v1/admin/deposits/{id}/approve` (L108) -> `FINANCE_DEPOSIT_APPROVAL_PREPARE`
- `POST /api/v1/admin/deposits/{id}/confirm` (L119) -> `FINANCE_DEPOSIT_CONFIRM`
- `POST /api/v1/admin/deposits/{id}/reject` (L129) -> `FINANCE_DEPOSIT_REJECT`
- `POST /api/v1/admin/deposits/{id}/verify` (L140); `GET /api/v1/admin/deposits/verification-discrepancies` (L195) -> `FINANCE_DEPOSIT_VERIFY`
- `POST /api/v1/admin/deposits/statement-entries` (L151) -> `FINANCE_DEPOSIT_EVIDENCE_RECORD`
- `POST /api/v1/admin/deposits/{id}/receiving-account-remediation` (L171) -> `GATEWAY_RECEIVING_ACCOUNT_ACTIVATE`

### `AdminPaymentGatewayController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/wallet/controller/AdminPaymentGatewayController.java`

- `GET /api/v1/admin/payment-gateway/provider-settings` (L96); `GET /api/v1/admin/payment-gateway/providers` (L102); `GET /api/v1/admin/payment-gateway/providers/{providerCode}` (L108) -> `GATEWAY_PROVIDER_VIEW`
- `POST /api/v1/admin/payment-gateway/provider-settings` (L114) -> `GATEWAY_PROVIDER_MANAGE`
- `GET /api/v1/admin/payment-gateway/health-settings` (L122); `POST /api/v1/admin/payment-gateway/health-settings` (L125); `POST /api/v1/admin/payment-gateway/devices/{deviceIdentifier}/suspend` (L286); `POST /api/v1/admin/payment-gateway/devices/{deviceIdentifier}/activate` (L294); `POST /api/v1/admin/payment-gateway/devices/{deviceIdentifier}/assignment` (L302) -> `GATEWAY_DEVICE_MANAGE`
- `POST /api/v1/admin/payment-gateway/enrollments` (L133); `GET /api/v1/admin/payment-gateway/enrollments/recovery` (L142); `POST /api/v1/admin/payment-gateway/enrollments/{invitationIdentifier}/replace` (L150) -> `GATEWAY_DEVICE_ENROLL`
- `GET /api/v1/admin/payment-gateway/devices` (L159); `GET /api/v1/admin/payment-gateway/devices/{deviceIdentifier}` (L165); `GET /api/v1/admin/payment-gateway/devices/{deviceIdentifier}/audit` (L211) -> `GATEWAY_DEVICE_VIEW`
- `GET /api/v1/admin/payment-gateway/exceptions` (L175); `POST /api/v1/admin/payment-gateway/exceptions/{caseType}/{caseId}/resolve` (L217); `POST /api/v1/admin/payment-gateway/events/{paymentEventId}/retry-matching` (L225) -> `GATEWAY_EXCEPTION_REVIEW`
- `GET /api/v1/admin/payment-gateway/overview` (L181); `GET /api/v1/admin/payment-gateway/events` (L187) -> `GATEWAY_PAYMENT_VIEW`
- `GET /api/v1/admin/payment-gateway/reconciliation/runs` (L232); `GET /api/v1/admin/payment-gateway/reconciliation/daily-report` (L247); `GET /api/v1/admin/payment-gateway/reconciliation/alerts` (L267) -> `GATEWAY_RECONCILIATION_VIEW`
- `POST /api/v1/admin/payment-gateway/reconciliation/run` (L240); `POST /api/v1/admin/payment-gateway/reconciliation/daily-report/run` (L258); `POST /api/v1/admin/payment-gateway/provider-reports/import` (L275) -> `GATEWAY_RECONCILIATION_MANAGE`
- `POST /api/v1/admin/payment-gateway/devices/{deviceIdentifier}/revoke` (L310) -> `GATEWAY_DEVICE_REVOKE`

### `DepositBankAccountController.java`
Source: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/wallet/controller/DepositBankAccountController.java`. Class prefix is `/api/v1`; methods carry their own `/admin/...` path.

- `GET /api/v1/admin/deposit-bank-accounts` (L32); `GET /api/v1/admin/deposit-bank-accounts/telebirr` (L43) -> `GATEWAY_RECEIVING_ACCOUNT_VIEW`
- `POST /api/v1/admin/deposit-bank-accounts` (L36); `POST /api/v1/admin/deposit-bank-accounts/telebirr` (L49) -> both `GATEWAY_RECEIVING_ACCOUNT_MANAGE` and `GATEWAY_RECEIVING_ACCOUNT_ACTIVATE`
- `PUT /api/v1/admin/deposit-bank-accounts/telebirr/{accountId}/enabled` (L57); `PUT /api/v1/admin/deposit-bank-accounts/{accountId}/active` (L66) -> `GATEWAY_RECEIVING_ACCOUNT_ACTIVATE`
- `PUT /api/v1/admin/deposit-bank-accounts/{accountId}/player-deposit-eligibility` (L73) -> `GATEWAY_RECEIVING_ACCOUNT_MANAGE`
- `GET /api/v1/admin/payment-gateway/receiving-accounts` (L81); `GET /api/v1/admin/payment-gateway/receiving-accounts/{accountId}` (L95) -> `GATEWAY_RECEIVING_ACCOUNT_VIEW`
- `POST /api/v1/admin/payment-gateway/receiving-accounts` (L87); `PUT /api/v1/admin/payment-gateway/receiving-accounts/{accountId}` (L101) -> `GATEWAY_RECEIVING_ACCOUNT_MANAGE`

### Reward, wallet-adjustment, deposit-policy, transfer, and withdrawal controllers

- `AdminSignupRewardController.java` (`bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/wallet/controller/AdminSignupRewardController.java`):
  - `GET /api/v1/admin/wallet/signup-rewards/settings` (L44); `GET /api/v1/admin/wallet/signup-rewards/settings/history` (L50); `POST /api/v1/admin/wallet/signup-rewards/settings` (L59); `PUT /api/v1/admin/wallet/signup-rewards/settings/{policyId}/status` (L66); `GET /api/v1/admin/wallet/signup-rewards/campaigns` (L80); `POST /api/v1/admin/wallet/signup-rewards/campaigns` (L87); `POST /api/v1/admin/wallet/signup-rewards/grants` (L95) -> `REWARD_CAMPAIGN_MANAGE`
  - `GET /api/v1/admin/wallet/signup-rewards/grants` (L73); `GET /api/v1/admin/wallet/signup-rewards/promotional-grants` (L107) -> `REWARD_GRANT_VIEW`
- `AdminWalletAdjustmentController.java` (`bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/wallet/controller/AdminWalletAdjustmentController.java`):
  - `POST /api/v1/admin/players/{id}/wallet-adjustments` (L40); `POST /api/v1/admin/players/{id}/wallet-adjustments/requests` (L51) -> `FINANCE_WALLET_ADJUSTMENT_REQUEST`
  - `GET /api/v1/admin/players/{id}/wallet-adjustments/requests` (L62); `GET /api/v1/admin/wallet-adjustment-requests` (L68) -> `FINANCE_WALLET_ADJUSTMENT_VIEW`
  - `POST /api/v1/admin/wallet-adjustment-requests/{requestId}/approve` (L74) -> `FINANCE_WALLET_ADJUSTMENT_APPROVE`
  - `POST /api/v1/admin/wallet-adjustment-requests/{requestId}/reject` (L85) -> `FINANCE_WALLET_ADJUSTMENT_REJECT`
- `AdminWalletDepositPolicyController.java` (`bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/wallet/controller/AdminWalletDepositPolicyController.java`): `GET /api/v1/admin/wallet/deposit-policy` (L32); `GET /api/v1/admin/wallet/deposit-policy/history` (L38); `POST /api/v1/admin/wallet/deposit-policy` (L44) -> `FINANCE_DEPOSIT_POLICY_MANAGE`
- `AdminWalletTransferController.java` (`bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/wallet/controller/AdminWalletTransferController.java`):
  - `GET /api/v1/admin/wallet/transfers/settings` (L37); `GET /api/v1/admin/wallet/transfers/settings/history` (L43); `POST /api/v1/admin/wallet/transfers/settings` (L52); `PUT /api/v1/admin/wallet/transfers/settings/{policyId}/status` (L59) -> `FINANCE_TRANSFER_POLICY_MANAGE`
  - `GET /api/v1/admin/wallet/transfers` (L66); `GET /api/v1/admin/wallet/transfers/{id}` (L77) -> `FINANCE_TRANSFER_VIEW`
- `AdminWithdrawalController.java` (`bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/wallet/controller/AdminWithdrawalController.java`):
  - `GET /api/v1/admin/wallet/withdrawals` (L13); `GET /api/v1/admin/wallet/withdrawals/{id}` (L14) -> `FINANCE_WITHDRAWAL_VIEW`
  - `GET /api/v1/admin/wallet/withdrawals/policy` (L15); `GET /api/v1/admin/wallet/withdrawals/policy/history` (L16); `POST /api/v1/admin/wallet/withdrawals/policy` (L17); `PUT /api/v1/admin/wallet/withdrawals/policy/{policyId}/status` (L18) -> `FINANCE_WITHDRAWAL_POLICY_MANAGE`
  - `POST /api/v1/admin/wallet/withdrawals/{id}/completion` (L19) -> `FINANCE_WITHDRAWAL_PREPARE`
  - `POST /api/v1/admin/wallet/withdrawals/{id}/complete` (L20) -> `FINANCE_WITHDRAWAL_CONFIRM`
  - `POST /api/v1/admin/wallet/withdrawals/{id}/reject` (L21) -> `FINANCE_WITHDRAWAL_REJECT`

## Non-controller entry points and exclusions

### Performance-test-only controller

`PerformanceTargetController.java` exposes `GET /api/v1/admin/performance-target` (L14, L32-42) only under `performance-test`; `SecurityConfig.java:97-101` permits the GET in that profile. It is not protected by a staff RBAC permission. The handler requires `X-Performance-Guard-Token` and verifies the disposable database identity. Keep this profile disabled outside isolated performance testing.

### WebSocket

`GET /ws` is a public transport handshake, not a user-authorized subscription (`SecurityConfig.java:107-116`; `GameWebSocketConfig.java:49-52`). STOMP CONNECT requires a bearer JWT. Subscriptions are:

- `/user/queue/notifications` -> authenticated `PLAYER` (`GameWebSocketJwtChannelInterceptor.java:65-69`; `GameWebSocketSecurityConfig.java:21`)
- `/topic/sessions` -> authenticated JWT session (`GameWebSocketJwtChannelInterceptor.java:71-72`)
- `/topic/session/{numericSessionId}/draws` -> authenticated JWT session plus `GameAccessService.requireSessionAccess` (`GameWebSocketJwtChannelInterceptor.java:74-76`)
- Client STOMP MESSAGE and `/app/**` sends are denied (`GameWebSocketSecurityConfig.java:19-20`). No `@MessageMapping` or `@SubscribeMapping` handlers were found. Outbound draw/state/notification publishers are server-side listeners; subscriber and outbound-revocation checks are the authorization boundary.

### Scheduled and background operations

These are internal timer invocations, not HTTP endpoints and have no staff principal/permission annotation. Management of scheduled-process controls is exposed separately through `GET` and `PATCH /api/v1/admin/scheduled-processes`.

- `GameScheduledJobs.runLiveDrawSweep` (L32-35), `runAutomaticClaimSweep` (L57-61), `reportOverdueUnclaimedWins` (L91-94): `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/game/service/GameScheduledJobs.java`
- `GameReminderScheduledJobs.dispatch` (L26-28), notification event/delivery dispatchers (L54-56, L86-88), and `NotificationOperationalMetrics.refresh` (L65-66): corresponding files under `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/notification/service/`
- `ReportSchedulingJobs.dispatch` (L35-36), `expireArtifacts` (L64-65): `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/reporting/service/ReportSchedulingJobs.java`. Scheduled report execution rebuilds the owner’s current staff authorities and rejects owners lacking `REPORT_SCHEDULE_MANAGE` (`ReportManagementService.java:235-245, 353-365`).
- Payment gateway daily reconciliation, pending-match recovery, operational metrics, and retention jobs are internal invocations under `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/wallet/service/`; the reviewed service routes expose separate permissioned admin controls.

### Explicit exclusions

Player/public APIs and payment-gateway machine APIs are not administrative staff endpoints. Payment-gateway routing has separate policy: enrollment POST is allowlisted, `/api/v1/payment-gateway/devices/**` requires `ROLE_PAYMENT_GATEWAY`, and other `/api/v1/payment-gateway/**` routes are denied (`SecurityConfig.java:115-120`). Public auth/token endpoints, API documentation, health, APK download, and the HTTP WebSocket handshake are likewise not staff-permission endpoints.

This is a source inventory, not exhaustive runtime authorization proof. Negative endpoint tests and the deployment-specific effective permission configuration must be reviewed alongside this file.
