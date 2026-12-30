# Staff RBAC implementation and readiness

## Recommendation

**Not ready for production rollout.** The database-backed role catalog, explicit staff/player identity, role-derived permission propagation, and permission enforcement across the reviewed Admin surfaces are implemented. `V156` maps only the exact, eligible designated legacy administrator and unambiguous SUPPORT-only staff from the `V153.1` snapshot; other ADMIN, conflicting, and ledger identities remain held for explicit review. `V158` adds migration reconciliation and fail-closed checks; `V164` adds explicit one-time initial administrator provisioning, durable authorization evidence, expired-invitation recovery, and a one-time initial dual-control marker. `V167` retires direct ledger grants and migrates to role-based ledger permissions with immutable per-user impact evidence. `V168` adds structured staff-role assignment reasons while preserving historical free-text reasons. The guarded synthetic migration rehearsal passed through V169; current source has advanced through V172, and production Flyway history, account impact, and data-bearing restore remain unverified. Do not apply or deploy to production without the required approvals.

## Permission model

System role templates are seeded by `V152.1__introduce_staff_permission_roles.sql` and mirrored by `StaffRoleTemplate`. `V154` adds the dedicated system-health permission to `SYSTEM_ADMIN`; `V155` grants report visibility to operational templates. Exactly eight predefined protected system roles remain active; legitimate user-created custom roles are separate and preserved. The protected `SYSTEM_ADMIN` mapping must equal its 24-permission application template; it does not receive financial transaction or accounting-maintenance permissions. Initial production bootstrap is disabled by default, accepts one new identity only on an empty fresh database, and records its independently authorized completion in V164. It does not promote existing accounts or run again on restarts.

The deployment validator and bootstrap runner both reject production bootstrap,
recovery, and recipient-list settings in the `test` lane. QA accounts use the
separate guarded QA bootstrap; ordinary deployments leave production bootstrap
disabled and do not configure `ADMIN_BOOTSTRAP_EMAILS`.

| Template | Intended scope |
|---|---|
| `SYSTEM_ADMIN` | Staff/role administration, audit, player-app and scheduler administration |
| `GAME_OPERATOR` | Session and room operations, game policies, ticket lookup, claim review |
| `CUSTOMER_SUPPORT` | Player/session/ticket viewing, ticket responses/resolution, reward-grant viewing and scoped reports |
| `FINANCE_OFFICER` | Deposit evidence/verification and approval preparation, withdrawal preparation, transfer and ledger viewing; ledger backfill preview, preparation and execution |
| `FINANCE_MANAGER` | Independent financial transaction and claim approvals, financial policy management, ledger viewing, backfill approval and audit-history viewing |
| `PAYMENT_GATEWAY_OPERATOR` | Gateway providers, receiving accounts, devices, payments, exceptions and reconciliation |
| `COMMUNICATIONS_MANAGER` | Notification activity, templates, rules, broadcasts, retries and report viewing |
| `AUDITOR` | Read-only finance, gateway payment, report and audit access |

Ledger capabilities are inherited only from active assigned roles. `FINANCE_OFFICER` has `FINANCE_LEDGER_VIEW`, `FINANCE_LEDGER_BACKFILL_PREVIEW`, `FINANCE_LEDGER_BACKFILL_PREPARE`, and `FINANCE_LEDGER_BACKFILL_EXECUTE`; `FINANCE_MANAGER` has `FINANCE_LEDGER_VIEW` and `FINANCE_LEDGER_BACKFILL_APPROVE`; `AUDITOR` has read-only ledger and reconciliation access plus audit-history viewing. `SYSTEM_ADMIN` does not receive ledger backfill permissions from its role. No direct grant or access-request path remains. Custom roles cannot be used to assign sensitive permissions, and protected system roles cannot be edited or deactivated.

| Permission | Finance Officer | Finance Manager |
|---|---|---|
| `FINANCE_LEDGER_VIEW` | Included by role | Included by role |
| `FINANCE_LEDGER_BACKFILL_PREVIEW` | Included by role | Not included |
| `FINANCE_LEDGER_BACKFILL_PREPARE` | Included by role | Not included |
| `FINANCE_LEDGER_BACKFILL_APPROVE` | Not included | Included by role |
| `FINANCE_LEDGER_BACKFILL_EXECUTE` | Included by role | Not included |

The wider finance permission mapping is:

