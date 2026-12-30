# Final Security, Authorization, and Migration Readiness

**Generated:** 2026-12-27  
**Branch:** `functional-review`  
**HEAD tested:** `785f6f21ef931e297684e869d391d2f80d36e3fc`  
**Decision:** **NO-GO**

## Executive decision

Do not approve production rollout. Staff MFA is required by the security
requirements but is not implemented. Two assertions in the connected
authentication integration suite also fail, finance-wide audit visibility
still needs business-owner approval, and no data-bearing backup/restore or
live account reconciliation was performed.

No production or shared-QA database was accessed, no live staff permissions
were changed, and no deployment or commit was made. Tests used synthetic data
in disposable local MySQL 8 containers.

## Security findings

| # | Severity | File | Lines | Finding | Confidence |
|---|----------|------|-------|---------|------------|
| 1 | 🟠 HIGH | [AdminAuthService.java](../../bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/auth/service/AdminAuthService.java) | 48-76 | Staff login verifies a password and issues a bearer JWT without a second factor. MFA requirements explicitly call for MFA on interactive staff identities. | 9/10 |
| 2 | 🟡 MEDIUM | [StaffRoleTemplate.java](../../bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/auth/permission/StaffRoleTemplate.java) | 27-36 | `FINANCE_MANAGER` inherits broad `ADMIN_AUDIT_VIEW`, not a finance-scoped audit permission. Its cross-domain visibility requires approved business justification. | 8/10 |
| 3 | ⚪ LOW | [authentication-review.md](./authentication-review.md) | 32-35 | An established STOMP connection is not actively closed on expiry or token-version change. Protected outbound messages are rechecked and dropped after revocation; no post-revocation data disclosure was demonstrated. | 9/10 |

No confirmed SQL injection, XSS, or direct-ledger authorization bypass was
identified in the reviewed scope. This is not a substitute for deployment
configuration review or an independent penetration test.

## Endpoint and role inventory

The method-level [endpoint-to-permission inventory](./authorization-endpoint-inventory-2026-12-26.md)
covers 248 administrative controller methods across 32 controllers, plus
WebSocket subscriptions, scheduled/background entry points, the
performance-test-only route, and explicit exclusions. It is a source inventory,
not proof that every endpoint has a runtime negative test.

The eight protected standard roles remain:

| Role | Reviewed intended scope |
|---|---|
| `SYSTEM_ADMIN` | Staff/role administration, audit, player-app, scheduler and selected account operations; not financial transaction approvals |
| `FINANCE_MANAGER` | Independent financial and claim approvals, financial policy controls, ledger backfill approval and audit-history access |
| `FINANCE_OFFICER` | Deposit review/verification and preparation, withdrawal preparation, ledger view and backfill preparation/execution |
| `CUSTOMER_SUPPORT` | Player/session/ticket review, support responses and resolution, limited claim/verification and reward-grant viewing |
| `PAYMENT_GATEWAY_OPERATOR` | Provider, receiving-account, device, payment-exception and reconciliation operations |
| `GAME_OPERATOR` | Game rooms, sessions, policies, ticket lookup and claim review |
| `AUDITOR` | Read-only financial, gateway, report and audit access |
| `COMMUNICATIONS_MANAGER` | Notification templates, rules, broadcasts, retries and related reporting |

Role-derived permission union, active-role boundaries, token-version
invalidation, sensitive assignment approval and transaction-level separation
were reviewed. `user_roles` remains player-only; staff access is derived from
active `user_staff_roles`. Retired direct ledger authorization is not an
effective-permission source.

The broad audit permission for `FINANCE_MANAGER` is confirmed in the role
template, but whether it is an approved business need is unresolved. Do not
silently replace it or grant a finance-scoped permission without the required
owner decision.

## Account mapping review

The migration rule was reviewed against V156: only the exact, eligible
designated legacy administrator may map to `SYSTEM_ADMIN`; unambiguous
SUPPORT-only staff may map to `CUSTOMER_SUPPORT`. Conflicting, ambiguous, and
other legacy administrator identities remain held for review rather than being
promoted automatically.

No live account population was queried. The designated account mapping and
eligible former SUPPORT account population therefore remain **unverified**;
no actual per-account migration report can be produced from this environment.
The migration rehearsal used synthetic identities only.

## Flyway and backup/restore evidence

The final `StaffRbacMigrationIntegrationTest` run used a fresh disposable local
MySQL 8 container, the restricted `bingo_qa_maven_runner` account, and the
guarded `bingo_qa_maven_test` schema. The test validated and applied all 169
migrations through V169 and passed its fresh initialization, legacy upgrade,
partial-DDL recovery, reconciliation, and login assertions.

