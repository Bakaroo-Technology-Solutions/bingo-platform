import { mkdir } from "node:fs/promises";
import { dirname } from "node:path";
import { expect, test } from "@playwright/test";

const adminUser = {
  id: 9001,
  displayName: "Visual QA Admin",
  phoneNumber: "251900000001",
  roles: ["ADMIN"],
  status: "ACTIVE",
  preferredLanguage: "en",
};

const sessions = Array.from({ length: 10 }, (_, index) => ({
  id: 120 + index,
  roomId: 7,
  roomName: "Sunset Evening Room",
  sessionName: `Friday Draw ${index + 1}`,
  state: "OPEN",
  scheduledStartAt: "2026-12-05T16:00:00Z",
  startedAt: null,
  endedAt: null,
  ticketPrice: "25.00",
  currency: "ETB",
  sessionCapacity: 100,
  ticketCount: index === 0 ? 0 : 32 + index,
  drawCount: 0,
  winClaimCount: 0,
  supportTicketCount: 0,
  configuredPrizes: [{ prizeType: "LINE", amount: "100.00" }],
}));

test("sessions page visual and safe interaction smoke", async ({ page }, testInfo) => {
  const sessionRequests: URL[] = [];
  let stateUpdates = 0;
  let releaseRefreshRequest: (() => void) | undefined;
  const refreshRequestGate = new Promise<void>((resolve) => {
    releaseRefreshRequest = resolve;
  });

  await page.route("**/api/v1/**", async (route) => {
    const request = route.request();
    const url = new URL(request.url());

    if (url.pathname === "/api/v1/auth/me") {
      await route.fulfill({ json: { user: adminUser } });
      return;
    }

    if (url.pathname === "/api/v1/admin/rooms") {
      await route.fulfill({
        json: {
          content: [{ id: 7, name: "Sunset Evening Room", active: true }],
          page: 0,
          size: 100,
          totalElements: 1,
          totalPages: 1,
          first: true,
          last: true,
        },
      });
      return;
    }

    if (url.pathname === "/api/v1/admin/sessions" && request.method() === "GET") {
      sessionRequests.push(url);
      if (sessionRequests.length > 1) {
        await refreshRequestGate;
      }
      await route.fulfill({
        json: {
          content: sessions,
          page: Number(url.searchParams.get("page") ?? 0),
          size: Number(url.searchParams.get("size") ?? 20),
          totalElements: 25,
          totalPages: 3,
          first: false,
          last: false,
        },
      });
      return;
    }

    if (url.pathname === "/api/v1/admin/sessions/120/state" && request.method() === "PUT") {
      stateUpdates += 1;
      await route.fulfill({ status: 204 });
      return;
    }

    await route.fulfill({ status: 404, json: { message: "No visual fixture for this request." } });
  });

  await page.addInitScript(({ user }) => {
    sessionStorage.setItem("bingo-admin-session", JSON.stringify({
      accessToken: "mocked-visual-smoke-token",
      tokenType: "Bearer",
      user,
    }));
    localStorage.removeItem("bingo-admin-nav-collapsed");
  }, { user: adminUser });

  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("/sessions?status=OPEN&page=1&size=10");
  await expect(page.getByRole("heading", { name: "Sessions", exact: true })).toBeVisible();
  await expect(page.getByRole("link", { name: "Sessions" })).toHaveAttribute("aria-current", "page");
  await expect(page.getByRole("link", { name: "Friday Draw 1", exact: true })).toBeVisible();
  await expect.poll(() => sessionRequests.length).toBe(1);
  expect(sessionRequests[0].searchParams.get("state")).toBe("OPEN");
  expect(sessionRequests[0].searchParams.get("page")).toBe("1");
  expect(sessionRequests[0].searchParams.get("size")).toBe("10");

  const screenshotPath = testInfo.outputPath("sessions-1440x900.png");
  await mkdir(dirname(screenshotPath), { recursive: true });
  await page.screenshot({ path: screenshotPath, fullPage: true });

  const refresh = page.getByTestId("list-refresh-button");
  const refreshStyle = await refresh.evaluate((element) => {
    const style = window.getComputedStyle(element);
    return { color: style.color, borderColor: style.borderColor };
  });
  expect(refreshStyle).toEqual({ color: "rgb(23, 36, 59)", borderColor: "rgb(138, 151, 168)" });
  await refresh.click();
  try {
    await expect(refresh).toBeDisabled();
    await expect(refresh).toHaveAttribute("aria-busy", "true");
  } finally {
    releaseRefreshRequest?.();
  }
  await expect.poll(() => sessionRequests.length).toBe(2);
  expect(sessionRequests[1].searchParams.get("state")).toBe("OPEN");
  expect(sessionRequests[1].searchParams.get("page")).toBe("1");
  expect(sessionRequests[1].searchParams.get("size")).toBe("10");

  await page.getByRole("button", { name: "Started" }).first().click();
  const stateDialog = page.getByRole("dialog", { name: "Change session state" });
  await expect(stateDialog).toBeVisible();
  const confirmColors = await stateDialog.getByRole("button", { name: "Confirm" }).evaluate((element) => {
    const style = window.getComputedStyle(element);
    return { foreground: style.color, background: style.backgroundColor };
  });
  expect(confirmColors).toEqual({ foreground: "rgb(255, 255, 255)", background: "rgb(183, 70, 22)" });
  const backColor = await stateDialog.getByRole("button", { name: "Back", exact: true }).evaluate(
    (element) => window.getComputedStyle(element).color,
  );
  expect(backColor).toBe("rgb(23, 36, 59)");
  expect(stateUpdates).toBe(0);
  await stateDialog.getByRole("button", { name: "Back", exact: true }).click();
  await expect(stateDialog).not.toBeVisible();
  expect(stateUpdates).toBe(0);

  await page.setViewportSize({ width: 390, height: 844 });
  await expect(page.getByRole("heading", { name: "Sessions", exact: true })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(390);
  expect(await page.locator(".MuiTableContainer-root").evaluate(
    (element) => element.scrollWidth > element.clientWidth,
  )).toBe(true);
});
