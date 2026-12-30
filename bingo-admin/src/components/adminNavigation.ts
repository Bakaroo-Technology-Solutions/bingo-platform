export type NavIconName =
  | "dashboard"
  | "sessions"
  | "rooms"
  | "community"
  | "deposits"
  | "claims"
  | "support"
  | "players"
  | "verification"
  | "wallet"
  | "transfers"
  | "analytics"
  | "providers"
  | "accounts"
  | "devices"
  | "payments"
  | "unmatched"
  | "reconciliation"
  | "settings"
  | "adminUsers"
  | "staffRoles"
  | "audit"
  | "collapse"
  | "expand"
  | "close";

export interface AdminNavigationGroup {
  id: string;
  title: string;
  order: number;
  standalone?: boolean;
}

export interface AdminNavigationItem {
  id: string;
  groupId: string;
  order: number;
  label: string;
  to: string;
  icon: NavIconName;
  requiredPermissions?: readonly string[];
  searchKeywords: readonly string[];
}

export interface AdminRouteMetadata {
  match: RegExp;
  title: string;
  navigationId?: string;
  parentNavigationId?: string;
}

export const adminNavigationGroups: readonly AdminNavigationGroup[] = [
  { id: "overview", title: "nav.overview", order: 0, standalone: true },
  { id: "gameOperations", title: "nav.gameOperations", order: 1 },
  { id: "playersSupport", title: "nav.playersSupport", order: 2 },
  { id: "finance", title: "nav.finance", order: 3 },
  { id: "paymentGateways", title: "nav.paymentGateways", order: 4 },
  { id: "notifications", title: "nav.notifications", order: 5 },
  { id: "reports", title: "nav.reports", order: 6 },
  { id: "administration", title: "nav.administration", order: 7 },
];

