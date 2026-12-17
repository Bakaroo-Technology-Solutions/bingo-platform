import { expect, test } from "@playwright/test";

const report = {
  id: "support-ticket-activity",
  name: "Support ticket activity",
  description: "Support queue activity and outcomes.",
  category: "SUPPORT",
  columns: [{ key: "id", label: "ID", dataType: "INTEGER", format: null, sensitive: false, currencyField: null }, { key: "status", label: "Status", dataType: "ENUM", format: null, sensitive: false, currencyField: null }],
  filters: [{ key: "status", label: "Status", dataType: "ENUM", required: false, allowedValues: ["OPEN", "CLOSED"] }],
  supportedDateFields: ["createdAt"],
  summaryMetrics: [{ key: "rowCount", label: "Rows", description: "Filtered rows", dataType: "INTEGER" }],
  visualizations: ["TABLE"], sortableColumns: ["createdAt", "status"], groupableColumns: [], exportFormats: ["CSV"],
  requiredRoles: ["ADMIN"], sensitiveFields: [], drillDownTemplate: null, legacyEndpoint: "/api/v1/admin/support/tickets/report",
  executable: true, maximumPeriodDays: 366, maximumPageSize: 100, timeout: "PT30S",
};

for (const language of ["en", "am"] as const) {
  test(`report catalog, execution and responsive layout (${language})`, async ({ page }) => {
    let executions = 0;
    let exports = 0;
    await page.route("**/api/v1/**", async (route) => {
      const url = new URL(route.request().url());
      if (url.pathname === "/api/v1/auth/me") {
        await route.fulfill({ json: { user: { id: 1, displayName: "Admin", roles: ["ADMIN"], status: "ACTIVE", preferredLanguage: language } } });
      } else if (url.pathname === "/api/v1/admin/reporting/reports" && route.request().method() === "GET") {
        await route.fulfill({ json: [report] });
      } else if (url.pathname === "/api/v1/admin/reporting/saved-configurations" || url.pathname === "/api/v1/admin/reporting/schedules") {
        await route.fulfill({ json: [] });
      } else if (url.pathname.endsWith("/execute") && route.request().method() === "POST") {
        executions += 1;
        await route.fulfill({ json: { reportId: report.id, generatedAt: "2026-11-05T08:00:00Z", reportingTimezone: "UTC", page: 0, pageSize: 25, totalRows: 1, executionTimeMillis: 12, summary: { rowCount: 1 }, rows: [{ id: 17, status: "OPEN" }] } });
      } else if (url.pathname.endsWith("/export") && route.request().method() === "POST") {
        exports += 1;
        await route.fulfill({ status: 200, contentType: "text/csv", body: "id,status\r\n17,OPEN" });
      } else {
        await route.fulfill({ status: 404, json: { message: "Not found" } });
      }
    });
    await page.addInitScript(({ preferredLanguage }) => {
      sessionStorage.setItem("bingo-admin-session", JSON.stringify({ accessToken: "mock-token", tokenType: "Bearer", user: { id: 1, displayName: "Admin", roles: ["ADMIN"], status: "ACTIVE", preferredLanguage } }));
    }, { preferredLanguage: language });
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto("/reports");
    await expect(page.getByRole("heading", { name: language === "am" ? "የሪፖርት ዝርዝር" : "Report catalog" })).toBeVisible();
    await page.getByRole("button", { name: /Support ticket activity|የድጋፍ ትኬት/ }).click();
    await page.getByRole("button", { name: /Run report|ሪፖርቱን/ }).click();
    await expect(page.getByText("OPEN")).toBeVisible();
    await expect.poll(() => executions).toBe(1);
    await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
    await expect(page.getByRole("button", { name: /Export CSV|CSV/ })).toBeEnabled();
    await page.getByRole("button", { name: /Export CSV|CSV/ }).click();
    await expect.poll(() => exports).toBe(1);
  });
}
