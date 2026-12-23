import { expect, test, type Page } from "@playwright/test";

type TestUser = {
  id: number;
  displayName: string;
  phoneNumber: string;
  roles: string[];
  status: string;
  preferredLanguage: string;
  createdAt: string;
  updatedAt: string;
};

const adminUser: TestUser = {
  id: 9201,
  displayName: "Gateway Sidebar QA",
  phoneNumber: "251900000201",
  roles: ["ADMIN"],
  status: "ACTIVE",
  preferredLanguage: "am",
  createdAt: "2026-11-01T00:00:00Z",
  updatedAt: "2026-11-01T00:00:00Z",
};

const supportUser: TestUser = {
  ...adminUser,
  id: 9202,
  roles: ["SUPPORT"],
  preferredLanguage: "en",
};

const gatewaySections = [
  { path: "/payment-gateways/overview", label: "አጠቃላይ እይታ" },
  { path: "/payment-gateways/devices", label: "የጌትዌይ መሳሪያዎች" },
  { path: "/payment-gateways/payments", label: "የተቀበሉ ክፍያዎች" },
  { path: "/payment-gateways/unmatched", label: "ያልተዛመዱ ክፍያዎች" },
  { path: "/payment-gateways/exceptions", label: "የማረጋገጫ ልዩ ሁኔታዎች" },
  { path: "/payment-gateways/reconciliation", label: "ማስታረቅ" },
  { path: "/payment-gateways/settings", label: "ቅንብሮች" },
] as const;

async function prepareIsolatedAdmin(page: Page, user: TestUser) {
  await page.route("**/api/v1/**", async (route) => {
    const { pathname } = new URL(route.request().url());
    if (pathname === "/api/v1/auth/me") {
      await route.fulfill({ json: { user } });
    } else if (pathname === "/api/v1/admin/payment-gateway/overview") {
      await route.fulfill({
        json: {
          registeredDevices: 0,
          onlineDevices: 0,
          offlineDevices: 0,
          staleDevices: 0,
          suspendedDevices: 0,
          revokedDevices: 0,
          paymentsReceivedToday: 0,
          matchedPayments: 0,
          verifiedPayments: 0,
          automaticallyApprovedDeposits: 0,
          pendingVerification: 0,
          unmatchedPayments: 0,
          duplicatePaymentDeliveries: 0,
          conflictingPaymentDeliveries: 0,
          verificationExceptions: 0,
          processingBacklog: 0,
          lastSuccessfulSynchronizationAt: null,
        },
      });
    } else if (pathname === "/api/v1/admin/payment-gateway/events") {
      await route.fulfill({
        json: {
          content: [],
          page: 2,
          size: 50,
          totalElements: 0,
          totalPages: 0,
          first: false,
          last: true,
        },
      });
    } else if (
      pathname === "/api/v1/admin/payment-gateway/devices" ||
      pathname === "/api/v1/admin/deposit-bank-accounts"
    ) {
      await route.fulfill({ json: [] });
    } else {
      await route.fulfill({ status: 404, json: { status: 404, code: "NOT_FOUND", message: "No fixture." } });
    }
  });

  await page.addInitScript(({ sessionUser }) => {
    localStorage.setItem("bingo-admin-nav-collapsed", "false");
    sessionStorage.setItem("bingo-admin-session", JSON.stringify({
      accessToken: "payment-gateway-sidebar-test-token",
      tokenType: "Bearer",
      user: sessionUser,
    }));
  }, { sessionUser: user });
}

