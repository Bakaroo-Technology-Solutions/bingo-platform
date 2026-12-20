import { mkdir } from "node:fs/promises";
import { dirname } from "node:path";
import { expect, test } from "@playwright/test";

const adminUser = {
  id: 1,
  displayName: "QA Admin",
  phoneNumber: "251911000001",
  roles: ["ADMIN"],
  status: "ACTIVE",
  createdAt: "2026-11-03T00:00:00Z",
  updatedAt: "2026-11-03T00:00:00Z",
};
const supportUser = { ...adminUser, id: 2, displayName: "QA Support", roles: ["SUPPORT"] };

const metrics = {
  generatedAt: new Date().toISOString(),
  businessTimezone: "Africa/Addis_Ababa",
  activePlayers: 18,
  openSupportTickets: 3,
  openDepositReviews: 3,
  pendingDepositReviews: 2,
  depositsAwaitingConfirmation: 1,
  openWinClaims: 1,
  activeSessions: 1,
  playerWalletBalanceTotal: "1234.50",
  pendingWithdrawals: 5,
  withdrawalsAwaitingConfirmation: 2,
  supportTicketsNeedingResponse: 2,
};

const gameOperations = {
  generatedAt: new Date().toISOString(), businessTimezone: "Africa/Addis_Ababa",
  activeSessions: 1, upcomingSessions: 1, sessionsAwaitingSettlement: 2, sessionsWithOpenTicketSales: 1,
  sessionsCompletedToday: 2, sessionsCancelledToday: 1, ticketsSoldToday: 45,
  liveSessions: [{
    id: 101, roomName: "QA room", sessionName: "QA live session", state: "DRAWING",
    scheduledStartAt: "2026-11-03T09:00:00Z", startedAt: "2026-11-03T09:01:00Z",
    ticketPrice: "10.00", currency: "ETB", ticketCount: 24, sessionCapacity: 100,
    drawCount: 8, ticketSalesStatus: "CLOSED",
  }],
  upcomingSessionList: [{
    id: 102, roomName: "QA room", sessionName: "QA upcoming session", state: "OPEN",
    scheduledStartAt: "2027-11-03T09:00:00Z", startedAt: null,
    ticketPrice: "10.00", currency: "ETB", ticketCount: 12, sessionCapacity: 100,
    drawCount: 0, ticketSalesStatus: "OPEN",
  }],
};

const finance = {
  generatedAt: new Date().toISOString(), businessTimezone: "Africa/Addis_Ababa", currency: "ETB",
  verifiedDepositsToday: { count: 2, amount: "100.00" },
  completedWithdrawalsToday: { count: 1, amount: "25.00" },
  ticketSalesToday: { count: 10, amount: "100.00" },
  prizesPaidToday: { count: 1, amount: "30.00" },
  refundsToday: { count: 1, amount: "10.00" },
  pendingWithdrawals: { count: 3, amount: "75.00" },
  playerWalletBalance: "1234.50", transferableWalletBalance: "1200.00",
  promotionalWalletBalance: "34.50", grossGamingRevenue: "60.00",
  grossGamingRevenueBasis: "NET_TICKET_SALES_LESS_ACCRUED_PRIZE_EXPENSE",
};

