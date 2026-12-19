import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { scheduledProcesses, updateScheduledProcess } from "../../api/admin";
import { ScheduledProcessesPage } from "./ScheduledProcessesPage";

vi.mock("../../api/admin", () => ({
  scheduledProcesses: vi.fn(),
  updateScheduledProcess: vi.fn(),
}));

const response = {
  generatedAt: "2026-03-01T10:00:00Z",
  processes: [
    {
      id: "game-draw-sweep",
      name: "Scheduled game starts, automatic draws, and automatic claims",
      enabled: true,
      adminControllable: false,
      status: "HEALTHY" as const,
      intervalMillis: 1000,
      nextExpectedAt: "2026-03-01T10:00:01Z",
      startedAt: "2026-03-01T09:59:59Z",
      completedAt: "2026-03-01T10:00:00Z",
      lastSucceededAt: "2026-03-01T10:00:00Z",
      lastFailedAt: null,
      lastFailure: null,
      durationMillis: 20,
      recordsProcessed: 2,
      backlog: 0,
      consecutiveFailures: 0,
      updatedByUserId: null,
      configurationUpdatedAt: null,
      configurationReason: null,
    },
    {
      id: "report-artifact-cleanup",
      name: "Expired scheduled report artifact cleanup",
      enabled: true,
      adminControllable: true,
      status: "HEALTHY" as const,
      intervalMillis: 3_600_000,
      nextExpectedAt: "2026-03-01T11:00:00Z",
      startedAt: "2026-03-01T10:00:00Z",
      completedAt: "2026-03-01T10:00:00Z",
      lastSucceededAt: "2026-03-01T10:00:00Z",
      lastFailedAt: null,
      lastFailure: null,
      durationMillis: 10,
      recordsProcessed: 0,
      backlog: 0,
      consecutiveFailures: 0,
      updatedByUserId: 7,
      configurationUpdatedAt: "2026-03-01T09:00:00Z",
      configurationReason: "Retention review",
    },
  ],
};

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}><ScheduledProcessesPage /></QueryClientProvider>);
}

describe("ScheduledProcessesPage", () => {
  afterEach(cleanup);
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(scheduledProcesses).mockResolvedValue(response);
    vi.mocked(updateScheduledProcess).mockResolvedValue({
      processId: "report-artifact-cleanup",
      enabled: false,
      version: 2,
      updatedByUserId: 7,
      updatedAt: "2026-03-01T10:00:00Z",
      reason: "Pause retention cleanup",
    });
  });

  it("shows operational metrics and prevents control of live game processing", async () => {
    renderPage();

    expect(await screen.findByText("Scheduled game starts, automatic draws, and automatic claims")).toBeVisible();
    expect(screen.getByText("Backlog")).toBeVisible();
    expect(screen.getByText("Consecutive failures")).toBeVisible();
    expect(screen.getByText("20 ms")).toBeVisible();
    expect(screen.getByText("Managed by backend configuration")).toBeVisible();
    expect(screen.getByText(/Reason: Retention review/)).toBeVisible();
    expect(screen.getByRole("checkbox", { name: "Enable report artifact cleanup" })).toBeDisabled();
  });

  it("requires a reason and sends an audited cleanup control change", async () => {
    renderPage();
    const cleanupSwitch = await screen.findByRole("checkbox", { name: "Enable report artifact cleanup" });
    expect(cleanupSwitch).toBeDisabled();
    fireEvent.change(screen.getByLabelText("Change reason (required)"), {
      target: { value: "Pause retention cleanup" },
    });
    expect(cleanupSwitch).toBeEnabled();
    fireEvent.click(cleanupSwitch);

    await waitFor(() => expect(updateScheduledProcess).toHaveBeenCalledWith(
      "report-artifact-cleanup",
      { enabled: false, reason: "Pause retention cleanup" },
    ));
  });
});