export const adminNavigationItems: readonly AdminNavigationItem[] = [
  { id: "dashboard", groupId: "overview", order: 0, label: "nav.dashboard", to: "/dashboard", icon: "dashboard", requiredPermissions: ["DASHBOARD_VIEW"], searchKeywords: ["home", "overview"] },

  { id: "sessions", groupId: "gameOperations", order: 0, label: "nav.sessions", to: "/sessions", icon: "sessions", requiredPermissions: ["GAME_SESSION_VIEW", "GAME_SESSION_CREATE"], searchKeywords: ["games", "draws"] },
  { id: "rooms", groupId: "gameOperations", order: 1, label: "nav.rooms", to: "/rooms", icon: "rooms", requiredPermissions: ["GAME_ROOM_MANAGE"], searchKeywords: ["bingo rooms"] },
  { id: "sessionTickets", groupId: "gameOperations", order: 2, label: "nav.sessionTickets", to: "/session-tickets", icon: "sessions", requiredPermissions: ["GAME_TICKET_VIEW"], searchKeywords: ["tickets", "ticket lookup", "purchased tickets"] },
  { id: "claims", groupId: "gameOperations", order: 3, label: "nav.claims", to: "/claims", icon: "claims", requiredPermissions: ["GAME_CLAIM_REVIEW"], searchKeywords: ["claim", "win claims", "prize claims"] },
  { id: "scheduledStartPolicy", groupId: "gameOperations", order: 4, label: "nav.scheduledStartPolicy", to: "/game-policy/scheduled-start", icon: "sessions", requiredPermissions: ["GAME_POLICY_MANAGE"], searchKeywords: ["scheduled start", "session start policy"] },
  { id: "privateGamePolicy", groupId: "gameOperations", order: 5, label: "nav.privateGamePolicy", to: "/game-policy/private-games", icon: "sessions", requiredPermissions: ["GAME_POLICY_MANAGE"], searchKeywords: ["private games", "game access"] },
  { id: "gameDrawSettings", groupId: "gameOperations", order: 6, label: "nav.gameDrawSettings", to: "/game-policy/draw", icon: "sessions", requiredPermissions: ["GAME_POLICY_MANAGE"], searchKeywords: ["draw settings", "game draw"] },

  { id: "players", groupId: "playersSupport", order: 0, label: "nav.players", to: "/players", icon: "players", requiredPermissions: ["PLAYER_VIEW"], searchKeywords: ["player details", "accounts"] },
  { id: "playerVerification", groupId: "playersSupport", order: 1, label: "nav.verification", to: "/player-verifications", icon: "verification", requiredPermissions: ["PLAYER_VERIFY"], searchKeywords: ["verification", "identity", "kyc"] },
  { id: "supportTickets", groupId: "playersSupport", order: 2, label: "nav.support", to: "/support/tickets", icon: "support", requiredPermissions: ["SUPPORT_TICKET_VIEW"], searchKeywords: ["support", "tickets", "help desk"] },
  { id: "community", groupId: "playersSupport", order: 3, label: "nav.community", to: "/community", icon: "community", requiredPermissions: ["PLAYER_COMMUNITY_MODERATE"], searchKeywords: ["player community"] },
  { id: "promotionalRewards", groupId: "playersSupport", order: 4, label: "nav.signupReward", to: "/wallet/promotional-reward", icon: "wallet", requiredPermissions: ["REWARD_CAMPAIGN_MANAGE", "REWARD_GRANT_VIEW"], searchKeywords: ["promotional rewards", "promotions", "campaigns", "grants", "grant history", "signup rewards"] },

  { id: "deposits", groupId: "finance", order: 0, label: "nav.deposits", to: "/deposits", icon: "deposits", requiredPermissions: ["FINANCE_DEPOSIT_VIEW"], searchKeywords: ["deposit", "payment review"] },
  { id: "withdrawals", groupId: "finance", order: 1, label: "nav.withdrawals", to: "/wallet/withdrawals", icon: "wallet", requiredPermissions: ["FINANCE_WITHDRAWAL_VIEW"], searchKeywords: ["withdrawal", "withdrawal requests", "withdrawal policy"] },
  { id: "walletTransfers", groupId: "finance", order: 2, label: "nav.walletTransfers", to: "/wallet/transfers", icon: "transfers", requiredPermissions: ["FINANCE_TRANSFER_VIEW"], searchKeywords: ["transfer", "wallet transfers", "transfer history", "transfer policy"] },
  { id: "walletTransferPolicy", groupId: "finance", order: 3, label: "nav.transferPolicy", to: "/wallet/transfer-policy", icon: "settings", requiredPermissions: ["FINANCE_TRANSFER_POLICY_MANAGE"], searchKeywords: ["transfer policy", "wallet transfer limits"] },
  { id: "financialLedger", groupId: "finance", order: 4, label: "nav.financeLedger", to: "/finance/ledger", icon: "audit", requiredPermissions: ["FINANCE_LEDGER_VIEW"], searchKeywords: ["ledger", "financial ledger"] },
  { id: "depositPolicy", groupId: "finance", order: 5, label: "nav.depositPolicy", to: "/wallet/deposit-policy", icon: "wallet", requiredPermissions: ["FINANCE_DEPOSIT_POLICY_MANAGE"], searchKeywords: ["deposit policy", "deposit automation"] },
  { id: "withdrawalPolicy", groupId: "finance", order: 6, label: "nav.withdrawalPolicy", to: "/wallet/withdrawal-policy", icon: "wallet", requiredPermissions: ["FINANCE_WITHDRAWAL_POLICY_MANAGE"], searchKeywords: ["withdrawal policy", "withdrawal limits"] },
  { id: "prizeCreditControl", groupId: "finance", order: 7, label: "nav.prizeCreditControl", to: "/finance/prize-credit-control", icon: "wallet", requiredPermissions: ["FINANCE_PRIZE_CREDIT_CONTROL"], searchKeywords: ["prize credit", "claim approvals"] },

  { id: "gatewayOverview", groupId: "paymentGateways", order: 0, label: "nav.gatewayOverview", to: "/payment-gateways/overview", icon: "analytics", requiredPermissions: ["GATEWAY_PAYMENT_VIEW"], searchKeywords: ["payment gateways", "gateway overview"] },
  { id: "gatewayProviders", groupId: "paymentGateways", order: 1, label: "nav.paymentProviders", to: "/payment-gateways/providers", icon: "providers", requiredPermissions: ["GATEWAY_PROVIDER_VIEW"], searchKeywords: ["providers", "payment provider management", "Telebirr", "M-PESA", "CBE Birr"] },
  { id: "gatewayAccounts", groupId: "paymentGateways", order: 2, label: "nav.receivingAccounts", to: "/payment-gateways/receiving-accounts", icon: "accounts", requiredPermissions: ["GATEWAY_RECEIVING_ACCOUNT_VIEW", "GATEWAY_RECEIVING_ACCOUNT_MANAGE"], searchKeywords: ["receiving accounts", "bank accounts", "deposit accounts", "Telebirr"] },
  { id: "gatewayDevices", groupId: "paymentGateways", order: 3, label: "nav.gatewayDevices", to: "/payment-gateways/devices", icon: "devices", requiredPermissions: ["GATEWAY_DEVICE_VIEW", "GATEWAY_DEVICE_ENROLL"], searchKeywords: ["devices", "gateway devices", "register device"] },
  { id: "gatewayPayments", groupId: "paymentGateways", order: 4, label: "nav.receivedPayments", to: "/payment-gateways/payments", icon: "payments", requiredPermissions: ["GATEWAY_PAYMENT_VIEW"], searchKeywords: ["received payments", "payment events", "transactions"] },
  { id: "gatewayUnmatched", groupId: "paymentGateways", order: 5, label: "nav.unmatchedPayments", to: "/payment-gateways/unmatched", icon: "unmatched", requiredPermissions: ["GATEWAY_PAYMENT_VIEW"], searchKeywords: ["unmatched payments", "unmatched transactions"] },
  { id: "gatewayExceptions", groupId: "paymentGateways", order: 6, label: "nav.verificationExceptions", to: "/payment-gateways/exceptions", icon: "verification", requiredPermissions: ["GATEWAY_EXCEPTION_REVIEW"], searchKeywords: ["verification exceptions", "payment exceptions"] },
  { id: "gatewayReconciliation", groupId: "paymentGateways", order: 7, label: "nav.reconciliation", to: "/payment-gateways/reconciliation", icon: "reconciliation", requiredPermissions: ["GATEWAY_RECONCILIATION_VIEW"], searchKeywords: ["reconciliation", "payment reconciliation"] },
  { id: "gatewaySettings", groupId: "paymentGateways", order: 8, label: "nav.gatewaySettings", to: "/payment-gateways/settings", icon: "settings", requiredPermissions: ["GATEWAY_PROVIDER_VIEW"], searchKeywords: ["gateway settings", "configuration"] },

  { id: "notificationOverview", groupId: "notifications", order: 0, label: "nav.notificationOverview", to: "/notifications", icon: "analytics", requiredPermissions: ["NOTIFICATION_VIEW"], searchKeywords: ["notification overview"] },
  { id: "notificationHistory", groupId: "notifications", order: 1, label: "nav.notificationHistory", to: "/notifications/history", icon: "audit", requiredPermissions: ["NOTIFICATION_VIEW"], searchKeywords: ["notification history"] },
  { id: "notificationFailed", groupId: "notifications", order: 2, label: "nav.failedDeliveries", to: "/notifications/failed", icon: "unmatched", requiredPermissions: ["NOTIFICATION_VIEW"], searchKeywords: ["failed deliveries", "failed notifications"] },
  { id: "notificationBroadcasts", groupId: "notifications", order: 3, label: "nav.broadcasts", to: "/notifications/broadcasts", icon: "support", requiredPermissions: ["NOTIFICATION_BROADCAST_MANAGE", "ADMIN_PLAYER_APP_MANAGE"], searchKeywords: ["broadcasts", "announcements"] },
  { id: "notificationTemplates", groupId: "notifications", order: 4, label: "nav.templates", to: "/notifications/templates", icon: "audit", requiredPermissions: ["NOTIFICATION_TEMPLATE_MANAGE"], searchKeywords: ["templates"] },
  { id: "notificationRules", groupId: "notifications", order: 5, label: "nav.notificationRules", to: "/notifications/rules", icon: "settings", requiredPermissions: ["NOTIFICATION_RULE_MANAGE"], searchKeywords: ["notification rules"] },
  { id: "notificationReminders", groupId: "notifications", order: 6, label: "nav.gameReminders", to: "/notifications/reminders", icon: "sessions", requiredPermissions: ["NOTIFICATION_RULE_MANAGE"], searchKeywords: ["game reminders"] },
  { id: "notificationSettings", groupId: "notifications", order: 7, label: "nav.notificationSettings", to: "/notifications/settings", icon: "settings", requiredPermissions: ["NOTIFICATION_RULE_MANAGE"], searchKeywords: ["notification settings"] },

  { id: "reportCatalog", groupId: "reports", order: 0, label: "nav.reportCatalog", to: "/reports", icon: "analytics", requiredPermissions: ["REPORT_VIEW"], searchKeywords: ["reports", "report catalog", "analytics"] },
  { id: "savedReports", groupId: "reports", order: 1, label: "nav.savedReports", to: "/reports/saved", icon: "audit", requiredPermissions: ["REPORT_SCHEDULE_MANAGE"], searchKeywords: ["saved reports", "report configurations"] },
  { id: "scheduledReports", groupId: "reports", order: 2, label: "nav.scheduledReports", to: "/reports/scheduled", icon: "sessions", requiredPermissions: ["REPORT_SCHEDULE_MANAGE"], searchKeywords: ["scheduled reports", "report schedules"] },
  { id: "reportHistory", groupId: "reports", order: 3, label: "nav.executionHistory", to: "/reports/history", icon: "audit", requiredPermissions: ["REPORT_VIEW"], searchKeywords: ["execution history", "report history", "schedule history"] },

  { id: "adminUsers", groupId: "administration", order: 0, label: "nav.adminUsers", to: "/admin-users", icon: "adminUsers", requiredPermissions: ["ADMIN_USER_VIEW", "ADMIN_USER_CREATE"], searchKeywords: ["admin users", "administrators"] },
  { id: "staffRoles", groupId: "administration", order: 1, label: "nav.staffRoles", to: "/staff-roles", icon: "staffRoles", requiredPermissions: ["ADMIN_ROLE_VIEW"], searchKeywords: ["staff roles", "permissions", "role management"] },
  { id: "staffRoleAccessRequests", groupId: "administration", order: 2, label: "nav.staffRoleAccessRequests", to: "/staff-role-access-requests", icon: "staffRoles", requiredPermissions: ["ADMIN_ROLE_ASSIGN"], searchKeywords: ["role access requests", "role approvals", "sensitive access", "role assignment approval"] },
  { id: "playerApp", groupId: "administration", order: 3, label: "nav.playerApp", to: "/player-app", icon: "adminUsers", requiredPermissions: ["ADMIN_PLAYER_APP_MANAGE"], searchKeywords: ["player app", "app information", "carousel slides", "messages and announcements"] },
  { id: "playerApk", groupId: "administration", order: 4, label: "nav.playerApk", to: "/player-app/apk", icon: "adminUsers", requiredPermissions: ["ADMIN_APK_MANAGE"], searchKeywords: ["android apk", "player app release"] },
  { id: "scheduledProcesses", groupId: "administration", order: 5, label: "nav.scheduledProcesses", to: "/scheduled-processes", icon: "sessions", requiredPermissions: ["ADMIN_SCHEDULER_MANAGE"], searchKeywords: ["scheduled processes", "jobs"] },
  { id: "auditLogs", groupId: "administration", order: 6, label: "nav.audit", to: "/audit-logs", icon: "audit", requiredPermissions: ["ADMIN_AUDIT_VIEW"], searchKeywords: ["audit logs", "audit trail"] },
];