const systemHealth = {
  generatedAt: new Date().toISOString(),
  indicators: [
    { id: "BACKEND_API", category: "HEALTHY", state: "UP", count: null, lastObservedAt: new Date().toISOString(), href: null },
    { id: "DATABASE", category: "HEALTHY", state: "UP", count: null, lastObservedAt: new Date().toISOString(), href: null },
    { id: "GAME_DRAW_SCHEDULER", category: "HEALTHY", state: "ENABLED", count: null, lastObservedAt: new Date().toISOString(), href: "/sessions" },
    { id: "OVERDUE_SESSIONS", category: "WARNING", state: null, count: 1, lastObservedAt: new Date().toISOString(), href: "/sessions?status=OPEN" },
    { id: "STALLED_LIVE_SESSIONS", category: "HEALTHY", state: null, count: 0, lastObservedAt: new Date().toISOString(), href: "/sessions" },
    { id: "FAILED_SCHEDULED_OPERATIONS", category: "HEALTHY", state: null, count: 0, lastObservedAt: new Date().toISOString(), href: "/reports/scheduled" },
    { id: "OVERDUE_WIN_CLAIMS", category: "WARNING", state: null, count: 2, lastObservedAt: new Date().toISOString(), href: "/claims" },
    { id: "DELAYED_PRIZE_SETTLEMENTS", category: "HEALTHY", state: null, count: 0, lastObservedAt: new Date().toISOString(), href: "/reports?report=prize-credit-activity" },
    { id: "FINANCIAL_RECONCILIATION", category: "CRITICAL", state: null, count: 1, lastObservedAt: new Date().toISOString(), href: "/finance/ledger?tab=journal-integrity&currency=ALL" },
    { id: "WALLET_LEDGER_RECONCILIATION", category: "WARNING", state: null, count: 2, lastObservedAt: new Date().toISOString(), href: "/finance/ledger?tab=wallet-reconciliation&currency=ALL" },
    { id: "SOURCE_JOURNAL_COMPLETENESS", category: "UNKNOWN", state: "CHECK_ON_DEMAND", count: null, lastObservedAt: null, href: "/finance/ledger?source-check=run" },
    { id: "SCHEDULED_PROCESS_FAILURES", category: "HEALTHY", state: "HEALTHY", count: 0, lastObservedAt: new Date().toISOString(), href: "/scheduled-processes" },
    { id: "NOTIFICATION_BACKLOG", category: "WARNING", state: "QUEUED", count: 3, lastObservedAt: new Date().toISOString(), href: "/notifications" },
    { id: "FAILED_NOTIFICATIONS", category: "WARNING", state: "FAILED", count: 1, lastObservedAt: new Date().toISOString(), href: "/notifications" },
  ],
};

function trendDates(days: number) {
  return Array.from({ length: days }, (_, index) =>
    new Date(Date.UTC(2026, 11, 16 - days + index + 1)).toISOString().slice(0, 10));
}

const pageResponse = {
  content: [],
  page: 0,
  size: 5,
  totalElements: 0,
  totalPages: 0,
  first: true,
  last: true,
};

async function mockAdminApi(
  page: import("@playwright/test").Page,
  options: {
    metrics?: typeof metrics;
    metricsUnavailable?: () => boolean;
    gameOperations?: typeof gameOperations;
    finance?: typeof finance;
    user?: typeof adminUser;
  } = {},
) {
  const accountState = { preferredLanguage: "en" };
  await page.route("**/api/v1/**", async (route) => {
    const url = new URL(route.request().url());
    if (url.pathname === "/api/v1/auth/me") {
      await route.fulfill({ json: { user: { ...(options.user ?? adminUser), preferredLanguage: accountState.preferredLanguage } } });
    } else if (url.pathname === "/api/v1/me/preferences" && route.request().method() === "PUT") {
      const body = route.request().postDataJSON() as { preferredLanguage?: string };
      accountState.preferredLanguage = body?.preferredLanguage === "am" ? "am" : "en";
      await route.fulfill({ json: { user: { ...adminUser, preferredLanguage: accountState.preferredLanguage } } });
    } else if (url.pathname === "/api/v1/admin/dashboard/metrics") {
      if (options.metricsUnavailable?.()) {
        await route.fulfill({ status: 503, json: { message: "Service temporarily unavailable." } });
      } else {
        await route.fulfill({ json: options.metrics ?? metrics });
      }
    } else if (url.pathname === "/api/v1/admin/dashboard/game-operations") {
      await route.fulfill({ json: options.gameOperations ?? gameOperations });
    } else if (url.pathname === "/api/v1/admin/dashboard/finance") {
      await route.fulfill({ json: options.finance ?? finance });
    } else if (url.pathname === "/api/v1/admin/dashboard/system-health") {
      await route.fulfill({ json: systemHealth });
    } else if (url.pathname === "/api/v1/admin/dashboard/analytics") {
      const days = Number(url.searchParams.get("days") || 7);
      await route.fulfill({ json: { generatedAt: new Date().toISOString(), businessTimezone: "Africa/Addis_Ababa", days,
        totalRegisteredPlayers: 120, activePlayerAccounts: 100, suspendedPlayerAccounts: 3,
        newRegistrationsToday: 6, participatingPlayersToday: 8,
        daily: trendDates(days).map((date, index) => ({ date, newRegistrations: index % 5,
          participatingPlayers: 5 + index % 6, sessionsCompleted: index % 3, ticketsSold: 10 + index % 8 })),
      } });
    } else if (url.pathname === "/api/v1/admin/dashboard/finance/trends") {
      const days = Number(url.searchParams.get("days") || 7);
      await route.fulfill({ json: { generatedAt: new Date().toISOString(), businessTimezone: "Africa/Addis_Ababa", currency: "ETB", days,
        daily: trendDates(days).map((date, index) => ({ date, verifiedDeposits: `${100 + index}.00`,
          completedWithdrawals: `${25 + index}.00`, ticketSales: `${50 + index}.00`, prizesPaid: "10.00" })),
      } });
    } else if (url.pathname === "/api/v1/admin/deposits" || url.pathname === "/api/v1/admin/win-claims") {
      await route.fulfill({ json: { ...pageResponse, size: 20 } });
    } else {
      await route.fulfill({ status: 404, json: { message: "No visual fixture for this request." } });
    }
  });
}

