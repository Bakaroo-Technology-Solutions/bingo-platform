import { expect, test, type Page, type TestInfo } from "@playwright/test";

type TestUser = {
  id: number;
  displayName: string;
  phoneNumber: string;
  roles: string[];
  identityType: "STAFF";
  staffRoles: string[];
  effectivePermissions: string[];
  status: string;
  preferredLanguage: string;
  createdAt: string;
  updatedAt: string;
};

const adminUser: TestUser = {
  id: 9201,
  displayName: "Gateway Sidebar QA",
  phoneNumber: "251900000201",
  roles: [],
  identityType: "STAFF",
  staffRoles: ["SYSTEM_ADMIN"],
  effectivePermissions: [
    "DASHBOARD_VIEW",
    "GAME_SESSION_VIEW",
    "GAME_TICKET_VIEW",
    "SUPPORT_TICKET_VIEW",
    "REWARD_GRANT_VIEW",
    "FINANCE_DEPOSIT_VIEW",
    "GATEWAY_PAYMENT_VIEW",
    "GATEWAY_PROVIDER_VIEW",
    "GATEWAY_RECEIVING_ACCOUNT_VIEW",
    "GATEWAY_DEVICE_VIEW",
    "GATEWAY_DEVICE_ENROLL",
    "GATEWAY_EXCEPTION_REVIEW",
    "GATEWAY_RECONCILIATION_VIEW",
    "NOTIFICATION_VIEW",
    "REPORT_VIEW",
    "ADMIN_ROLE_VIEW",
  ],
  status: "ACTIVE",
  preferredLanguage: "am",
  createdAt: "2026-11-01T00:00:00Z",
  updatedAt: "2026-11-01T00:00:00Z",
};

const supportUser: TestUser = {
  ...adminUser,
  id: 9202,
  staffRoles: ["CUSTOMER_SUPPORT"],
  effectivePermissions: ["DASHBOARD_VIEW", "SUPPORT_TICKET_VIEW", "REWARD_GRANT_VIEW"],
  preferredLanguage: "en",
};

const gatewaySections = [
  { path: "/payment-gateways/overview", label: "አጠቃላይ እይታ" },
  { path: "/payment-gateways/providers", label: "የክፍያ አቅራቢዎች" },
  { path: "/payment-gateways/receiving-accounts", label: "የመቀበያ ሂሳቦች" },
  { path: "/payment-gateways/devices", label: "የጌትዌይ መሳሪያዎች" },
  { path: "/payment-gateways/payments", label: "የተቀበሉ ክፍያዎች" },
  { path: "/payment-gateways/unmatched", label: "ያልተዛመዱ ክፍያዎች" },
  { path: "/payment-gateways/exceptions", label: "የማረጋገጫ ልዩ ሁኔታዎች" },
  { path: "/payment-gateways/reconciliation", label: "ማስታረቅ" },
  { path: "/payment-gateways/settings", label: "ቅንብሮች" },
] as const;
const devicesSection = gatewaySections[3];
const paymentsSection = gatewaySections[4];
const settingsSection = gatewaySections[8];
const navigationGroups = [
  "Game Operations",
  "Players & Support",
  "Finance",
  "Payment Gateways",
  "Notifications",
  "Reports & Analytics",
  "Administration",
];

const workflowDevice = {
  deviceIdentifier: "gateway-qa-01",
  displayName: "QA Front Desk",
  paymentProvider: "TELEBIRR",
  receivingBankAccountId: 31,
  assignmentVersion: 1,
  receivingSubscriptionId: null,
  singleSimAuthorized: true,
  deviceStatus: "ACTIVE",
  credentialStatus: "ACTIVE",
  healthStatus: "ONLINE",
  applicationVersion: "1.2.3",
  reportedParserVersion: "telebirr-incoming-template-v3",
  lastHeartbeatAt: "2026-11-02T10:00:00Z",
  lastSuccessfulEventDeliveryAt: null,
  pendingEventCount: 0,
  smsPermissionAvailable: true,
  paymentUploadStalled: false,
  registeredAt: "2026-11-02T09:00:00Z",
  revokedAt: null,
};