| Permission domain | Finance Officer | Finance Manager | Auditor | System Admin |
|---|---|---|---|---|
| Deposit evidence, verification and approval preparation | View/evidence/verify/prepare | View | View | — |
| Deposit confirmation and rejection | — | Confirm/reject | — | — |
| Withdrawal preparation | View/prepare | View | View | — |
| Withdrawal confirmation and rejection | — | Confirm/reject | — | — |
| Transfer view and financial policy controls | Transfer view | Transfer view; deposit, withdrawal and transfer policy controls | — | — |
| Ledger view | Yes | Yes | Read-only | — |
| Ledger backfill | Preview/prepare/execute | Independent approval | — | — |
| Wallet adjustment | View/request | View/approve/reject | — | — |
| Win claims | Review | Review/approve/reject | — | — |
| Reconciliation | Read-only | Read-only | Read-only | — |
| Gateway payments | — | — | Read-only | — |
| Financial audit history | — | `ADMIN_AUDIT_VIEW` | `ADMIN_AUDIT_VIEW` | Existing broad audit permission |

## Authoritative identity and permission model

`users.identity_type` is authoritative for account boundaries. Player permissions continue to use the `PLAYER` entry in `user_roles`; that table is constrained to `PLAYER` by V161. Staff identities have no legacy `user_roles` assignments: effective permissions are the distinct union of permissions from all active roles in `user_staff_roles`. Direct permission grants are not an authorization source. `PAYMENT_GATEWAY` identities authenticate through the separate gateway security flow and do not inherit player or staff authorities.

`ADMIN`, `SUPPORT`, `LEDGER_APPLY`, `FINANCE_APPROVER`, `FINANCE_POLICY_MANAGER`, `LEDGER_BACKFILL_PREPARER`, `LEDGER_BACKFILL_APPROVER`, `LEDGER_BACKFILL_EXECUTOR`, `FINANCE_LEDGER_PREPARER`, `FINANCE_LEDGER_APPROVER`, and `FINANCE_LEDGER_EXECUTOR` are retired. Historical migration snapshots and user access-request rows remain available for audit/reconciliation; V166 removes retired role assignments, deactivates their role records, and marks pending requests referencing retired role keys or permissions stale. They are not runtime authorization fallbacks or assignable role options.

## Implemented endpoint-to-permission inventory

This table covers endpoints changed or added in this implementation, not every endpoint in the application.

| Endpoint | Required permission / control |
|---|---|
| `/api/v1/admin/**` | `STAFF_IDENTITY`; individual operations additionally require their permission |
| `GET /api/v1/admin/roles`, `GET /api/v1/admin/roles/permissions`, `GET /api/v1/admin/roles/{roleKey}` | `ADMIN_ROLE_VIEW` |
| `POST /api/v1/admin/roles`, `PUT /api/v1/admin/roles/{roleKey}`, `DELETE /api/v1/admin/roles/{roleKey}` | `ADMIN_ROLE_MANAGE`; service validates sensitive grants, protected roles, versions, assignments and audit reason |
| `PUT /api/v1/admin/roles/users/{userId}` | `ADMIN_ROLE_ASSIGN`; sensitive grants additionally require `ADMIN_ROLE_ASSIGN_SENSITIVE`; role changes invalidate the target's existing tokens |
| `GET /api/v1/admin/roles/assignment-reasons` | `ADMIN_ROLE_ASSIGN`; returns the backend-owned localized reason catalog |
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

Staff endpoints require the staff identity authority plus operation-specific effective permissions. No `ROLE_ADMIN` or `ROLE_SUPPORT` fallback is supported. Mutating role operations validate delegation scope, target identity, request version, and audit evidence in `StaffRoleService`.

## Staff role assignment reasons

New staff-role assignment changes require one reason code from the backend-owned `GET /api/v1/admin/roles/assignment-reasons` catalog. `OTHER` requires nonblank details; other reasons may include optional details, with a 500-character maximum. The Admin UI uses the returned English and Amharic labels rather than defining its own catalog. V168 stores the code/details on role-access requests and records them, with localized labels, in assignment audit metadata. Existing request and audit reason text is not rewritten; historical request rows keep a null `reason_code` and continue to display their original free-text reason.

Role-assignment expiration is not implemented. `TEMPORARY_ASSIGNMENT` is therefore intentionally absent from the catalog; temporary role assignments require a separate enhancement that enforces expiration and revokes effective permissions.

## Additional permission-enforced domains

The implementation also adds method-level permission checks for the following endpoint groups. This is a domain summary, not an exhaustive route inventory; inspect the controller annotations and authorization tests before relying on any individual route.

