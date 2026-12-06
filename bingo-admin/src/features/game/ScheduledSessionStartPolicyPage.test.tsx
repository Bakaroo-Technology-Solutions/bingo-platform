import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { scheduledSessionStartPolicy, updateScheduledSessionStartPolicy } from "../../api/admin";
import { ScheduledSessionStartPolicyPage } from "./ScheduledSessionStartPolicyPage";

vi.mock("../../api/admin", () => ({
  scheduledSessionStartPolicy: vi.fn(),
  updateScheduledSessionStartPolicy: vi.fn(),
}));
vi.mock("../../api/session", () => ({ useSession: () => ({ user: { id: 7, roles: ["ADMIN"] } }) }));

const policyMock = vi.mocked(scheduledSessionStartPolicy);
const updateMock = vi.mocked(updateScheduledSessionStartPolicy);
const policy = {
  gracePeriodMinutes: 15,
  version: 3,
  reason: "Initial grace period",
  changedByUserId: null,
  changedAt: "2026-12-01T00:00:00Z",
};

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}><ScheduledSessionStartPolicyPage /></QueryClientProvider>);
}

describe("ScheduledSessionStartPolicyPage", () => {
  afterEach(cleanup);
  beforeEach(() => {
    vi.clearAllMocks();
    policyMock.mockResolvedValue(policy);
    updateMock.mockResolvedValue({ ...policy, gracePeriodMinutes: 30, version: 4 });
  });

  it("shows the current grace period and saves a validated change with its version", async () => {
    renderPage();
    const gracePeriod = await screen.findByLabelText("Grace period in minutes");
    expect(gracePeriod).toHaveValue(15);

    fireEvent.change(gracePeriod, { target: { value: "30" } });
    fireEvent.change(screen.getByLabelText("Change reason (required)"), {
      target: { value: "Allow delayed starts" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Save policy" }));

    await waitFor(() => expect(updateMock).toHaveBeenCalledWith(
      30,
      "Allow delayed starts",
      3,
      expect.any(String),
    ));
  });
});
