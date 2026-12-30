import { describe, expect, it } from "vitest";
import {
  adminNavigationGroups,
  adminNavigationItems,
  getAdminRouteMetadata,
  getNavigationHref,
  getNavigationSearchText,
  getVisibleNavigationGroups,
} from "./adminNavigation";

const groupTitles = adminNavigationGroups.map((group) => group.title);

function visibleItems(permissions: readonly string[] = []) {
  return getVisibleNavigationGroups(permissions).flatMap((group) => group.items);
}

describe("admin navigation metadata", () => {
  it("defines the requested business-domain order and the Game Operations children", () => {
    expect(groupTitles).toEqual([
      "nav.overview",
      "nav.gameOperations",
      "nav.playersSupport",
      "nav.finance",
      "nav.paymentGateways",
      "nav.notifications",
      "nav.reports",
      "nav.administration",
    ]);

    expect(visibleItems([
      "GAME_SESSION_VIEW",
      "GAME_TICKET_VIEW",
      "GAME_ROOM_MANAGE",
      "GAME_CLAIM_REVIEW",
      "GAME_POLICY_MANAGE",
    ])
      .filter((item) => item.groupId === "gameOperations")
      .map((item) => item.id))
      .toEqual([
        "sessions",
        "rooms",
        "sessionTickets",
        "claims",
        "scheduledStartPolicy",
        "privateGamePolicy",
        "gameDrawSettings",
      ]);
  });

  it("uses explicit game and reporting permissions instead of role-only visibility", () => {
    const roleOnlyItems = visibleItems([]);
    expect(roleOnlyItems.some((item) => item.id === "sessions")).toBe(false);
    expect(roleOnlyItems.some((item) => item.id === "reportCatalog")).toBe(false);

    const permissionItems = visibleItems(["GAME_SESSION_VIEW", "REPORT_VIEW"]);
    expect(permissionItems.some((item) => item.id === "sessions")).toBe(true);
    expect(permissionItems.some((item) => item.id === "reportCatalog")).toBe(true);
    expect(permissionItems.some((item) => item.id === "sessionTickets")).toBe(false);
  });

  it("filters navigation and exposes routes only to permission holders", () => {
    const supportItems = visibleItems(["REWARD_GRANT_VIEW"]);
    const supportPromotions = supportItems.find((item) => item.id === "promotionalRewards");

    expect(supportItems.some((item) => item.id === "rooms")).toBe(false);
    expect(supportItems.some((item) => item.groupId === "notifications")).toBe(false);
    expect(supportItems.some((item) => item.groupId === "paymentGateways")).toBe(false);
    expect(supportPromotions?.to).toBe("/wallet/promotional-reward/grants");

    const rewardPermissions = ["REWARD_CAMPAIGN_MANAGE", "REWARD_GRANT_VIEW"];
    const adminItems = visibleItems(rewardPermissions);
    expect(adminItems.find((item) => item.id === "promotionalRewards")?.to)
      .toBe("/wallet/promotional-reward");

    const permissionItems = visibleItems(rewardPermissions);
    expect(permissionItems.find((item) => item.id === "promotionalRewards")?.to)
      .toBe("/wallet/promotional-reward");
    expect(permissionItems.some((item) => item.id === "rooms")).toBe(false);

    const financeOperatorItems = visibleItems(["FINANCE_DEPOSIT_VIEW"]);
    expect(financeOperatorItems.some((item) => item.id === "deposits")).toBe(true);
    expect(financeOperatorItems.some((item) => item.id === "withdrawals")).toBe(false);
    expect(financeOperatorItems.some((item) => item.id === "claims")).toBe(false);

    const policyOnlyItems = visibleItems([
      "FINANCE_WITHDRAWAL_POLICY_MANAGE",
      "FINANCE_TRANSFER_POLICY_MANAGE",
    ]);
    expect(policyOnlyItems.map((item) => item.id)).toEqual([
      "walletTransferPolicy",
      "withdrawalPolicy",
    ]);

    expect(visibleItems(["NOTIFICATION_BROADCAST_MANAGE"])
      .some((item) => item.id === "notificationBroadcasts")).toBe(true);
    expect(visibleItems(["ADMIN_USER_CREATE"]).find((item) => item.id === "adminUsers")?.to)
      .toBe("/admin-users/new");
    expect(visibleItems(["GAME_SESSION_CREATE"]).find((item) => item.id === "sessions")?.to)
      .toBe("/sessions/new");
    expect(visibleItems(["ADMIN_APK_MANAGE"]).find((item) => item.id === "playerApk")?.to)
      .toBe("/player-app/apk");
    expect(visibleItems(["GATEWAY_DEVICE_ENROLL"]).find((item) => item.id === "gatewayDevices")?.to)
      .toBe("/payment-gateways/devices/new");
    expect(visibleItems(["GATEWAY_RECEIVING_ACCOUNT_MANAGE"]).find((item) => item.id === "gatewayAccounts")?.to)
      .toBe("/payment-gateways/receiving-accounts/new");
    expect(visibleItems([]).some((item) => item.id === "staffRoles")).toBe(false);
    expect(visibleItems(["ADMIN_ROLE_VIEW"]).some((item) => item.id === "staffRoles")).toBe(true);
    expect(visibleItems(["ADMIN_ROLE_ASSIGN"]).some((item) => item.id === "staffRoleAccessRequests")).toBe(true);
    expect(visibleItems(["ADMIN_ROLE_VIEW"]).some((item) => item.id === "staffRoleAccessRequests")).toBe(false);
  });

  it("maps nested pages to one active navigation owner", () => {
    expect(getAdminRouteMetadata("/notifications/failed")?.navigationId)
      .toBe("notificationFailed");
    expect(getAdminRouteMetadata("/notifications/failed")?.title)
      .toBe("nav.failedDeliveries");
    expect(getAdminRouteMetadata("/sessions/12/edit")?.navigationId).toBe("sessions");
    expect(getAdminRouteMetadata("/session-tickets")?.navigationId).toBe("sessionTickets");
    expect(getAdminRouteMetadata("/wallet/transfer-policy")?.navigationId).toBe("walletTransferPolicy");
    expect(getAdminRouteMetadata("/wallet/transfer-policy/new")?.title).toBe("Add transfer policy");
    expect(getAdminRouteMetadata("/wallet/withdrawals/44")?.navigationId).toBe("withdrawals");
    expect(getAdminRouteMetadata("/payment-gateways/providers/bank")?.navigationId)
      .toBe("gatewayProviders");
    expect(getAdminRouteMetadata("/staff-roles")?.navigationId).toBe("staffRoles");
    expect(getAdminRouteMetadata("/staff-role-access-requests")?.navigationId)
      .toBe("staffRoleAccessRequests");
  });

  it("preserves only relevant route query parameters when building links", () => {
    expect(getNavigationHref(
      "/reports",
      "/reports/saved",
      "?report=player-growth&from=2026-01-01&query=unrelated",
    )).toBe("/reports?report=player-growth&from=2026-01-01");
    expect(getNavigationHref(
      "/payment-gateways/devices",
      "/payment-gateways/payments",
      "?query=bank&page=2",
    )).toBe("/payment-gateways/devices");
    expect(getNavigationHref(
      "/payment-gateways/payments",
      "/payment-gateways/payments",
      "?query=bank&page=2",
    )).toBe("/payment-gateways/payments?query=bank&page=2");
    expect(getNavigationHref(
      "/players",
      "/players/42",
      "?status=ACTIVE&secret=irrelevant",
    )).toBe("/players?status=ACTIVE");
  });

  it("searches visible labels, groups and business keywords", () => {
    const receivingAccounts = adminNavigationItems.find((item) => item.id === "gatewayAccounts");
    const gatewayGroup = adminNavigationGroups.find((group) => group.id === "paymentGateways");
    expect(receivingAccounts).toBeDefined();
    expect(gatewayGroup).toBeDefined();
    expect(getNavigationSearchText(receivingAccounts!, gatewayGroup!, (key) => key)
      .includes("telebirr")).toBe(true);
  });
});