async function switchToAmharic(page: import("@playwright/test").Page) {
  await page.goto("/profile");
  await page.getByRole("combobox", { name: /^Language / }).click();
  await page.getByRole("option", { name: "አማርኛ" }).click();
  await page.getByRole("button", { name: "አስቀምጥ", exact: true }).click();
  await expect(page.getByText("የቋንቋ ምርጫዎ ተቀምጧል።")).toBeVisible();
  await page.goto("/dashboard");
  await expect(page.getByRole("heading", { name: "ዳሽቦርድ" })).toBeVisible();
}

async function switchToEnglish(page: import("@playwright/test").Page) {
  await page.goto("/profile");
  await page.getByRole("combobox", { name: /^ቋንቋ / }).click();
  await page.getByRole("option", { name: "English" }).click();
  await page.getByRole("button", { name: "Save", exact: true }).click();
  await expect(page.getByText("Your language preference has been saved.")).toBeVisible();
}

async function captureScreenshot(
  page: import("@playwright/test").Page,
  testInfo: import("@playwright/test").TestInfo,
  filename: string,
) {
  const screenshotPath = testInfo.outputPath(filename);
  await mkdir(dirname(screenshotPath), { recursive: true });
  await page.screenshot({ path: screenshotPath });
}

async function dashboardLayout(page: import("@playwright/test").Page) {
  return page.evaluate(() => {
    const main = document.querySelector<HTMLElement>("#admin-main-content");
    const content = document.querySelector<HTMLElement>('[data-testid="dashboard-content"]');
    if (!main || !content) {
      throw new Error("Dashboard layout landmarks are missing.");
    }

    const mainRect = main.getBoundingClientRect();
    const contentRect = content.getBoundingClientRect();
    const mainStyle = getComputedStyle(main);
    return {
      viewportWidth: document.documentElement.clientWidth,
      documentWidth: document.documentElement.scrollWidth,
      mainLeft: mainRect.left,
      mainRight: mainRect.right,
      contentLeft: contentRect.left,
      contentRight: contentRect.right,
      contentWidth: contentRect.width,
      paddingLeft: Number.parseFloat(mainStyle.paddingLeft),
      paddingRight: Number.parseFloat(mainStyle.paddingRight),
    };
  });
}