| Domain | Permission examples |
|---|---|
| Dashboard, players, player status, verification and activity | `DASHBOARD_VIEW`, `PLAYER_VIEW`, `PLAYER_STATUS_MANAGE`, `PLAYER_VERIFY`, and activity-specific finance, support, ticket and claim permissions |
| Game sessions, rooms, policies, tickets, claims and recovery | `GAME_SESSION_VIEW`, `GAME_SESSION_CREATE`, `GAME_SESSION_UPDATE`, `GAME_SESSION_START`, `GAME_ROOM_MANAGE`, `GAME_POLICY_MANAGE`, `GAME_TICKET_VIEW`, `GAME_CLAIM_*`, and `GAME_CLAIM_RECOVERY` |
| Support and community moderation | `SUPPORT_TICKET_VIEW`, `SUPPORT_TICKET_RESPOND`, `SUPPORT_TICKET_RESOLVE`, and `PLAYER_COMMUNITY_MODERATE` |
| Payment gateways and receiving accounts | Provider, device, enrollment, payment, exception, reconciliation and receiving-account view/manage/activate/revoke permissions |
| Notifications and scheduled processes | `NOTIFICATION_VIEW`, `NOTIFICATION_TEMPLATE_MANAGE`, `NOTIFICATION_RULE_MANAGE`, `NOTIFICATION_RETRY`, and `ADMIN_SCHEDULER_MANAGE` |
| Reporting, financial ledger and backfill | `REPORT_VIEW`, `REPORT_EXPORT`, `REPORT_SCHEDULE_MANAGE`, `FINANCE_LEDGER_VIEW`, and role-inherited `FINANCE_LEDGER_BACKFILL_PREVIEW`, `FINANCE_LEDGER_BACKFILL_PREPARE`, `FINANCE_LEDGER_BACKFILL_APPROVE`, and `FINANCE_LEDGER_BACKFILL_EXECUTE` permissions |
| Player app and APK administration | `ADMIN_PLAYER_APP_MANAGE` and `ADMIN_APK_MANAGE` |
| Wallet adjustments and promotional rewards | Separate wallet-adjustment view/request/approve/reject permissions; `REWARD_CAMPAIGN_MANAGE` and `REWARD_GRANT_VIEW` |

Admin navigation, route protection, page actions and certain data queries are also permission-aware. For example, grant-history access is distinct from campaign management, and UI tests cover that grant viewers do not load campaign data or receive campaign-awarding controls. Backend method authorization remains authoritative; UI gating is not a security boundary.

## Data migration and account mapping

`V152.1__introduce_staff_permission_roles.sql` creates the role/permission catalog, role assignments and seeded templates. `V153.1__separate_staff_and_player_identities.sql` separates staff and player identities, snapshots legacy staff assignments, quarantines ambiguous identities, and removes legacy staff roles. `V154` and `V155` add health and operational report mappings. `V156` maps eligible designated legacy administrator and SUPPORT-only accounts without changing their IDs, credentials, or account status, and increments their security-token versions. Other legacy administrator identities, role conflicts, identity conflicts, and `LEDGER_APPLY` accounts are recorded for review, not promoted. `V157` extends the permission mappings; `V158` records fresh/existing initialization, adds an auditable review lifecycle, and validates mapping and snapshot reconciliation. `V160` snapshots users affected by removal of shared financial permissions and separates policy controls from transaction approvals. `V161` fails closed if any non-PLAYER legacy `user_roles` rows remain, then constrains that table to the player role without deleting migration evidence. `V164` adds immutable singleton evidence for the initial admin and initial dual-control setup, plus independently approved audit entries for expired initial invitations. `V165` consolidates standard finance roles; the standalone ledger roles remain only as historical migration state. `V166` retires both generations of standalone ledger role keys, migrates only previously held direct permissions for users already in the corresponding Finance roles, preserves custom roles and audit evidence, and stales affected pending requests without auto-assigning finance roles. `V167` adds the ledger permissions to the standard Finance Officer, Finance Manager and Auditor mappings; snapshots direct grants and per-user permission deltas in immutable history, increments affected token versions, stales pending direct requests, and drops the active grant table. `V168` adds nullable structured reason code/details columns to role access requests without backfilling historical rows. Users whose old access is not covered by their unchanged assigned roles remain flagged for authorized role review; no replacement roles are automatically assigned.

Before rollout:

