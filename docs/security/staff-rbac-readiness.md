# Staff RBAC implementation and readiness

## Recommendation

**Not ready for production rollout.** The database-backed role catalog, explicit staff/player identity, permission propagation, and permission enforcement across the reviewed Admin surfaces are implemented. `V153` quarantines ambiguous identities and removes legacy staff assignments from `user_roles`; it does not map existing staff to least-privilege roles. The migrations have not been rehearsed against an isolated MySQL 8 instance, and account mapping, recovery, and complete endpoint coverage remain release gates. Do not enable production permission-only enforcement until those gates are closed.

## Permission model

System role templates are seeded by `V152__introduce_staff_permission_roles.sql` and mirrored by `StaffRoleTemplate`. `V154` adds the dedicated system-health permission to `SYSTEM_ADMIN`; `V155` grants report visibility to operational templates. `SYSTEM_ADMIN` does not receive finance approval permissions. The configured deployment bootstrap email allowlist creates new identities as `STAFF` with `SYSTEM_ADMIN`; it does not promote existing accounts.

| Template | Intended scope |
|---|---|
| `SYSTEM_ADMIN` | Staff/role administration, audit, player-app and scheduler administration |
| `GAME_OPERATOR` | Session and room operations, game policies, ticket lookup, claim review |
| `FINANCE_OFFICER` | Deposit evidence/verification and approval preparation, withdrawal preparation, transfer and ledger viewing |
| `FINANCE_APPROVER` | Deposit and withdrawal confirmation/rejection, claim review/approval/rejection |
| `PAYMENT_GATEWAY_OPERATOR` | Gateway providers, receiving accounts, devices, payments, exceptions and reconciliation |
| `CUSTOMER_SUPPORT` | Player/session/ticket viewing, ticket responses/resolution, reward-grant viewing and scoped reports |
| `COMMUNICATIONS_MANAGER` | Notification activity, templates, rules, broadcasts, retries and report viewing |
| `AUDITOR` | Read-only finance, gateway payment, report and audit access |

Custom roles use the same permission catalog. Sensitive permission grants require `ADMIN_ROLE_ASSIGN_SENSITIVE`; protected system roles cannot be edited or deactivated.

## Implemented endpoint-to-permission inventory

This table covers endpoints changed or added in this implementation, not every endpoint in the application.

| Endpoint | Required permission / control |
|---|---|
| `/api/v1/admin/**` | `STAFF_IDENTITY`; individual operations additionally require their permission |
| `GET /api/v1/admin/roles`, `GET /api/v1/admin/roles/permissions`, `GET /api/v1/admin/roles/{roleKey}` | `ADMIN_ROLE_VIEW` |
| `POST /api/v1/admin/roles`, `PUT /api/v1/admin/roles/{roleKey}`, `DELETE /api/v1/admin/roles/{roleKey}` | `ADMIN_ROLE_MANAGE`; service validates sensitive grants, protected roles, versions, assignments and audit reason |
| `PUT /api/v1/admin/roles/users/{userId}` | `ADMIN_ROLE_ASSIGN`; sensitive grants additionally require `ADMIN_ROLE_ASSIGN_SENSITIVE`; role changes invalidate the target's existing tokens |
| `GET /api/v1/admin/reporting/**` | `REPORT_VIEW` plus each report's domain permission (for example `SUPPORT_TICKET_VIEW`, `FINANCE_DEPOSIT_VIEW`, `FINANCE_LEDGER_VIEW`, or `ADMIN_AUDIT_VIEW`) |
| Scheduled report execution | Rebuilds the active staff owner's permissions from active `user_staff_roles`; legacy `user_roles` are not used |
| `GET /api/v1/admin/deposits`, `/report`, `/{id}`, `/{id}/payment-evidence`, `/{id}/statement-entries`, `/{id}/verifications`, `/{id}/posting` | `FINANCE_DEPOSIT_VIEW` |
| `POST /api/v1/admin/deposits/{id}/approve`, `/{id}/confirm`, `/{id}/reject`, `/{id}/verify`, `/statement-entries` | `FINANCE_DEPOSIT_APPROVAL_PREPARE`, `FINANCE_DEPOSIT_CONFIRM`, `FINANCE_DEPOSIT_REJECT`, `FINANCE_DEPOSIT_VERIFY`, `FINANCE_DEPOSIT_EVIDENCE_RECORD`, respectively; preparation and confirmation remain maker-checker separated |
| `GET/POST /api/v1/admin/deposits/automation-control` | `FINANCE_DEPOSIT_POLICY_MANAGE` |
| `GET /api/v1/admin/wallet/withdrawals`, `/{id}` | `FINANCE_WITHDRAWAL_VIEW` |
| `POST /api/v1/admin/wallet/withdrawals/{id}/completion`, `/{id}/complete`, `/{id}/reject` | `FINANCE_WITHDRAWAL_PREPARE`, `FINANCE_WITHDRAWAL_CONFIRM`, `FINANCE_WITHDRAWAL_REJECT`; external payout recording and confirmation remain separate |
| `GET/POST /api/v1/admin/wallet/withdrawals/policy`, `GET .../policy/history`, `PUT .../policy/{policyId}/status` | `FINANCE_WITHDRAWAL_POLICY_MANAGE` |
| `GET /api/v1/admin/win-claims`, `/{id}` | `GAME_CLAIM_REVIEW` |
| `POST /api/v1/admin/win-claims/{id}/approve`, `/{id}/reject` | `GAME_CLAIM_APPROVE`, `GAME_CLAIM_REJECT`, respectively |
| `POST /api/v1/admin/deposits/{id}/receiving-account-remediation` | `GATEWAY_RECEIVING_ACCOUNT_ACTIVATE` |