test.describe("Admin Payment Gateways sidebar", () => {
  test("supports direct routes, search, history, refresh, and responsive navigation", async ({ page }, testInfo) => {
    await prepareIsolatedAdmin(page, adminUser);

    const paymentsUrl = `${gatewaySections[2].path}?query=bank&page=2&size=50`;
    const devicesUrl = `${gatewaySections[1].path}?query=bank&page=2&size=50`;
    await page.goto(paymentsUrl);
    await expect(page).toHaveURL(paymentsUrl);
    await expect(page.getByRole("heading", { name: gatewaySections[2].label, exact: true })).toBeVisible();
    await expect(page).toHaveTitle(`${gatewaySections[2].label} | የSunset Bingo አስተዳደር`);
    await expect(page.getByText("nav.paymentGateways")).toHaveCount(0);
    await expect(page.getByRole("tab")).toHaveCount(0);

    const sidebar = page.getByRole("navigation", { name: "ዋና የአሰሳ ምናሌ" });
    const gatewayGroup = sidebar.getByRole("button", { name: "የክፍያ ጌትዌዮች" });
    await expect(gatewayGroup).toHaveAttribute("aria-expanded", "true");
    await gatewayGroup.focus();
    await page.keyboard.press("Enter");
    await expect(gatewayGroup).toHaveAttribute("aria-expanded", "false");
    await expect(sidebar.locator('a[href^="/payment-gateways/"]')).toHaveCount(0);
    await page.keyboard.press("Space");
    await expect(gatewayGroup).toHaveAttribute("aria-expanded", "true");
    await expect(sidebar.locator('a[href^="/payment-gateways/"]')).toHaveCount(7);

    for (const section of gatewaySections) {
      await expect(sidebar.locator(`a[href="${section.path}?query=bank&page=2&size=50"]`))
        .toHaveText(section.label);
    }

    await page.getByRole("button", { name: "ገጾችን ፈልግ" }).click();
    const searchDialog = page.getByRole("dialog");
    await searchDialog.getByLabel("ገጾችን ፈልግ").fill(gatewaySections[1].label);
    const deviceResult = searchDialog.getByRole("link", { name: new RegExp(gatewaySections[1].label) });
    await expect(deviceResult).toBeVisible();
    await deviceResult.click();
    await expect(page).toHaveURL(devicesUrl);
    await expect(page.getByRole("heading", { name: gatewaySections[1].label, exact: true })).toBeVisible();
    await expect(sidebar.locator(`a[href="${devicesUrl}"]`)).toHaveAttribute("aria-current", "page");

    await page.reload();
    await expect(page).toHaveURL(devicesUrl);
    await expect(page.getByRole("heading", { name: gatewaySections[1].label, exact: true })).toBeVisible();
    await expect(sidebar.locator(`a[href="${devicesUrl}"]`)).toHaveAttribute("aria-current", "page");

    await page.goBack();
    await expect(page).toHaveURL(paymentsUrl);
    await expect(page.getByRole("heading", { name: gatewaySections[2].label, exact: true })).toBeVisible();
    await page.goForward();
    await expect(page).toHaveURL(devicesUrl);
    await expect(page.getByRole("heading", { name: gatewaySections[1].label, exact: true })).toBeVisible();

    await page.getByRole("button", { name: "የአሰሳ ምናሌን አጠብብ" }).click();
    await expect(page.getByRole("button", { name: "የአሰሳ ምናሌን ዘርጋ" })).toHaveAttribute("aria-pressed", "true");
    const collapsedDeviceLink = sidebar.locator(`a[href="${devicesUrl}"]`);
    await expect(collapsedDeviceLink).toHaveAttribute("aria-current", "page");
    await collapsedDeviceLink.hover();
    await expect(page.getByRole("tooltip", { name: gatewaySections[1].label })).toBeVisible();
    await testInfo.attach("payment-gateways-desktop-collapsed", {
      body: await page.screenshot({ fullPage: true }),
      contentType: "image/png",
    });

    await page.setViewportSize({ width: 390, height: 844 });
    await page.reload();
    await expect(page.getByRole("heading", { name: gatewaySections[1].label, exact: true })).toBeVisible();
    await page.getByRole("button", { name: "የአሰሳ ምናሌን ክፈት" }).click();
    const mobileSidebar = page.getByRole("navigation", { name: "ዋና የአሰሳ ምናሌ" });
    await expect(mobileSidebar).toBeVisible();
    const settingsUrl = `${gatewaySections[6].path}?query=bank&page=2&size=50`;
    await expect(mobileSidebar.locator(`a[href="${devicesUrl}"]`)).toHaveAttribute("aria-current", "page");
    await mobileSidebar.locator(`a[href="${settingsUrl}"]`).click();
    await expect(page).toHaveURL(settingsUrl);
    await expect(page.getByRole("heading", { name: gatewaySections[6].label, exact: true })).toBeVisible();
    await expect(mobileSidebar).not.toBeVisible();

    await page.getByRole("button", { name: "የአሰሳ ምናሌን ክፈት" }).click();
    await expect(mobileSidebar.getByRole("button", { name: "የክፍያ ጌትዌዮች" })).toHaveAttribute(
      "aria-expanded",
      "true",
    );
    await testInfo.attach("payment-gateways-mobile-drawer", {
      body: await page.screenshot({ fullPage: true }),
      contentType: "image/png",
    });
  });

  test("denies direct gateway-route access to a support-only user", async ({ page }) => {
    await prepareIsolatedAdmin(page, supportUser);

    await page.goto("/payment-gateways/overview");
    await expect(page).toHaveURL(/\/payment-gateways\/overview$/);
    await expect(page.getByRole("heading", { name: "Access denied" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Payment Gateways" })).toHaveCount(0);
  });
});