test("renders mocked dashboard data and responsive navigation in English and Amharic", async ({ page }, testInfo) => {
  const auditLogRequests: string[] = [];
  const trendRequests: string[] = [];
  const systemHealthRequests: string[] = [];
  page.on("request", (request) => {
    const pathname = new URL(request.url()).pathname;
    if (pathname === "/api/v1/admin/audit-logs") {
      auditLogRequests.push(request.url());
    }
    if (pathname === "/api/v1/admin/dashboard/trends") {
      trendRequests.push(request.url());
    }
    if (pathname === "/api/v1/admin/dashboard/system-health") {
      systemHealthRequests.push(request.url());
    }
  });
  await mockAdminApi(page);
  await page.addInitScript(({ user }) => {
    sessionStorage.setItem("bingo-admin-session", JSON.stringify({
      accessToken: "mocked-visual-test-token",
      tokenType: "Bearer",
      user,
    }));
    localStorage.removeItem("bingo-admin-nav-collapsed");
  }, { user: adminUser });

  await page.setViewportSize({ width: 1920, height: 1080 });
  await page.goto("/dashboard");
  await expect(page.getByRole("heading", { name: "Operations overview" })).toBeVisible();
  const operationsOverview = page.getByRole("region", { name: "Operations overview" });
  await expect(operationsOverview.getByRole("link")).toHaveCount(3);
  const activeSessionsCard = operationsOverview.getByRole("link", { name: /Active sessions/ });
  await expect(activeSessionsCard).toHaveAttribute("href", "/sessions");
  await activeSessionsCard.focus();
  await page.keyboard.press("Tab");
  await page.keyboard.press("Shift+Tab");
  await expect(activeSessionsCard).toBeFocused();
  await expect(activeSessionsCard).toHaveCSS("outline-style", "solid");
  await expect(activeSessionsCard).toHaveCSS("outline-width", "3px");
  await expect(activeSessionsCard).toHaveCSS("outline-color", "rgb(183, 70, 22)");
  await expect(operationsOverview.getByRole("link", { name: /Active players/ }))
    .toHaveAttribute("href", "/players?status=ACTIVE");
  await expect(operationsOverview.getByRole("link", { name: /Player wallet total/ }))
    .toHaveAttribute("href", "/finance/ledger");
  await expect(page.getByRole("link", { name: "Create session" })).toBeVisible();
  await expect(page.getByText(/Last successful refresh:/)).toBeVisible();
  await expect(page.getByRole("heading", { name: "Needs attention" })).toBeVisible();
  await expect(page.getByRole("link", { name: /Pending deposit reviews/ }))
    .toHaveAttribute("href", "/deposits?status=PENDING");
  await expect(page.getByRole("link", { name: /Deposits awaiting confirmation/ }))
    .toHaveAttribute("href", "/deposits?status=COMPLETION_PENDING");
  await expect(page.getByRole("link", { name: /Pending withdrawals/ }))
    .toHaveAttribute("href", "/wallet/withdrawals?status=PENDING");
  await expect(page.getByRole("link", { name: /Withdrawals awaiting confirmation/ }))
    .toHaveAttribute("href", "/wallet/withdrawals?status=COMPLETION_PENDING");
  await expect(page.getByRole("link", { name: /Support tickets needing response/ }))
    .toHaveAttribute("href", "/support/tickets?status=OPEN");
  await expect(page.getByText("QA live session")).toBeVisible();
  await expect(page.getByText("QA upcoming session")).toBeVisible();
  await expect(page.getByRole("link", { name: "QA live session" })).toHaveAttribute("href", "/sessions/101");
  await expect(page.getByRole("link", { name: "QA upcoming session" })).toHaveAttribute("href", "/sessions/102");
  await expect(page.getByText("Drawing", { exact: true })).toBeVisible();
  await expect(page.getByText(/Scheduled start:/).first()).toBeVisible();
  await expect(page.getByText(/Actual start:/)).toBeVisible();
  await expect(page.getByText("Tickets sold: 24")).toBeVisible();
  await expect(page.getByText("Numbers drawn: 8")).toBeVisible();
  await expect(page.getByText("Capacity: 100").first()).toBeVisible();
  await expect(page.getByText("Ticket sales: Open")).toBeVisible();
  await expect(page.getByText(/remaining/)).toBeVisible();
  await expect(page.getByRole("heading", { name: "Financial overview" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "System health and operational alerts" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Overdue win claims: Warning" })).toHaveAttribute("href", "/claims");
  await expect(page.getByRole("link", { name: "Unbalanced or line-less journals: Critical" })).toContainText("1");
  await expect(page.getByRole("link", { name: "Wallet-to-ledger discrepancies: Warning" }))
    .toHaveAttribute("href", "/finance/ledger?tab=wallet-reconciliation&currency=ALL");
  await expect(page.getByRole("link", { name: "Notification backlog: Warning" })).toContainText("3");
  await expect(page.getByRole("link", { name: "Failed notifications: Warning" })).toContainText("1");
  await expect(page.getByRole("heading", { name: "Player overview" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Financial activity" })).toBeVisible();
  await page.getByRole("button", { name: "Last 30 days" }).click();
  await expect(page.getByRole("button", { name: "Last 30 days" })).toHaveAttribute("aria-pressed", "true");
  await expect(page.getByRole("link", { name: /Gaming result today/ })).toContainText("ETB 60.00");
  await expect(page.getByRole("link", { name: /Tickets sold today/ })).toContainText("45");
  await expect(page.getByRole("link", { name: /Pending withdrawals/ })).toContainText("5");
  await expect(page.getByRole("link", { name: /Support tickets needing response/ })).toContainText("2");
  await expect(page.getByRole("heading", { name: "Recent activity" })).toHaveCount(0);
  await expect(page.getByRole("region", { name: "Recent trends" })).toHaveCount(0);
  await page.waitForLoadState("networkidle");
  expect(auditLogRequests).toEqual([]);
  expect(trendRequests).toEqual([]);
  expect(systemHealthRequests).toHaveLength(1);
  const refreshButton = page.getByRole("button", { name: "Refresh dashboard" });
  await refreshButton.click();
  await expect.poll(() => systemHealthRequests.length).toBe(2);
  await expect(page.getByRole("link", { name: "View sessions" }).first()).toBeVisible();
  await expect(refreshButton).toBeFocused();

  const dashboardLink = page.getByRole("link", { name: "Dashboard" });
  await expect(dashboardLink).toHaveAttribute("aria-current", "page");
  await captureScreenshot(page, testInfo, "dashboard-en-1920x1080-expanded.png");

  const expandedWidth = (await dashboardLayout(page)).contentWidth;
  await page.getByRole("button", { name: "Collapse navigation" }).click();
  await expect(page.getByRole("button", { name: "Expand navigation" })).toHaveAttribute("aria-pressed", "true");
  await expect.poll(() => page.evaluate(() => localStorage.getItem("bingo-admin-nav-collapsed"))).toBe("true");
  await expect.poll(async () => (await dashboardLayout(page)).contentWidth).toBeGreaterThan(expandedWidth + 150);
  await page.getByRole("link", { name: "Dashboard" }).hover();
  await expect(page.getByRole("tooltip", { name: "Dashboard" })).toBeVisible();
  await page.mouse.move(1800, 1000);
  await captureScreenshot(page, testInfo, "dashboard-en-1920x1080-collapsed.png");
  await page.getByRole("button", { name: "Expand navigation" }).click();
  await expect(page.getByRole("link", { name: "Dashboard" })).toHaveAttribute("aria-current", "page");
  await page.getByRole("button", { name: /QA Admin/ }).click();
  await expect(page.getByRole("menuitem", { name: "Profile" })).toBeVisible();
  await page.keyboard.press("Escape");

  for (const language of ["en", "am"] as const) {
    if (language === "am") {
      await switchToAmharic(page);
    }
    for (const viewport of [
      { name: "1920x1080", width: 1920, height: 1080 },
      { name: "1440x900", width: 1440, height: 900 },
      { name: "1280x800", width: 1280, height: 800 },
      { name: "1024x768", width: 1024, height: 768 },
      { name: "768x1024", width: 768, height: 1024 },
      { name: "390x844", width: 390, height: 844 },
    ]) {
      await page.setViewportSize({ width: viewport.width, height: viewport.height });
      if (viewport.width < 900) {
        const openButtonName = language === "en" ? "Open navigation" : "የአሰሳ ምናሌን ክፈት";
        const menuButton = page.getByRole("button", { name: openButtonName });
        await menuButton.click();
        const navigationName = language === "en" ? "Primary navigation" : "ዋና የአሰሳ ምናሌ";
        const navigation = page.getByRole("navigation", { name: navigationName });
        const drawerPaper = page.locator(".MuiDrawer-paper");
        await expect(navigation).toBeVisible();
        await expect.poll(() => drawerPaper.evaluate((paper) => paper.getBoundingClientRect().left)).toBe(0);
        await captureScreenshot(page, testInfo, `dashboard-${language}-${viewport.name}-drawer-open.png`);
        await page.keyboard.press("Escape");
        await expect(menuButton).toBeFocused();
        await expect(navigation).not.toBeVisible();
        await expect.poll(() => drawerPaper.evaluate((paper) => paper.getBoundingClientRect().left)).toBeLessThan(-200);
      }

      const layout = await dashboardLayout(page);
      expect(layout.documentWidth, `${language} ${viewport.name} horizontal overflow`).toBe(layout.viewportWidth);
      expect(layout.contentLeft, `${language} ${viewport.name} left padding`).toBeCloseTo(
        layout.mainLeft + layout.paddingLeft,
        0,
      );
      expect(layout.contentRight, `${language} ${viewport.name} right padding`).toBeCloseTo(
        layout.mainRight - layout.paddingRight,
        0,
      );

      const attentionSection = page.locator('[aria-labelledby="needs-attention-title"]');
      const attentionHeading = await page.locator("#needs-attention-title").boundingBox();
      const firstAttentionCardLeft = await attentionSection.getByRole("link").first().evaluate(
        (link) => link.parentElement?.getBoundingClientRect().left ?? Number.NaN,
      );
      expect(firstAttentionCardLeft).toBeCloseTo(attentionHeading?.x ?? 0, 0);

      const playerSection = page.locator('[aria-labelledby="player-overview-title"]');
      await expect(playerSection.getByRole("link")).toHaveCount(5);

      const attention = await attentionSection.boundingBox();
      const live = await page.locator('[aria-labelledby="live-sessions-title"]').boundingBox();
      if (viewport.width >= 900) {
        expect(live?.y).toBeCloseTo(attention?.y ?? 0, 0);
      } else {
        expect(live?.y).toBeGreaterThan(attention?.y ?? 0);
      }

      await captureScreenshot(page, testInfo, `dashboard-${language}-${viewport.name}-expanded.png`);
    }

    if (language === "am") {
      await page.setViewportSize({ width: 1920, height: 1080 });
      await page.evaluate(() => localStorage.removeItem("bingo-admin-nav-collapsed"));
      await page.reload();
      await expect(page.getByRole("heading", { name: "ዳሽቦርድ" })).toBeVisible();
      const expandedAmharicWidth = (await dashboardLayout(page)).contentWidth;
      await page.getByRole("button", { name: "የአሰሳ ምናሌን አጠብብ" }).click();
      await expect.poll(async () => (await dashboardLayout(page)).contentWidth).toBeGreaterThan(
        expandedAmharicWidth + 150,
      );
      await captureScreenshot(page, testInfo, "dashboard-am-1920x1080-collapsed.png");
      await page.getByRole("button", { name: "የአሰሳ ምናሌን ዘርጋ" }).click();
    }
  }

  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("/deposits?status=PENDING");
  await expect(page.getByRole("main").getByText("ተቀማጭ ገንዘቦች", { exact: true })).toBeVisible();
  const searchBox = page.getByRole("textbox", { name: "ተቀማጭ፣ ተጫዋች፣ የክፍያ ማጣቀሻ ወይም ክዋኔ ፈልግ" });
  await searchBox.fill("QA filter");
  await expect(searchBox).toHaveValue("QA filter");
  await switchToEnglish(page);
  await page.goto("/deposits?status=PENDING");
  await expect(page.getByRole("main").getByText("Deposits", { exact: true })).toBeVisible();
  expect(await page.evaluate(() => sessionStorage.getItem("bingo-admin-session"))).toContain("mocked-visual-test-token");
  await expect.poll(() => page.url()).toContain("/deposits?status=PENDING");
  const statusFilter = page.getByRole("combobox", { name: "Status" });
  await expect(statusFilter).toHaveText("Pending");
  await statusFilter.click();
  const pendingOption = page.getByRole("option", { name: "Pending", exact: true });
  await expect(pendingOption).toHaveAttribute("data-value", "PENDING");
  await expect(pendingOption).toHaveAttribute("aria-selected", "true");
});

test("shows mocked zero and empty states without inventing list data", async ({ page }, testInfo) => {
  await mockAdminApi(page, {
    metrics: {
        ...metrics,
        activePlayers: 0,
        activeSessions: 0,
        openDepositReviews: 0,
        pendingDepositReviews: 0,
        depositsAwaitingConfirmation: 0,
        openSupportTickets: 0,
        pendingWithdrawals: 0,
        withdrawalsAwaitingConfirmation: 0,
        supportTicketsNeedingResponse: 0,
        openWinClaims: 0,
        playerWalletBalanceTotal: "0.00",
    },
    gameOperations: { ...gameOperations, activeSessions: 0, upcomingSessions: 0, sessionsAwaitingSettlement: 0, sessionsWithOpenTicketSales: 0,
      sessionsCompletedToday: 0, sessionsCancelledToday: 0, ticketsSoldToday: 0,
      liveSessions: [], upcomingSessionList: [] },
    finance: { ...finance,
      verifiedDepositsToday: { count: 0, amount: "0.00" },
      completedWithdrawalsToday: { count: 0, amount: "0.00" },
      ticketSalesToday: { count: 0, amount: "0.00" },
      prizesPaidToday: { count: 0, amount: "0.00" },
      refundsToday: { count: 0, amount: "0.00" },
      pendingWithdrawals: { count: 0, amount: "0.00" },
      playerWalletBalance: "0.00", transferableWalletBalance: "0.00",
      promotionalWalletBalance: "0.00", grossGamingRevenue: "0.00" },
  });
  await page.addInitScript(({ user }) => {
    sessionStorage.setItem("bingo-admin-session", JSON.stringify({
      accessToken: "mocked-empty-test-token",
      tokenType: "Bearer",
      user,
    }));
  }, { user: adminUser });

  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("/dashboard");
  await expect(page.getByText("No active sessions right now.")).toBeVisible();
  await expect(page.getByText("No upcoming sessions scheduled.")).toBeVisible();
  await expect(page.getByRole("heading", { name: "Recent activity" })).toHaveCount(0);
  await expect(page.getByText("ETB 0.00").first()).toBeVisible();
  await captureScreenshot(page, testInfo, "dashboard-empty-1440x900.png");
});

test("does not request or show financial totals for support", async ({ page }) => {
  const financeRequests: string[] = [];
  const healthRequests: string[] = [];
  page.on("request", (request) => {
    const pathname = new URL(request.url()).pathname;
    if (pathname === "/api/v1/admin/dashboard/finance") financeRequests.push(request.url());
    if (pathname === "/api/v1/admin/dashboard/system-health") healthRequests.push(request.url());
  });
  await mockAdminApi(page, { user: supportUser });
  await page.addInitScript(({ user }) => {
    sessionStorage.setItem("bingo-admin-session", JSON.stringify({
      accessToken: "mocked-support-token", tokenType: "Bearer", user,
    }));
  }, { user: supportUser });

  await page.goto("/dashboard");
  await expect(page.getByRole("heading", { name: "Operations overview" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Create session" })).toHaveCount(0);
  await expect(page.getByRole("heading", { name: "Financial overview" })).toHaveCount(0);
  expect(financeRequests).toEqual([]);
  expect(healthRequests).toEqual([]);
});

test("shows a mocked metrics error with a retry instead of a zero-filled dashboard", async ({ page }, testInfo) => {
  let allowMetrics = false;
  await mockAdminApi(page, { metricsUnavailable: () => !allowMetrics });
  await page.addInitScript(({ user }) => {
    sessionStorage.setItem("bingo-admin-session", JSON.stringify({
      accessToken: "mocked-error-test-token",
      tokenType: "Bearer",
      user,
    }));
  }, { user: adminUser });

  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("/dashboard");
  await expect(page.getByRole("heading", { name: "Unable to load dashboard" })).toBeVisible();
  await captureScreenshot(page, testInfo, "dashboard-error-1440x900.png");
  allowMetrics = true;
  await page.getByRole("button", { name: "Retry" }).click();
  await expect(page.getByRole("heading", { name: "Needs attention" })).toBeVisible();
});

test("keeps long ETB totals readable without page overflow (mocked)", async ({ page }, testInfo) => {
  await mockAdminApi(page, {
    metrics: {
      ...metrics,
      playerWalletBalanceTotal: "9007199254741005.34",
    },
    finance: { ...finance, playerWalletBalance: "9007199254741005.34",
      transferableWalletBalance: "9007199254740993.00", promotionalWalletBalance: "12.34" },
  });
  await page.addInitScript(({ user }) => {
    sessionStorage.setItem("bingo-admin-session", JSON.stringify({
      accessToken: "mocked-long-amounts-token",
      tokenType: "Bearer",
      user,
    }));
  }, { user: adminUser });

  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("/dashboard");
  await expect(page.getByText("ETB 9,007,199,254,741,005.34")).toBeVisible();
  expect((await dashboardLayout(page)).documentWidth).toBe(1440);
  await captureScreenshot(page, testInfo, "dashboard-long-amounts-1440x900.png");

  await switchToAmharic(page);
  expect((await dashboardLayout(page)).documentWidth).toBe(1440);
  await captureScreenshot(page, testInfo, "dashboard-long-amounts-am-1440x900.png");
});