1. Reconcile the sanitized V158 report and the review table with an authorized business owner. Resolve only individually reviewed identities using an authorized audited operation; unresolved rows remain on hold.
2. For a genuinely fresh database only, authorize and identity-verify one bootstrap recipient, require separate operator and approver identities, enable `ADMIN_INITIAL_BOOTSTRAP_ENABLED` for that reviewed deployment, and preserve the emitted V164 evidence. Disable the setting and remove the recipient and references after success. Existing installations must preserve the designated `kirshipay+admin@gmail.com` identity and use normal role approval or the narrowly scoped audited recovery process; never use a deployment email list to promote an existing account. Do not use the development, QA, or Android-test bootstrap profiles in production.
3. Before release, run the current `StaffRbacMigrationIntegrationTest`, `FinancialLedgerBackfillParityIntegrationTest`, and `DeploymentAdminBootstrapIntegrationTest` with the guarded isolated MySQL configuration. Earlier migration rehearsals predate V164/V167 and do not validate the latest bootstrap, direct-grant archival, or restart behavior.
4. Reconcile the proposed assignments with Finance, Game Operations, Support and audit owners. Verify maker/checker identities are distinct and that `SYSTEM_ADMIN` does not receive finance approvals.
5. Apply assignments as explicit, audited actions in a controlled rollout. Re-fetch profiles and verify old tokens are rejected before enabling permission-only enforcement.
6. Monitor denied requests and audit events. If recovery is needed, follow the two-person identity verification and audited exact-account recovery process in the [RBAC migration recovery runbook](./staff-rbac-migration-recovery.md); it does not create accounts, activate users, or promote arbitrary identities.

## Validation evidence

- Current backend validation — **passed**; the focused role-union, role-template/migration, migration-safety-callback, role-service, and transactional-authorization suites ran 27 tests with 0 failures/errors/skips. Maven compiled all 173 backend test sources.
- Current Admin validation — **passed**; `AdminUsersPage.test.tsx` and `StaffRolesPage.test.tsx` ran 19 tests with 0 failures, `npm run build` succeeded, and ESLint passed on changed Admin files. Vite emitted only its existing large-chunk warning.
- Current backend compile and focused bootstrap/RBAC tests — **passed**; `DeploymentAdminBootstrapServiceTest`, `DeploymentAdminBootstrapRunnerTest`, `StaffRoleServiceAuthorizationTest`, `StaffRbacInitializationValidationRunnerTest`, and `StaffRbacMigrationSafetyCallbackTest` ran 29 tests with 0 failures/errors/skips. Maven also compiled all 173 backend test sources.
- Latest targeted RBAC verification — **passed**; six backend test classes ran 27 tests with 0 failures/errors/skips, covering the exact role catalog, migration callback safety, role and permission authorization, transactional permission refresh, and legacy authorization architecture.
- Admin verification — **passed**; `npm run build` completed and `StaffRolesPage.test.tsx` passed all 5 tests.
- Deployment workflow/configuration tests — **30 passed, 0 failures, 3 skipped** using `python deployment/aws/tests/test_selective_deployment.py`.
- `git diff --check` — **passed**.
- Current `StaffRbacMigrationIntegrationTest`, `DeploymentAdminBootstrapIntegrationTest`, and `FinancialLedgerBackfillParityIntegrationTest` — database-backed, opt-in tests requiring the guarded isolated MySQL environment; not run because its required isolated-database configuration was absent. The updated V167 rehearsal covers archived grants, stale requests, no automatic role assignment, token invalidation, and 404 responses from removed APIs. Do not run the destructive rehearsal unless its documented isolated-DB guard is satisfied.
- An earlier pre-V164 migration rehearsal passed on an isolated local MySQL 8.0.36 instance. It exercised V156/V158 partial-DDL guard and retry, migration mapping, identity and financial/audit preservation, token invalidation, login, and dashboard access. It does not verify the current V164 bootstrap/recovery behavior.
- The earlier integration fixture's sanitized reconciliation was synthetic test data, not a count of deployed accounts.
- The real account `kirshipay+admin@gmail.com` and any existing support accounts have not been queried or verified. No production or QA database was accessed.
- The [staff role management screenshot](../../bingo-admin/docs/rbac-screenshots/staff-roles.png) is a UI artifact only, generated with synthetic, in-memory API fixtures.

The current V164 and V167 migrations have not been rehearsed against MySQL, production, or QA. The live installation's user data has not been queried.

## Remaining gaps and risks

- The permission catalog and templates are not evidence that every endpoint is protected. Finish the endpoint-to-permission inventory and add negative API/service tests for every privileged route, including aliases and scheduled/background execution.
- Live V153.1 snapshot reconciliation, production-account mapping, initial bootstrap approval, V164/V167 MySQL recovery scenarios, and operational recovery have not been verified. Earlier MySQL rehearsals validate only older migration behavior with synthetic data; they do not establish the live designated account's status or effective roles.
- The Admin role-management screen supports custom-role create, edit and deactivate; assignment remains on the staff-account review page. Deactivation is blocked while a role has any assignments.
- The role-management screenshot is a UI artifact only; it does not demonstrate backend connectivity or a completed production rollout.
- `FINANCE_MANAGER` inherits the existing broad `ADMIN_AUDIT_VIEW` permission to satisfy audit-history access; that permission is not finance-scoped, so its cross-domain visibility should be reviewed before rollout.
