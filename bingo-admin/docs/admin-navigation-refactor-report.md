# Admin Navigation Refactor Report

## Summary

Reorganized the Admin sidebar into task-oriented groups and made visible navigation role-aware. Route authorization and backend behavior were not changed. Contextual pages now resolve to one navigation owner, with route-specific titles and breadcrumbs.

## Navigation: before and after

| Before | Updated | Main changes |
|---|---|---|
| Overview: Dashboard | Dashboard (standalone) | Kept as the top-level landing link. |
| Operations: Sessions, Rooms, Community | Game Operations: Sessions, Rooms, Session ticket lookup, Claims, Scheduled start policy, Private game policy, Game draw settings | Centralized game workflows and policies; moved Community to Players & Support. |
| Reviews: Deposits, Claims, Support tickets | Players & Support: Players, Player verification, Support tickets, Community, Promotional rewards | Combined player-facing support work; moved Deposits to Finance. |
| Accounts: Players, Player verification | Players & Support | Removed the separate Accounts group. |
| Finance: Promotional rewards, grant history, transfer/deposit policies, transfers, withdrawals, ledger, prize-credit control | Finance: Deposits, Withdrawals, Wallet transfers, Financial ledger, Deposit policy, Prize credit control | Moved promotional rewards to Players & Support and grouped finance operations and controls together. |
| Payment Gateways: existing gateway sections | Payment Gateways: Overview, Payment Providers, Receiving Accounts, Gateway Devices, Received Payments, Unmatched Payments, Verification Exceptions, Reconciliation, Settings | Added provider and receiving-account destinations as first-class entries. |
| Reports: Catalog, saved, scheduled, history | Reports & Analytics: same destinations | Clarified the group purpose; role-filtered administrative reports. |
| Notifications: overview and notification tools | Notifications: overview, history, failed deliveries, broadcasts, templates, rules, reminders, settings | Kept the workflow together and made every entry ADMIN-only in navigation. |
| Administration: admin users, player app, game policies, scheduled processes, audit logs | Administration: admin users, player app, scheduled processes, audit logs | Moved game policies to Game Operations. |

## Role visibility

| Navigation area | ADMIN | SUPPORT |
|---|---|---|
| Dashboard | Dashboard | Dashboard |
| Game Operations | All entries | Sessions, Session ticket lookup, Claims |
| Players & Support | All entries | All entries; Promotional rewards opens grant history directly |
| Finance | All entries | Deposits, Withdrawals, Wallet transfers |
| Payment Gateways | All entries | Hidden |
| Notifications | All entries | Hidden |
| Reports & Analytics | Catalog and administrative reports | Report Catalog |
| Administration | All entries | Hidden |

Navigation visibility is not authorization: existing route guards remain responsible for access control. The change did not weaken or modify those guards.

## Interaction behavior

- Route metadata gives each contextual screen one active navigation owner and supplies its page title and breadcrumb parent.
- Page search includes visible items and business keywords; SUPPORT search results are limited to SUPPORT-visible destinations.
- Query parameters are preserved for the same route and allowlisted contexts; gateway filters are not copied when switching gateway sections.
- English, Amharic, and Tigrinya navigation labels are maintained, including translated gateway-group titles.

## Browser screenshots

The images show the navigation panel only. They are also retained as Playwright test attachments.

### ADMIN, expanded

![ADMIN expanded navigation](./admin-navigation-screenshots/admin-expanded.png)

### SUPPORT, expanded

![SUPPORT expanded navigation](./admin-navigation-screenshots/support-expanded.png)

### ADMIN, collapsed desktop

![ADMIN collapsed navigation](./admin-navigation-screenshots/admin-collapsed.png)

### ADMIN, mobile drawer

![ADMIN mobile navigation](./admin-navigation-screenshots/admin-mobile.png)

## Validation

| Check | Result |
|---|---|
| Focused navigation unit tests | 22 passed |
| Full Admin unit suite | 73 files, 476 tests passed |
| Admin lint | Passed |
| TypeScript and production build | Passed |
| Navigation browser checks: role screenshots, route search, filter isolation, responsive behavior | 4 passed |

The complete `payment-gateways-sidebar.spec.ts` run reported 5 passed and 1 timeout. The unrelated device-registration workflow could not find its receiving-account selector because its mocked account was unavailable to the form; the test stopped before exercising navigation. The bundle build also emits Vite's advisory about a generated chunk exceeding 500 kB.