export interface VisibleNavigationGroup extends AdminNavigationGroup {
  items: Array<AdminNavigationItem & { to: string }>;
}

export function getNavigationTarget(
  item: AdminNavigationItem,
  permissions: readonly string[] = [],
): string {
  if (item.id === "adminUsers" && !permissions.includes("ADMIN_USER_VIEW")) return "/admin-users/new";
  if (item.id === "sessions" && !permissions.includes("GAME_SESSION_VIEW")) return "/sessions/new";
  if (item.id === "gatewayAccounts" && !permissions.includes("GATEWAY_RECEIVING_ACCOUNT_VIEW")) {
    return "/payment-gateways/receiving-accounts/new";
  }
  if (item.id === "gatewayDevices" && !permissions.includes("GATEWAY_DEVICE_VIEW")) {
    return "/payment-gateways/devices/new";
  }
  if (
    item.id === "promotionalRewards" &&
    !permissions.includes("REWARD_CAMPAIGN_MANAGE")
  ) {
    return "/wallet/promotional-reward/grants";
  }
  return item.to;
}

export function isNavigationItemVisible(
  item: AdminNavigationItem,
  permissions: readonly string[] = [],
): boolean {
  return item.requiredPermissions?.some((permission) => permissions.includes(permission)) ?? false;
}

