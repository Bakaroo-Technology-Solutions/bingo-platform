import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter } from "react-router-dom";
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
      name: "Scheduled game starts and automatic draws",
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
      automaticClaimSweep: null,
    },
    {
      id: "automatic-claim-sweep",
      name: "Automatic winning claim processing and historical recovery",
      enabled: true,
      adminControllable: false,
      status: "DEGRADED" as const,
      intervalMillis: 1000,
      nextExpectedAt: "2026-03-01T10:00:01Z",
      startedAt: "2026-03-01T09:59:59Z",
      completedAt: "2026-03-01T10:00:00Z",
      lastSucceededAt: "2026-03-01T10:00:00Z",
      lastFailedAt: null,
      lastFailure: null,
      durationMillis: 33,
      recordsProcessed: 2,
      backlog: 1,
      consecutiveFailures: 1,
      updatedByUserId: null,
      configurationUpdatedAt: null,
      configurationReason: null,
      automaticClaimSweep: {
        status: "DEGRADED" as const,
        sessionsEvaluated: 4,
        successfulSessionEvaluations: 3,
        failedSessionEvaluations: 1,
        automaticClaimsCreated: 2,
        ticketsEvaluated: 10,
        eligibleClaimsAwaitingCreation: 1,
        incompleteClosedSessionSweeps: 1,
        oldestOutstandingAutomaticClaimAt: "2026-03-01T09:00:00Z",
        oldestOutstandingAutomaticClaimAgeMillis: 3_600_000,
        lastSuccessfulProcessingAt: "2026-03-01T09:59:00Z",
        processingDelayMillis: 60_000,
        durationMillis: 33,
        lastEvaluatedDrawSequence: 24,
        pendingHistoricalClaimRecoveryCount: 0,
        failedSessionCount: 1,
        persistentFailureSessionCount: 0,
        failedSessions: [{
          sessionId: 42,
          consecutiveFailures: 1,
          firstFailedAt: "2026-03-01T09:58:00Z",
          lastFailedAt: "2026-03-01T09:59:00Z",
          lastDrawSequence: 24,
          eligibleClaimsAwaitingCreation: 1,
          errorCode: "SESSION_PROCESSING_FAILED",
          description: "Automatic claim processing failed; the session will be retried.",
          durationMillis: 5,
        }],
      },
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
      automaticClaimSweep: null,
    },
  ],
};

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<MemoryRouter><QueryClientProvider client={client}><ScheduledProcessesPage /></QueryClientProvider></MemoryRouter>);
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

    expect(await screen.findByText("Scheduled game starts and automatic draws")).toBeVisible();
    expect(screen.getByText("Automatic winning claim processing and historical recovery")).toBeVisible();
    expect(screen.getByText("Backlog")).toBeVisible();
    expect(screen.getByText("Consecutive failures")).toBeVisible();
    expect(screen.getByText("20 ms")).toBeVisible();
    expect(screen.getAllByText("Managed by backend configuration")).toHaveLength(2);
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

  it("shows degraded automatic claim metrics and session drill-down", async () => {
    renderPage();
    expect((await screen.findAllByText(/Automatic claim processing/)).length).toBeGreaterThan(0);
    expect(screen.getByText(/Session #42/)).toBeVisible();
    expect(screen.getByText(/SESSION_PROCESSING_FAILED/)).toBeVisible();
  });
});
