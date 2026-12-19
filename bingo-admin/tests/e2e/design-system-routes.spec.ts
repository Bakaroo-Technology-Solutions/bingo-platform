import { mkdir } from "node:fs/promises";
import { dirname } from "node:path";
import { expect, test } from "@playwright/test";

const adminUser = {
  id: 9001,
  displayName: "Visual QA Admin",
  phoneNumber: "251900000001",
  roles: ["ADMIN"],
  status: "ACTIVE",
  createdAt: "2026-11-01T00:00:00Z",
  updatedAt: "2026-11-01T00:00:00Z",
};

const adminRoutes = [
  "/dashboard",
  "/players",
  "/players/12",
  "/player-verifications",
  "/rooms",
  "/rooms/new",
  "/rooms/12/edit",
  "/sessions",
  "/sessions/new",
  "/sessions/12",
  "/session-tickets",
  "/community",
  "/player-app",
  "/notifications",
  "/notifications/history",
  "/notifications/templates",
  "/notifications/rules",
  "/notifications/reminders",
  "/notifications/broadcasts",
  "/notifications/failed",
  "/notifications/settings",
  "/deposits",
  "/claims",
  "/prize-entitlements",
  "/support/tickets",
  "/support/tickets/12",
  "/wallet/signup-reward",
  "/wallet/transfers",
  "/admin-users",
  "/audit-logs",
  "/reports",
  "/profile",
  "/change-password",
];

test("all Admin routes render within the shared shell without touching application data", async ({ page }, testInfo) => {
  const pageErrors: string[] = [];
  page.on("pageerror", (error) => pageErrors.push(error.message));
  await page.route("**/api/v1/**", async (route) => {
    const { pathname } = new URL(route.request().url());
    if (pathname === "/api/v1/auth/me") {
      await route.fulfill({ json: { user: { ...adminUser, preferredLanguage: "en" } } });
    } else if (pathname === "/api/v1/admin/notifications/overview") {
      await route.fulfill({ json: {
        totals: { createdToday: 14, providerAcceptedToday: 9, pending: 2, failed: 1, expired: 0, unread: 6, activeRules: 18, sentTotal: 9, terminalTotal: 10 },
        byCategory: [{ name: "GAME", value: 7 }], byChannel: [{ name: "IN_APP", value: 9 }],
        health: { scheduler: "UNKNOWN", pushProvider: "UNKNOWN" },
        deliverySemantics: { providerAccepted: "Provider acceptance only; delivery is not confirmed.", readStatus: "Player read state is tracked independently." },
      } });
    } else if (pathname === "/api/v1/admin/notifications/history") {
      await route.fulfill({ json: { content: [], page: 0, size: 25, totalElements: 0, totalPages: 0 } });
    } else if (pathname === "/api/v1/admin/notifications/templates" || pathname === "/api/v1/admin/notifications/rules") {
      await route.fulfill({ json: [] });
    } else if (pathname === "/api/v1/admin/notifications/failed-deliveries") {
      await route.fulfill({ json: { content: [], page: 0, size: 25, totalElements: 0, totalPages: 0 } });
    } else if (pathname === "/api/v1/admin/game-reminders") {
      await route.fulfill({ json: { enabled: true, recipientMode: "REGISTERED_ONLY", intervals: [10], inAppEnabled: true, pushEnabled: false, quietHoursEnabled: false, quietTimezone: "UTC", frequencyLimitHours: 6, expirationMinutes: 30, schedulingRangeDays: 30 } });
    } else {
      await route.fulfill({
        status: 404,
        json: { status: 404, code: "NOT_FOUND", message: "Visual verification fixture has no record." },
      });
    }
  });
  await page.addInitScript(({ user }) => {
    sessionStorage.setItem("bingo-admin-session", JSON.stringify({
      accessToken: "mocked-design-system-token",
      tokenType: "Bearer",
      user,
    }));
  }, { user: adminUser });

  for (const path of adminRoutes) {
    await page.goto(path);
    await expect(page.locator("#admin-main-content")).toBeVisible();
    await expect(page.getByRole("heading").first()).toBeVisible();
  }

  await page.setViewportSize({ width: 1440, height: 1000 });
  await page.goto("/notifications");
  await expect(page.getByRole("heading", { name: "Overview" })).toBeVisible();
  await expect(page.getByText("Provider acceptance only; delivery is not confirmed.")).toBeVisible();
  const notificationsPath = testInfo.outputPath("notifications-overview.png");
  await mkdir(dirname(notificationsPath), { recursive: true });
  await page.screenshot({ path: notificationsPath, fullPage: true });
  await page.goto("/notifications/history");
  await expect(page.getByRole("heading", { name: "Notification History" })).toBeVisible();
  await expect(page.getByText("No notifications found.")).toBeVisible();
  const historyPath = testInfo.outputPath("notifications-history.png");
  await page.screenshot({ path: historyPath, fullPage: true });
  await page.goto("/notifications/templates");
  await expect(page.getByRole("heading", { name: "Templates" })).toBeVisible();
  const templatesPath = testInfo.outputPath("notifications-templates.png");
  await page.screenshot({ path: templatesPath, fullPage: true });

  await page.goto("/login");
  await expect(page.getByRole("heading", { name: "Sign in to Sunset Bingo Admin" })).toBeVisible();
  const desktopPath = testInfo.outputPath("login-desktop.png");
  await mkdir(dirname(desktopPath), { recursive: true });
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.screenshot({ path: desktopPath });
  const mobilePath = testInfo.outputPath("login-mobile.png");
  await page.setViewportSize({ width: 390, height: 844 });
  await page.screenshot({ path: mobilePath });
  expect(pageErrors).toEqual([]);
});