export function getVisibleNavigationGroups(
  permissions: readonly string[] = [],
): VisibleNavigationGroup[] {
  return adminNavigationGroups
    .map((group) => ({
      ...group,
      items: adminNavigationItems
        .filter((item) => item.groupId === group.id && isNavigationItemVisible(item, permissions))
        .sort((left, right) => left.order - right.order)
        .map((item) => ({ ...item, to: getNavigationTarget(item, permissions) })),
    }))
    .filter((group) => group.items.length > 0)
    .sort((left, right) => left.order - right.order);
}

const contextualRoutes: AdminRouteMetadata[] = [
  { match: /^\/payment-gateways\/devices\/new$/, title: "Register Gateway Device", navigationId: "gatewayDevices", parentNavigationId: "gatewayDevices" },
  { match: /^\/payment-gateways\/devices\/[^/]+$/, title: "Gateway Device Details", navigationId: "gatewayDevices", parentNavigationId: "gatewayDevices" },
  { match: /^\/payment-gateways\/providers\/[^/]+$/, title: "Payment Provider Details", navigationId: "gatewayProviders", parentNavigationId: "gatewayProviders" },
  { match: /^\/payment-gateways\/receiving-accounts\/new$/, title: "Add Receiving Account", navigationId: "gatewayAccounts", parentNavigationId: "gatewayAccounts" },
  { match: /^\/payment-gateways\/receiving-accounts\/[^/]+$/, title: "Receiving Account Details", navigationId: "gatewayAccounts", parentNavigationId: "gatewayAccounts" },

  { match: /^\/sessions\/new$/, title: "Create session", navigationId: "sessions", parentNavigationId: "sessions" },
  { match: /^\/sessions\/[^/]+\/edit$/, title: "Edit session", navigationId: "sessions", parentNavigationId: "sessions" },
  { match: /^\/sessions\/[^/]+$/, title: "Session details", navigationId: "sessions", parentNavigationId: "sessions" },
  { match: /^\/rooms\/new$/, title: "Create room", navigationId: "rooms", parentNavigationId: "rooms" },
  { match: /^\/rooms\/[^/]+\/edit$/, title: "Edit room", navigationId: "rooms", parentNavigationId: "rooms" },
  { match: /^\/rooms\/[^/]+$/, title: "Room details", navigationId: "rooms", parentNavigationId: "rooms" },
  { match: /^\/players\/[^/]+$/, title: "Player details", navigationId: "players", parentNavigationId: "players" },
  { match: /^\/support\/tickets\/[^/]+$/, title: "Ticket details", navigationId: "supportTickets", parentNavigationId: "supportTickets" },
  { match: /^\/deposits\/[^/]+$/, title: "Deposit details", navigationId: "deposits", parentNavigationId: "deposits" },
  { match: /^\/claims\/[^/]+$/, title: "Review claim", navigationId: "claims", parentNavigationId: "claims" },
  { match: /^\/wallet\/promotional-reward\/new$/, title: "Add promotional campaign", navigationId: "promotionalRewards", parentNavigationId: "promotionalRewards" },
  { match: /^\/wallet\/promotional-reward\/grants$/, title: "nav.signupRewardGrants", navigationId: "promotionalRewards", parentNavigationId: "promotionalRewards" },
  { match: /^\/wallet\/promotional-reward-grants$/, title: "nav.signupRewardGrants", navigationId: "promotionalRewards", parentNavigationId: "promotionalRewards" },
  { match: /^\/wallet\/withdrawal-policy$/, title: "nav.withdrawalPolicy", navigationId: "withdrawalPolicy" },
  { match: /^\/wallet\/transfer-policy\/new$/, title: "Add transfer policy", navigationId: "walletTransferPolicy", parentNavigationId: "walletTransferPolicy" },
  { match: /^\/wallet\/transfer-policy$/, title: "nav.transferPolicy", navigationId: "walletTransferPolicy" },
  { match: /^\/wallet\/transfers\/[^/]+$/, title: "Transfer detail", navigationId: "walletTransfers", parentNavigationId: "walletTransfers" },
  { match: /^\/wallet\/withdrawals\/[^/]+$/, title: "Withdrawal details", navigationId: "withdrawals", parentNavigationId: "withdrawals" },

  { match: /^\/admin-users\/new$/, title: "Create admin user", navigationId: "adminUsers", parentNavigationId: "adminUsers" },
  { match: /^\/admin-users\/[^/]+\/edit$/, title: "Edit admin user", navigationId: "adminUsers", parentNavigationId: "adminUsers" },
  { match: /^\/admin-users\/[^/]+$/, title: "Admin user details", navigationId: "adminUsers", parentNavigationId: "adminUsers" },
  { match: /^\/staff-roles$/, title: "nav.staffRoles", navigationId: "staffRoles" },
  { match: /^\/player-app\/information$/, title: "App information", navigationId: "playerApp", parentNavigationId: "playerApp" },
  { match: /^\/player-app\/carousel$/, title: "Carousel slides", navigationId: "playerApp", parentNavigationId: "playerApp" },
  { match: /^\/player-app\/messages$/, title: "Messages and announcements", navigationId: "playerApp", parentNavigationId: "playerApp" },
  { match: /^\/player-app\/apk$/, title: "Android APK", navigationId: "playerApp", parentNavigationId: "playerApp" },

  { match: /^\/reports\/saved$/, title: "nav.savedReports", navigationId: "savedReports", parentNavigationId: "reportCatalog" },
  { match: /^\/reports\/scheduled$/, title: "nav.scheduledReports", navigationId: "scheduledReports", parentNavigationId: "reportCatalog" },
  { match: /^\/reports\/history$/, title: "nav.executionHistory", navigationId: "reportHistory", parentNavigationId: "reportCatalog" },
  { match: /^\/change-password$/, title: "menu.changePassword" },
  { match: /^\/profile$/, title: "profile.title" },
  { match: /^\/community$/, title: "nav.community", navigationId: "community" },
  { match: /^\/game-policy\/scheduled-start$/, title: "nav.scheduledStartPolicy", navigationId: "scheduledStartPolicy" },
  { match: /^\/game-policy\/private-games$/, title: "nav.privateGamePolicy", navigationId: "privateGamePolicy" },
  { match: /^\/game-policy\/draw$/, title: "nav.gameDrawSettings", navigationId: "gameDrawSettings" },
  { match: /^\/player-verifications$/, title: "nav.verification", navigationId: "playerVerification" },
  { match: /^\/wallet\/deposit-policy$/, title: "nav.depositPolicy", navigationId: "depositPolicy" },
  { match: /^\/finance\/ledger$/, title: "nav.financeLedger", navigationId: "financialLedger" },
  { match: /^\/finance\/prize-credit-control$/, title: "nav.prizeCreditControl", navigationId: "prizeCreditControl" },
  { match: /^\/scheduled-processes$/, title: "nav.scheduledProcesses", navigationId: "scheduledProcesses" },
  { match: /^\/audit-logs$/, title: "nav.audit", navigationId: "auditLogs" },
];

