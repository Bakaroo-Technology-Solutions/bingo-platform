import { mkdir, writeFile } from "node:fs/promises";
import { dirname } from "node:path";
import { expect, test } from "@playwright/test";

const playerName = "LongPlayerNameWithoutBreaks_".repeat(5);

test("keeps the player table scroll inside its container at mobile widths in all supported languages", async ({ page }, testInfo) => {
  const mutationMethods: string[] = [];
  const responsiveMeasurements: Array<{
    language: "en" | "am" | "ti";
    viewportWidth: number;
    documentWidth: number;
    bodyWidth: number;
    tableContainerClientWidth: number;
    tableContainerScrollWidth: number;
  }> = [];
  page.on("request", (request) => {
    if (request.url().includes("/api/") && !["GET", "HEAD"].includes(request.method())) {
      mutationMethods.push(request.method());
    }
  });
  const accountState = { preferredLanguage: "en" };
  await page.route("**/api/v1/**", async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === "/api/v1/auth/me") {
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({
          user: {
            id: 1,
            displayName: "QA Admin",
            phoneNumber: "251911000001",
            roles: ["ADMIN"],
            status: "ACTIVE",
            createdAt: "2026-11-03T00:00:00Z",
            updatedAt: "2026-11-03T00:00:00Z",
            preferredLanguage: accountState.preferredLanguage,
          },
        }),
      });
      return;
    }
    if (path === "/api/v1/me/preferences" && route.request().method() === "PUT") {
      const body = route.request().postDataJSON() as { preferredLanguage?: string };
      accountState.preferredLanguage =
        body?.preferredLanguage === "am" || body?.preferredLanguage === "ti"
          ? body.preferredLanguage
          : "en";
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({
          user: {
            id: 1,
            displayName: "QA Admin",
            phoneNumber: "251911000001",
            roles: ["ADMIN"],
            status: "ACTIVE",
            createdAt: "2026-11-03T00:00:00Z",
            updatedAt: "2026-11-03T00:00:00Z",
            preferredLanguage: accountState.preferredLanguage,
          },
        }),
      });
      return;
    }
    if (path === "/api/v1/admin/players") {
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({
          content: [{
            id: 2,
            displayName: playerName,
            normalizedPhone: "251911000002",
            roles: ["PLAYER"],
            status: "ACTIVE",
            createdAt: "2026-11-01T00:00:00Z",
            updatedAt: "2026-11-01T00:00:00Z",
            walletTransactionCount: 123,
            depositClaimCount: 45,
            supportTicketCount: 6,
          }],
          page: 0,
          size: 20,
          totalElements: 1,
          totalPages: 1,
          first: true,
          last: true,
        }),
      });
      return;
    }
    if (path === "/api/v1/admin/game-policy/prize-credit-control") {
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({
          creditingEnabled: false,
          version: 2,
          updatedBy: 1,
          updatedAt: "2026-12-01T00:00:00Z",
          updateReason: "Operational review",
        }),
      });
      return;
    }
    await route.fulfill({ status: 404, contentType: "application/json", body: "{}" });
  });
  await page.addInitScript(() => {
    sessionStorage.setItem("bingo-admin-session", JSON.stringify({
      accessToken: "responsive-test-token",
      tokenType: "Bearer",
      user: {
        id: 1,
        displayName: "QA Admin",
        phoneNumber: "251911000001",
        roles: ["ADMIN"],
        status: "ACTIVE",
        createdAt: "2026-11-03T00:00:00Z",
        updatedAt: "2026-11-03T00:00:00Z",
      },
    }));
  });
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/players");
  await expect(page.locator("main").getByText("Players", { exact: true }).first()).toBeVisible();
  await expect(page.getByText(playerName)).toBeVisible();

  const pageTitles = {
    en: "Players",
    am: "ተጫዋቾች",
    ti: "ተጻወትቲ",
  } as const;
  const saveLabels = { am: "አስቀምጥ", ti: "ዓቅብ" } as const;
  const savedMessages = {
    am: "የቋንቋ ምርጫዎ ተቀምጧል።",
    ti: "ምርጫ ቋንቋኻ ተዓቂቡ ኣሎ።",
  } as const;
  const expectPageTitle = (title: string) =>
    expect(page.locator("main").getByText(title, { exact: true }).first()).toBeVisible();

  for (const language of ["en", "am", "ti"] as const) {
    if (language !== "en") {
      // Change the saved preference through Profile → Preferences at mobile width.
      await page.goto("/profile");
      await page.locator("#profile-language-select").click();
      await page.getByRole("option", {
        name: language === "am" ? "አማርኛ" : "ትግርኛ",
      }).click();
      await page.getByRole("button", { name: saveLabels[language], exact: true }).click();
      await expect(page.getByText(savedMessages[language])).toBeVisible();
      await expect.poll(() => page.evaluate(() => {
        const session = window.sessionStorage.getItem("bingo-admin-session");
        return session ? (JSON.parse(session) as { user?: { preferredLanguage?: string } }).user?.preferredLanguage : null;
      })).toBe(language);
      await page.goto("/players");
      await expectPageTitle(pageTitles[language]);
      await page.reload();
      await expect(page.getByText(playerName)).toBeVisible();
    }
    await expectPageTitle(pageTitles[language]);

    for (const width of [360, 390]) {
      await page.setViewportSize({ width, height: 844 });
      const measurements = await page.evaluate(() => {
        const table = document.querySelector("table");
        const tableContainer = table?.parentElement;
        return {
          viewportWidth: window.innerWidth,
          documentWidth: document.documentElement.scrollWidth,
          bodyWidth: document.body.scrollWidth,
          tableContainerClientWidth: tableContainer?.clientWidth ?? 0,
          tableContainerScrollWidth: tableContainer?.scrollWidth ?? 0,
        };
      });
      responsiveMeasurements.push({ language, ...measurements });
      expect(measurements.documentWidth, `${language} at ${width}px`).toBe(width);
      expect(measurements.bodyWidth, `${language} at ${width}px`).toBe(width);
      expect(measurements.tableContainerScrollWidth, `${language} at ${width}px`).toBeGreaterThan(
        measurements.tableContainerClientWidth,
      );
    }

    if (language === "am") {
      await page.goto("/finance/prize-credit-control");
      await expect(page.getByRole("heading", {
        name: "የሽልማት ክሬዲት ቁጥጥር",
        exact: true,
      })).toBeVisible();
      await expect(page.getByText(
        "ጥያቄዎች ይታያሉ እና ሊከለከሉ ይችላሉ፤ ክሬዲቶች ሲታገዱ ግን ሊጸድቁ አይችሉም። እንደገና ማስጀመር ጥያቄዎችን በራስ-ሰር አያጸድቅም ወይም የታሪክ ሽልማቶችን ክሬዲት አያደርግም።",
      )).toBeVisible();

      for (const width of [360, 390]) {
        await page.setViewportSize({ width, height: 844 });
        const measurements = await page.evaluate(() => ({
          viewportWidth: window.innerWidth,
          documentWidth: document.documentElement.scrollWidth,
          bodyWidth: document.body.scrollWidth,
        }));
        expect(measurements.documentWidth, `Amharic prize control at ${width}px`).toBe(width);
        expect(measurements.bodyWidth, `Amharic prize control at ${width}px`).toBe(width);
      }
    }
  }

  // The only mutation is the explicit language preference save.
  expect(mutationMethods).toEqual(["PUT", "PUT"]);
  const evidencePath = testInfo.outputPath("player-responsive-widths.json");
  await mkdir(dirname(evidencePath), { recursive: true });
  await writeFile(evidencePath, JSON.stringify(responsiveMeasurements, null, 2), "utf8");
});