async function captureScreenshot(page: Page, testInfo: TestInfo, name: string) {
  const path = testInfo.outputPath(`${name}.png`);
  await page.screenshot({ path, fullPage: true });
  await testInfo.attach(name, { path, contentType: "image/png" });
}

async function captureNavigationScreenshot(page: Page, testInfo: TestInfo, name: string) {
  const path = testInfo.outputPath(`${name}.png`);
  await page.locator("#admin-primary-navigation").screenshot({ path });
  await testInfo.attach(name, { path, contentType: "image/png" });
}

async function prepareIsolatedAdmin(page: Page, user: TestUser, gatewayWorkflow = false) {
  await page.route("**/api/v1/**", async (route) => {
    const { pathname } = new URL(route.request().url());
    if (pathname === "/api/v1/auth/me") {
      await route.fulfill({ json: { user } });
    } else if (gatewayWorkflow && pathname === "/api/v1/admin/payment-gateway/providers") {
      await route.fulfill({ json: [{
        providerCode: "TELEBIRR",
        displayName: "Telebirr",
        gatewayEnrollmentSupported: true,
        selectableForGatewayEnrollment: true,
      }] });
    } else if (gatewayWorkflow && pathname === "/api/v1/admin/deposit-bank-accounts") {
      await route.fulfill({ json: [{
        id: 31,
        bankName: "TELEBIRR",
        paymentProviderCode: "TELEBIRR",
        maskedAccountNumber: "****0031",
        accountHolderName: "Sunset Bingo",
        currency: "ETB",
        active: true,
        playerDepositsEnabled: true,
        gatewayAssignmentEnabled: true,
      }] });
    } else if (gatewayWorkflow && pathname === "/api/v1/admin/payment-gateway/enrollments"
      && route.request().method() === "POST") {
      await route.fulfill({ json: {
        invitationIdentifier: "qa-invitation-01",
        enrollmentToken: "synthetic-one-time-token",
        paymentProvider: "TELEBIRR",
        receivingBankAccountId: 31,
        expiresAt: new Date(Date.now() + 10 * 60_000).toISOString(),
        displayName: "QA Front Desk",
        receivingSubscriptionId: null,
        singleSimAuthorized: true,
      } });
    } else if (gatewayWorkflow && pathname === "/api/v1/admin/payment-gateway/devices/gateway-qa-01/audit") {
      await route.fulfill({ json: [] });
    } else if (gatewayWorkflow && pathname === "/api/v1/admin/payment-gateway/devices/gateway-qa-01") {
      await route.fulfill({ json: {
        device: workflowDevice,
        activity: {
          receivedPaymentEvents: 2,
          matchedPayments: 1,
          unmatchedPayments: 1,
          pendingVerification: 1,
          verificationExceptions: 0,
          failedPaymentProcessing: 0,
        },
        alerts: [],
      } });
    } else if (gatewayWorkflow && pathname === "/api/v1/admin/payment-gateway/devices") {
      await route.fulfill({ json: [workflowDevice] });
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
  test("captures system administrator expanded and collapsed navigation", async ({ page }, testInfo) => {
    const adminEnglish = { ...adminUser, preferredLanguage: "en" };
    await prepareIsolatedAdmin(page, adminEnglish);
    await page.setViewportSize({ width: 1440, height: 3200 });
    await page.goto("/dashboard");
    const adminSidebar = page.locator("#admin-primary-navigation");
    await expect(adminSidebar.getByRole("link", { name: "Dashboard" })).toBeVisible();
    for (const group of navigationGroups) {
      const groupButton = adminSidebar.getByRole("button", { name: group });
      if (await groupButton.getAttribute("aria-expanded") !== "true") {
        await groupButton.click();
      }
    }
    await expect(adminSidebar.locator('a[href="/payment-gateways/providers"]')).toBeVisible();
    await expect(adminSidebar.locator('a[href="/notifications"]')).toBeVisible();
    await adminSidebar.evaluate((element) => { element.scrollTop = 0; });
    await captureNavigationScreenshot(page, testInfo, "admin-navigation-expanded");

    await page.setViewportSize({ width: 1440, height: 900 });
    await page.getByRole("button", { name: "Collapse navigation" }).click();
    await expect(page.getByRole("button", { name: "Expand navigation" })).toHaveAttribute("aria-pressed", "true");
    await captureNavigationScreenshot(page, testInfo, "admin-navigation-collapsed");
  });

  test("captures customer support navigation and enforces role visibility", async ({ page }, testInfo) => {
    await prepareIsolatedAdmin(page, supportUser);
    await page.setViewportSize({ width: 1440, height: 1200 });
    await page.goto("/dashboard");
    const supportSidebar = page.locator("#admin-primary-navigation");
    const supportGroup = supportSidebar.getByRole("button", { name: "Players & Support" });
    if (await supportGroup.getAttribute("aria-expanded") !== "true") {
      await supportGroup.click();
    }
    await expect(supportSidebar.locator('a[href="/payment-gateways/providers"]')).toHaveCount(0);
    await expect(supportSidebar.locator('a[href="/notifications"]')).toHaveCount(0);
    await expect(supportSidebar.locator('a[href="/admin-users"]')).toHaveCount(0);
    await expect(supportSidebar.locator('a[href="/wallet/promotional-reward/grants"]')).toBeVisible();
    await captureNavigationScreenshot(page, testInfo, "support-navigation-expanded");
  });

  test("captures the system administrator mobile navigation drawer", async ({ page }, testInfo) => {
    await prepareIsolatedAdmin(page, { ...adminUser, preferredLanguage: "en" });
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto("/dashboard");
    await page.getByRole("button", { name: "Open navigation" }).click();
    const mobileSidebar = page.locator("#admin-primary-navigation");
    await expect(mobileSidebar).toBeVisible();
    await expect(mobileSidebar.getByRole("link", { name: "Dashboard" })).toBeVisible();
    await mobileSidebar.getByRole("button", { name: "Game Operations" }).click();
    await mobileSidebar.getByRole("button", { name: "Players & Support" }).click();
    await expect(mobileSidebar.locator('a[href="/session-tickets"]')).toBeVisible();
    await mobileSidebar.evaluate((element) => { element.scrollTop = 0; });
    await captureNavigationScreenshot(page, testInfo, "admin-navigation-mobile");
  });

  test("supports route search, isolated filters, history, refresh, and responsive navigation", async ({ page }, testInfo) => {
    await prepareIsolatedAdmin(page, adminUser);

    const paymentsUrl = `${paymentsSection.path}?query=bank&page=2&size=50`;
    const devicesUrl = devicesSection.path;
    await page.goto(paymentsUrl);
    await expect(page).toHaveURL(paymentsUrl);
    await expect(page.getByRole("heading", { name: paymentsSection.label, exact: true })).toBeVisible();
    await expect(page).toHaveTitle(`${paymentsSection.label} | የSunset Bingo አስተዳደር`);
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
    await expect(sidebar.locator('a[href^="/payment-gateways/"]')).toHaveCount(9);

    for (const section of gatewaySections) {
      const expectedHref = section.path === paymentsSection.path
        ? `${section.path}?query=bank&page=2&size=50`
        : section.path;
      await expect(sidebar.locator(`a[href="${expectedHref}"]`)).toHaveText(section.label);
    }

    await page.getByRole("button", { name: "ገጾችን ፈልግ" }).click();
    const searchDialog = page.getByRole("dialog");
    await searchDialog.getByLabel("ገጾችን ፈልግ").fill(devicesSection.label);
    const deviceResult = searchDialog.getByRole("link", { name: new RegExp(devicesSection.label) });
    await expect(deviceResult).toBeVisible();
    await deviceResult.click();
    await expect(page).toHaveURL(devicesUrl);
    await expect(page.getByRole("heading", { name: devicesSection.label, exact: true })).toBeVisible();
    await expect(sidebar.locator(`a[href="${devicesUrl}"]`)).toHaveAttribute("aria-current", "page");

    await page.reload();
    await expect(page).toHaveURL(devicesUrl);
    await expect(page.getByRole("heading", { name: devicesSection.label, exact: true })).toBeVisible();
    await expect(sidebar.locator(`a[href="${devicesUrl}"]`)).toHaveAttribute("aria-current", "page");

    await page.goBack();
    await expect(page).toHaveURL(paymentsUrl);
    await expect(page.getByRole("heading", { name: paymentsSection.label, exact: true })).toBeVisible();
    await page.goForward();
    await expect(page).toHaveURL(devicesUrl);
    await expect(page.getByRole("heading", { name: devicesSection.label, exact: true })).toBeVisible();

    await page.getByRole("button", { name: "የአሰሳ ምናሌን አጠብብ" }).click();
    await expect(page.getByRole("button", { name: "የአሰሳ ምናሌን ዘርጋ" })).toHaveAttribute("aria-pressed", "true");
    const collapsedDeviceLink = sidebar.locator(`a[href="${devicesUrl}"]`);
    await expect(collapsedDeviceLink).toHaveAttribute("aria-current", "page");
    await collapsedDeviceLink.hover();
    await expect(page.getByRole("tooltip", { name: devicesSection.label })).toBeVisible();
    await captureScreenshot(page, testInfo, "payment-gateways-desktop-collapsed");

    await page.setViewportSize({ width: 390, height: 844 });
    await page.reload();
    await expect(page.getByRole("heading", { name: devicesSection.label, exact: true })).toBeVisible();
    await page.getByRole("button", { name: "የአሰሳ ምናሌን ክፈት" }).click();
    const mobileSidebar = page.getByRole("navigation", { name: "ዋና የአሰሳ ምናሌ" });
    await expect(mobileSidebar).toBeVisible();
    const settingsUrl = settingsSection.path;
    await expect(mobileSidebar.locator(`a[href="${devicesUrl}"]`)).toHaveAttribute("aria-current", "page");
    await mobileSidebar.locator(`a[href="${settingsUrl}"]`).click();
    await expect(page).toHaveURL(settingsUrl);
    await expect(page.getByRole("heading", { name: settingsSection.label, exact: true })).toBeVisible();
    await expect(mobileSidebar).not.toBeVisible();

    await page.getByRole("button", { name: "የአሰሳ ምናሌን ክፈት" }).click();
    await expect(mobileSidebar.getByRole("button", { name: "የክፍያ ጌትዌዮች" })).toHaveAttribute(
      "aria-expanded",
      "true",
    );
    await captureScreenshot(page, testInfo, "payment-gateways-mobile-drawer");
  });

  test("denies direct gateway-route access to a support-only user", async ({ page }) => {
    await prepareIsolatedAdmin(page, supportUser);

    for (const path of [
      ...gatewaySections.map(({ path }) => path),
      "/payment-gateways/devices/new",
      "/payment-gateways/devices/gateway-qa-01",
    ]) {
      await page.goto(path);
      await expect(page.getByRole("heading", { name: "Access denied" })).toBeVisible();
    }
    await expect(page.getByRole("button", { name: "Payment Gateways" })).toHaveCount(0);
  });

  test("completes the registration and device-details workflows", async ({ page }, testInfo) => {
    await prepareIsolatedAdmin(page, { ...adminUser, preferredLanguage: "en" }, true);
    await page.goto("/payment-gateways/devices/new");

    await expect(page.getByRole("heading", { name: "Register Gateway Device" })).toBeVisible();
    await page.getByRole("textbox", { name: "Device name" }).fill("QA Front Desk");
    await page.getByRole("combobox", { name: "Company receiving account" }).click();
    await page.getByRole("option", { name: /Sunset Bingo · \*\*\*\*0031/ }).click();
    await captureScreenshot(page, testInfo, "gateway-registration-form");

    await page.getByRole("button", { name: "Generate enrollment invitation" }).click();
    await expect(page.getByLabel("Enrollment token")).toHaveValue("synthetic-one-time-token");
    await expect(page.getByText("Invitation created. The device is awaiting enrollment.")).toBeVisible();
    expect(await page.evaluate(() => sessionStorage.getItem("bingo-admin:gateway-invitation-request-key"))).toBeNull();

    await page.getByRole("button", { name: /Back to Gateway Devices/ }).click();
    await page.getByRole("link", { name: "QA Front Desk" }).click();
    await expect(page.getByRole("heading", { name: "QA Front Desk" })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Payment activity" })).toBeVisible();
    await expect(page.getByText("Unknown", { exact: true }).first()).toBeVisible();
    await captureScreenshot(page, testInfo, "gateway-device-details");
  });
});