The role endpoints' controller annotations retain an Admin-role compatibility path. Mutating operations also perform explicit permission checks in `StaffRoleService`; the remaining legacy role paths elsewhere in the application have not all been converted.

## Additional permission-enforced domains

The implementation also adds method-level permission checks for the following endpoint groups. This is a domain summary, not an exhaustive route inventory; inspect the controller annotations and authorization tests before relying on any individual route.

| Domain | Permission examples |
|---|---|
| Dashboard, players, player status, verification and activity | `DASHBOARD_VIEW`, `PLAYER_VIEW`, `PLAYER_STATUS_MANAGE`, `PLAYER_VERIFY`, and activity-specific finance, support, ticket and claim permissions |
| Game sessions, rooms, policies, tickets, claims and recovery | `GAME_SESSION_VIEW`, `GAME_SESSION_CREATE`, `GAME_SESSION_UPDATE`, `GAME_SESSION_START`, `GAME_ROOM_MANAGE`, `GAME_POLICY_MANAGE`, `GAME_TICKET_VIEW`, `GAME_CLAIM_*`, and `GAME_CLAIM_RECOVERY` |
| Support and community moderation | `SUPPORT_TICKET_VIEW`, `SUPPORT_TICKET_RESPOND`, `SUPPORT_TICKET_RESOLVE`, and `PLAYER_COMMUNITY_MODERATE` |
| Payment gateways and receiving accounts | Provider, device, enrollment, payment, exception, reconciliation and receiving-account view/manage/activate/revoke permissions |
| Notifications and scheduled processes | `NOTIFICATION_VIEW`, `NOTIFICATION_TEMPLATE_MANAGE`, `NOTIFICATION_RULE_MANAGE`, `NOTIFICATION_RETRY`, and `ADMIN_SCHEDULER_MANAGE` |
| Reporting, financial ledger and backfill | `REPORT_VIEW`, `REPORT_EXPORT`, `REPORT_SCHEDULE_MANAGE`, `FINANCE_LEDGER_VIEW`, and `FINANCE_LEDGER_BACKFILL_APPLY` |
| Player app and APK administration | `ADMIN_PLAYER_APP_MANAGE` and `ADMIN_APK_MANAGE` |
| Wallet adjustments and promotional rewards | Separate wallet-adjustment view/request/approve/reject permissions; `REWARD_CAMPAIGN_MANAGE` and `REWARD_GRANT_VIEW` |

Admin navigation, route protection, page actions and certain data queries are also permission-aware. For example, grant-history access is distinct from campaign management, and UI tests cover that grant viewers do not load campaign data or receive campaign-awarding controls. Backend method authorization remains authoritative; UI gating is not a security boundary.

## Data migration and account mapping

`V152__introduce_staff_permission_roles.sql` creates the role/permission catalog, role assignments and seeded templates. `V153__separate_staff_and_player_identities.sql` separates staff and player identities, snapshots legacy staff assignments, quarantines ambiguous identities, and removes legacy staff roles. `V154` and `V155` add the health permission and operational report visibility mappings. The identity migration intentionally does **not** map existing staff to new roles. Consequently, legacy staff do not automatically acquire effective permissions.

Before rollout:

1. Inventory and reconcile the `V153` staff snapshot and quarantine rows. Have the accountable business owner map each staff account to one or more least-privilege templates; document exceptions as custom-role definitions.
2. Independently authorize and verify the configured deployment bootstrap email allowlist. New allowlisted accounts receive `SYSTEM_ADMIN`; existing identities are never modified by this bootstrap. Do not use the development, QA, or Android-test bootstrap profiles in production.
3. Apply `V152`–`V155` to an isolated MySQL 8 database; verify migration ordering, row counts, foreign keys, permission/template parity, quarantined-account recovery, role assignment, token-version invalidation, and audit records. Retain a rehearsed restore/rollback procedure.
4. Reconcile the proposed assignments with Finance, Game Operations, Support and audit owners. Verify maker/checker identities are distinct and that `SYSTEM_ADMIN` does not receive finance approvals.
5. Apply assignments as explicit, audited actions in a controlled rollout. Re-fetch profiles and verify old tokens are rejected before enabling permission-only enforcement.
6. Monitor denied requests and audit events, with a documented emergency access/recovery procedure that does not silently grant broad permissions.

## Validation evidence

- Backend compile — **passed**.
- Focused backend RBAC/reporting/websocket tests — **40 passed**, including deployment staff bootstrap, migration/template parity, report permission filtering, report controller authorization, player-account identity checks, and websocket identity/session checks.
- Admin support/dashboard tests — **30 passed**; Admin production build — **passed** with the existing Vite large-chunk warning.
- Backend integration tests requiring an explicitly configured isolated MySQL 8 database were not run; none of `V152`–`V155` was applied or rollback-rehearsed in this session.
- The [staff role management screenshot](../../bingo-admin/docs/rbac-screenshots/staff-roles.png) is a UI artifact only, generated with synthetic, in-memory API fixtures.

The migration has **not** been run against MySQL 8 in this session. Backend integration tests requiring the explicitly configured isolated MySQL 8 database were not run.

## Remaining gaps and risks

- The permission catalog and templates are not evidence that every endpoint is protected. Finish the endpoint-to-permission inventory and add negative API/service tests for every privileged route, including aliases and scheduled/background execution.
- Migration execution, V153 snapshot/quarantine reconciliation, rollback rehearsal, production-account mapping, initial bootstrap allowlist approval, and operational recovery have not been verified.
- The Admin role-management screen supports custom-role create, edit and deactivate; assignment remains on the staff-account review page. Deactivation is blocked while a role has any assignments.
- The role-management screenshot is a UI artifact only; it does not demonstrate backend connectivity or a completed production rollout.
