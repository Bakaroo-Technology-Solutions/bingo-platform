import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  auditLogDetail,
  scheduledSessionStartPolicy,
  searchAuditLogs,
  updateScheduledSessionStartPolicy,
} from "../../api/admin";
import { ApiError } from "../../api/types";
import { ScheduledSessionStartPolicyPage } from "./ScheduledSessionStartPolicyPage";

vi.mock("../../api/admin", () => ({
  auditLogDetail: vi.fn(),
  scheduledSessionStartPolicy: vi.fn(),
  searchAuditLogs: vi.fn(),
  updateScheduledSessionStartPolicy: vi.fn(),
}));
vi.mock("../../api/session", () => ({
  useSession: () => ({ user: { id: 7, roles: ["ADMIN"], effectivePermissions: ["GAME_POLICY_MANAGE"] } }),
  hasPermission: (user: { effectivePermissions?: string[] }, permission: string) =>
    user.effectivePermissions?.includes(permission) === true,
}));

const policyMock = vi.mocked(scheduledSessionStartPolicy);
const historyMock = vi.mocked(searchAuditLogs);
const historyDetailMock = vi.mocked(auditLogDetail);
const updateMock = vi.mocked(updateScheduledSessionStartPolicy);
const policy = {
  gracePeriodMinutes: 15,
  minimumTicketSalesPercentage: 80,
  version: 3,
  reason: "Initial grace period",
  changedByUserId: null,
  changedAt: "2026-12-01T00:00:00Z",
};

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}><ScheduledSessionStartPolicyPage /></QueryClientProvider>);
}

function chooseReason(reason: string) {
  fireEvent.mouseDown(screen.getByRole("combobox", { name: "Change reason (required)" }));
  fireEvent.click(screen.getByRole("option", { name: reason }));
}

describe("ScheduledSessionStartPolicyPage", () => {
  afterEach(cleanup);
  beforeEach(() => {
    vi.clearAllMocks();
    policyMock.mockResolvedValue(policy);
    historyMock.mockResolvedValue({
      content: [],
      page: 0,
      size: 10,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    });
    updateMock.mockResolvedValue({
      ...policy,
      gracePeriodMinutes: 30,
      minimumTicketSalesPercentage: 75,
      version: 4,
    });
  });

  it("shows the current grace period and saves a validated change with its version", async () => {
    renderPage();
    const gracePeriod = await screen.findByLabelText("Grace period in minutes");
    const minimumSales = screen.getByLabelText("Minimum tickets sold (%)");
    await waitFor(() => {
      expect(gracePeriod).toHaveValue(15);
      expect(minimumSales).toHaveValue(80);
    });

    fireEvent.change(gracePeriod, { target: { value: "30" } });
    fireEvent.change(minimumSales, { target: { value: "75" } });
    chooseReason("Allow more time for delayed game starts");
    fireEvent.click(screen.getByRole("button", { name: "Save policy" }));

    await waitFor(() => expect(updateMock).toHaveBeenCalledWith(
      30,
      75,
      "Allow more time for delayed game starts",
      3,
      expect.any(String),
    ));
  });

  it("shows policy history with recorded before-and-after values", async () => {
    historyMock.mockResolvedValue({
      content: [{
        id: 45,
        actorUserId: 7,
        actorDisplayName: "Policy Admin",
        action: "UPDATE_SCHEDULED_SESSION_START_POLICY",
        targetType: "SCHEDULED_SESSION_START_POLICY",
        targetId: 1,
        reason: "Improve scheduler reliability",
        operationId: "policy-update-45",
        createdAt: "2026-12-10T12:00:00Z",
      }],
      page: 0,
      size: 10,
      totalElements: 1,
      totalPages: 1,
      first: true,
      last: true,
    });
    historyDetailMock.mockResolvedValue({
      id: 45,
      actorUserId: 7,
      actorDisplayName: "Policy Admin",
      action: "UPDATE_SCHEDULED_SESSION_START_POLICY",
      targetType: "SCHEDULED_SESSION_START_POLICY",
      targetId: 1,
      reason: "Improve scheduler reliability",
      operationId: "policy-update-45",
      createdAt: "2026-12-10T12:00:00Z",
      metadataJson: JSON.stringify({
        previousGracePeriodMinutes: 15,
        newGracePeriodMinutes: 30,
        previousMinimumTicketSalesPercentage: 80,
        newMinimumTicketSalesPercentage: 75,
        previousVersion: 3,
        newVersion: 4,
      }),
    });

    renderPage();

    expect(await screen.findByText("Improve scheduler reliability")).toBeInTheDocument();
    fireEvent.click(screen.getByText("Improve scheduler reliability"));

    expect(await screen.findByText("Minimum tickets sold: 80% → 75%")).toBeInTheDocument();
    expect(screen.getByText("Grace period: 15 → 30 minutes")).toBeInTheDocument();
    expect(historyMock).toHaveBeenCalledWith(0, 10, {
      action: "UPDATE_SCHEDULED_SESSION_START_POLICY",
      targetType: "SCHEDULED_SESSION_START_POLICY",
      targetId: 1,
    });
    expect(historyDetailMock).toHaveBeenCalledWith(45);
  });

  it("requires a predefined change reason before saving", async () => {
    renderPage();
    const save = await screen.findByRole("button", { name: "Save policy" });

    expect(save).toBeDisabled();
    chooseReason("Improve scheduler reliability");
    expect(save).toBeEnabled();
  });

  it.each([
    ["a lost response", new ApiError("No connection", { status: 0 })],
    ["a request timeout", new ApiError("Request timed out", { status: 408 })],
    ["a server error", new ApiError("Server error", { status: 503 })],
  ])("reuses the idempotency key after %s", async (_failure, error) => {
    updateMock.mockRejectedValueOnce(error);
    renderPage();
    const save = await screen.findByRole("button", { name: "Save policy" });

    chooseReason("Improve scheduler reliability");
    fireEvent.click(save);
    await waitFor(() => expect(updateMock).toHaveBeenCalledTimes(1));
    const firstKey = updateMock.mock.calls[0][4];

    fireEvent.click(save);
    await waitFor(() => expect(updateMock).toHaveBeenCalledTimes(2));
    expect(updateMock.mock.calls[1][4]).toBe(firstKey);
  });

  it("uses a fresh idempotency key after a definite client rejection", async () => {
    updateMock.mockRejectedValueOnce(new ApiError("Version conflict", { status: 409 }));
    renderPage();
    const save = await screen.findByRole("button", { name: "Save policy" });

    chooseReason("Align with operational requirements");
    fireEvent.click(save);
    await waitFor(() => expect(updateMock).toHaveBeenCalledTimes(1));
    const firstKey = updateMock.mock.calls[0][4];

    fireEvent.click(save);
    await waitFor(() => expect(updateMock).toHaveBeenCalledTimes(2));
    expect(updateMock.mock.calls[1][4]).not.toBe(firstKey);
  });
});