**Command:** `mvn -f bingo-backend/pom.xml -Dtest=StaffRbacMigrationIntegrationTest test`  
**Result:** exit code 0; 1 test, 1 passed, 0 failed, 0 skipped; 995.2 seconds.

The rehearsal verifies V167 direct-ledger retirement, V168 structured
assignment reasons while retaining historical free-text evidence, and V169
delegation migration. The test fixture was corrected to expect the intended
V165 behavior: when the historical permission set does not authorize the
expanded `FINANCE_OFFICER` template, the migration preserves safe roles and
leaves the finance role pending explicit review rather than silently granting
new permissions.

A separate schema-level MySQL dump/drop/restore completed successfully on a
disposable database. Before/after counts matched: 169 Flyway history rows, 0
users, 138 staff-role permission rows, and 0 V162 migration-evidence rows; the
restricted runner account could read the restored schema. This verifies the
schema restore path, **not restoration of historical staff evidence**. A
data-bearing restore comparison could not be captured after the migration test
because that test intentionally cleans its schema before exit. Historical
evidence preservation was checked within the migration rehearsal, but
data-bearing backup/restore remains an acceptance gap.

The integration server enabled `log_bin_trust_function_creators=1` only inside
the disposable MySQL container so migrations could create functions without
granting `SUPER` to the restricted runner. All containers and temporary
credentials were removed after each run.

## Automated test results

| Suite | Result | Evidence |
|---|---|---|
| Focused RBAC/auth/JWT/reason/WebSocket unit tests (15 classes) | **PASS** | 69 run, 69 passed, 0 failed, 0 skipped; Maven exit 0 |
| `StaffRbacMigrationIntegrationTest` | **PASS** | 1 run, 1 passed, 0 failed, 0 skipped; Maven exit 0 |
| `FinancialLedgerBackfillParityIntegrationTest` | **PASS** | 6 passed in the connected run and 6 passed in a separate restore rehearsal |
| `AuthenticatedStompIntegrationTest` | **PASS** | 4 run, 4 passed; logout, replacement, expiry, and draw-sequence behavior |
| `AuthSecurityIntegrationTest` | **FAIL** | 30 run, 28 passed, 2 failed, 0 skipped; Maven exit 1 |
| Admin staff-role and login UI tests (prior workflow run) | **PASS** | 15 passed |

Across the final selected backend test commands, including the repeated
financial class, 116 test executions resulted in 114 passes, 2 failures and 0
skips. The failures are:

- `adminDashboardCountsOnlyActivePlayers` — the response did not contain the
  expected `$.activePlayers` JSON path.
- `actuatorHealthShowsComponentStatusesWithoutSensitiveDetails` — the response
  did not contain the expected `$.status` JSON path.

Both assertions received HTTP 200 before the JSON-path assertion failed. Their
root cause was not established and no production code was changed to mask or
waive them. The connected auth suite is therefore **FAIL**, despite the
successful negative authorization, WebSocket, and financial separation tests.

Earlier migration rehearsal attempts exposed three stale fixture expectations;
those test assertions were corrected and the final migration run passed.
Separate environment attempts stopped at the guarded port check or failed
Flyway function creation because of the disposable server setting; neither
required elevated privileges for the application test account.

## Remaining acceptance gaps

- Implement and independently validate staff MFA using an approved protocol,
  enrollment, recovery, step-up, localization and token-revocation design.
- Resolve whether finance needs broad `ADMIN_AUDIT_VIEW` or a finance-scoped
  audit permission; record the business-owner decision.
- Resolve the required immediate WebSocket revocation policy. Current outbound
  checks suppress protected messages, but do not actively close idle sockets.
- Investigate and fix the two failing `AuthSecurityIntegrationTest`
  response-shape assertions, then rerun the suite with exit code 0.
- Rehearse backup/restore with representative synthetic historical staff,
  role-request and immutable migration-evidence records.
- Produce an authorized, sanitized live account mapping report; reconcile
  V153.1/V158 review items with the business owner before rollout.
- Run the dedicated deployment-admin bootstrap integration test and review
  effective production CSP/CORS/TLS settings, secret handling and dependency
  advisories.
- Complete runtime negative authorization coverage for the full endpoint
  inventory and obtain an independent security assessment after remediation.

## Final component decision

**Security, authorization and migration readiness: NO-GO.** The current RBAC
design and tested financial separation mechanisms are substantially in place,
and the complete 169-migration chain passed on synthetic isolated MySQL. The
missing staff MFA, unresolved audit-scope approval, two failing auth-suite
assertions, and incomplete data-bearing/live-account evidence prevent
production approval.
