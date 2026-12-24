import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter } from "react-router-dom";
import { ReportsPage } from "./ReportsPage";
import i18n from "../../i18n";
import { clearSession, writeSession } from "../../api/session";

const reportMocks = vi.hoisted(() => ({ reportingCatalog: vi.fn(), executeReport: vi.fn(), exportReport: vi.fn(),
  savedReportConfigurations: vi.fn(), scheduledReportConfigurations: vi.fn(), saveReportConfiguration: vi.fn(), saveScheduledReport: vi.fn(),
  deleteReportConfiguration: vi.fn(), deleteScheduledReport: vi.fn(), duplicateReportConfiguration: vi.fn(), executeSavedReport: vi.fn(),
  runScheduledReport: vi.fn(), scheduledReportHistory: vi.fn(), setScheduledReportEnabled: vi.fn(), downloadScheduledReport: vi.fn() }));
vi.mock("../../api/admin", () => reportMocks);

function createWrapper({ children, initialEntries = ["/reports"] }: { children: React.ReactNode; initialEntries?: string[] }) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return <MemoryRouter initialEntries={initialEntries}><QueryClientProvider client={queryClient}>{children}</QueryClientProvider></MemoryRouter>;
}

const catalog = [{
  id: "support-ticket-activity", name: "Support ticket activity", description: "Support queue activity and outcomes.", category: "SUPPORT",
  columns: [{ key: "id", label: "ID", dataType: "INTEGER", sensitive: false }, { key: "status", label: "Status", dataType: "ENUM", sensitive: false }],
  filters: [{ key: "query", label: "Query", dataType: "STRING", required: false, allowedValues: [] }, { key: "status", label: "Status", dataType: "ENUM", required: false, allowedValues: ["OPEN", "CLOSED"] }],
  supportedDateFields: ["createdAt"], summaryMetrics: [{ key: "rowCount", label: "Rows", dataType: "INTEGER" }],
  sortableColumns: ["createdAt", "status"], groupableColumns: [], exportFormats: ["CSV"], drillDownTemplate: null,
  executable: true, maximumPeriodDays: 366, maximumPageSize: 100,
}, {
  id: "admin-audit-activity", name: "Admin audit activity", description: "Recorded administrative actions.", category: "SECURITY",
  columns: [{ key: "id", label: "ID", dataType: "INTEGER", sensitive: false }], filters: [], supportedDateFields: ["createdAt"], summaryMetrics: [],
  sortableColumns: ["createdAt"], groupableColumns: [], exportFormats: [], drillDownTemplate: null, executable: false, maximumPeriodDays: 366, maximumPageSize: 100,
}];

describe("ReportsPage", () => {
  afterEach(() => { cleanup(); clearSession(); localStorage.clear(); });
  beforeEach(async () => {
    await i18n.changeLanguage("en"); vi.clearAllMocks();
    writeSession({ accessToken: "token", tokenType: "Bearer", user: { id: 1, displayName: "Admin", email: null, phoneNumber: null, roles: ["ADMIN"], effectivePermissions: ["REPORT_VIEW", "REPORT_EXPORT", "REPORT_SCHEDULE_MANAGE"], status: "ACTIVE", createdAt: "2026-01-01T00:00:00Z", updatedAt: "2026-01-01T00:00:00Z" } });
    reportMocks.reportingCatalog.mockResolvedValue(catalog);
    reportMocks.executeReport.mockResolvedValue({ reportId: catalog[0].id, generatedAt: "2026-11-05T08:00:00Z", reportingTimezone: "UTC", page: 0, pageSize: 25, totalRows: 1, executionTimeMillis: 15, summary: { rowCount: 1 }, rows: [{ id: 21, status: "OPEN" }] });
    reportMocks.exportReport.mockResolvedValue(new Blob(["csv"]));
    reportMocks.savedReportConfigurations.mockResolvedValue([]);
    reportMocks.scheduledReportConfigurations.mockResolvedValue([]);
    reportMocks.scheduledReportHistory.mockResolvedValue([]);
  });

  it("loads authorized catalog metadata and executes a report through the shared API", async () => {
    const user = userEvent.setup(); render(<ReportsPage />, { wrapper: createWrapper });
    expect(await screen.findByRole("heading", { name: "Reports & Analytics", level: 1 })).toBeInTheDocument();
    expect(await screen.findByRole("heading", { name: "Support ticket activity", level: 5 })).toBeInTheDocument();
    expect(reportMocks.reportingCatalog).toHaveBeenCalledOnce();
    await user.click(screen.getByRole("button", { name: "Run report" }));
    expect(await screen.findByText("OPEN")).toBeInTheDocument();
    expect(reportMocks.executeReport).toHaveBeenCalledWith("support-ticket-activity", expect.objectContaining({ page: 0, pageSize: 25, timezone: expect.any(String), filters: {} }), expect.any(AbortSignal));
    expect(screen.getByText("1", { selector: "h5" })).toBeInTheDocument();
  });

  it("keeps the existing reports route as the catalog landing page", async () => {
    render(<ReportsPage />, { wrapper: createWrapper });
    expect(await screen.findByRole("heading", { name: "Report catalog" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Reports & Analytics", level: 1 })).toBeInTheDocument();
  });

  it("shows saved reports as a dedicated management view without duplicating the catalog", async () => {
    render(<ReportsPage />, { wrapper: (props) => createWrapper({ ...props, initialEntries: ["/reports/saved"] }) });
    expect(await screen.findByRole("heading", { name: "Saved Reports", level: 1 })).toBeInTheDocument();
    expect(await screen.findByRole("heading", { name: "Saved configurations" })).toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: "Report catalog" })).not.toBeInTheDocument();
  });

  it("shows scheduled report management on its dedicated route", async () => {
    render(<ReportsPage />, { wrapper: (props) => createWrapper({ ...props, initialEntries: ["/reports/scheduled"] }) });
    expect(await screen.findByRole("heading", { name: "Scheduled Reports", level: 1 })).toBeInTheDocument();
    expect(await screen.findByRole("heading", { name: "Create schedule" })).toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: "Report catalog" })).not.toBeInTheDocument();
  });

  it("supports catalog search and category filtering", async () => {
    const user = userEvent.setup(); render(<ReportsPage />, { wrapper: createWrapper });
    await screen.findByText("Recorded administrative actions.");
    await user.type(screen.getByRole("textbox", { name: "Search reports" }), "audit");
    expect(screen.getByText("Admin audit activity")).toBeInTheDocument();
    expect(screen.getAllByText("Support queue activity and outcomes.")).toHaveLength(1);
  });

  it("renders a clear unavailable state for catalog reports without an executor", async () => {
    const user = userEvent.setup(); render(<ReportsPage />, { wrapper: createWrapper });
    await screen.findByText("Recorded administrative actions.");
    await user.click(screen.getByRole("button", { name: /Admin audit activity/ }));
    expect(screen.getByText("Catalog only · runner unavailable")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Run report" })).not.toBeInTheDocument();
  });

  it("shows retry feedback after report execution errors", async () => {
    const user = userEvent.setup(); reportMocks.executeReport.mockRejectedValue(new Error("backend unavailable"));
    render(<ReportsPage />, { wrapper: createWrapper });
    await user.click(await screen.findByRole("button", { name: "Run report" }));
    await waitFor(() => expect(reportMocks.executeReport).toHaveBeenCalled());
    expect(await screen.findByRole("button", { name: "Retry" }, { timeout: 5000 })).toBeInTheDocument();
  });
});