function escapeRegExp(value: string) {
  return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

const navigationRoutes: AdminRouteMetadata[] = adminNavigationItems.map((item) => ({
  match: new RegExp(`^${escapeRegExp(item.to)}/?$`),
  title: item.label,
  navigationId: item.id,
}));

const notificationRoutes: AdminRouteMetadata[] = [
  { match: /^\/notifications\/history$/, title: "nav.notificationHistory", navigationId: "notificationHistory" },
  { match: /^\/notifications\/failed$/, title: "nav.failedDeliveries", navigationId: "notificationFailed" },
  { match: /^\/notifications\/broadcasts$/, title: "nav.broadcasts", navigationId: "notificationBroadcasts" },
  { match: /^\/notifications\/templates$/, title: "nav.templates", navigationId: "notificationTemplates" },
  { match: /^\/notifications\/rules$/, title: "nav.notificationRules", navigationId: "notificationRules" },
  { match: /^\/notifications\/reminders$/, title: "nav.gameReminders", navigationId: "notificationReminders" },
  { match: /^\/notifications\/settings$/, title: "nav.notificationSettings", navigationId: "notificationSettings" },
];

export const adminRouteMetadata: readonly AdminRouteMetadata[] = [
  { match: /^\/dashboard$/, title: "nav.dashboard", navigationId: "dashboard" },
  ...contextualRoutes,
  ...notificationRoutes,
  ...navigationRoutes.filter((route) => route.navigationId !== "dashboard"),
];

export function getAdminRouteMetadata(pathname: string): AdminRouteMetadata | undefined {
  return adminRouteMetadata.find((route) => route.match.test(pathname));
}

export function getNavigationItem(id: string | undefined): AdminNavigationItem | undefined {
  return adminNavigationItems.find((item) => item.id === id);
}

const parentQueryKeys: Record<string, readonly string[]> = {
  "/players": ["query", "search", "status", "page", "size", "sort", "direction"],
  "/sessions": ["query", "search", "status", "page", "size", "sort", "direction"],
  "/rooms": ["query", "search", "status", "page", "size", "sort", "direction"],
  "/deposits": ["query", "search", "status", "page", "size", "sort", "direction"],
  "/claims": ["query", "search", "status", "page", "size", "sort", "direction"],
  "/support/tickets": ["query", "search", "status", "page", "size", "sort", "direction"],
  "/wallet/transfers": ["query", "search", "status", "page", "size", "sort", "direction"],
  "/wallet/withdrawals": ["query", "search", "status", "page", "size", "sort", "direction"],
  "/payment-gateways/devices": ["query", "search", "status", "page", "size", "sort", "direction"],
  "/payment-gateways/providers": ["query", "search", "status", "page", "size", "sort", "direction"],
  "/payment-gateways/receiving-accounts": ["query", "search", "status", "page", "size", "sort", "direction"],
  "/reports": ["report", "from", "to", "fromDate", "toDate", "dateField", "timezone", "calendar", "run"],
};

function copyAllowedParameters(search: string, allowedKeys: readonly string[], includeReportFilters = false): string {
  const source = new URLSearchParams(search);
  const retained = new URLSearchParams();
  for (const [key, value] of source) {
    if (allowedKeys.includes(key) || (includeReportFilters && key.startsWith("f_"))) {
      retained.append(key, value);
    }
  }
  const serialized = retained.toString();
  return serialized ? `?${serialized}` : "";
}

function paymentGatewaySection(pathname: string): string | undefined {
  return /^\/payment-gateways\/([^/]+)/.exec(pathname)?.[1];
}

export function getNavigationHref(to: string, pathname: string, search: string): string {
  if (!search) {
    return to;
  }
  if (pathname === to) {
    return `${to}${search}`;
  }
  if (to === "/reports") {
    const reportSource = pathname.startsWith("/reports") || pathname === "/dashboard";
    return `${to}${copyAllowedParameters(search, parentQueryKeys[to], reportSource)}`;
  }
  if (to.startsWith("/payment-gateways/")) {
    if (paymentGatewaySection(pathname) === paymentGatewaySection(to)) {
      return `${to}${search}`;
    }
    return to;
  }
  if (pathname.startsWith(`${to}/`)) {
    const keys = parentQueryKeys[to];
    if (keys) {
      return `${to}${copyAllowedParameters(search, keys)}`;
    }
  }
  return to;
}

export function getNavigationSearchText(
  item: AdminNavigationItem,
  group: AdminNavigationGroup,
  translate: (key: string) => string,
): string {
  return [
    translate(item.label),
    translate(group.title),
    ...item.searchKeywords,
  ].join(" ").toLocaleLowerCase();
}
