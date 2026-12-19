import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { prizeSettlementPolicy, updatePrizeSettlementPolicy } from "../../api/admin";
import { PrizeSettlementPolicyPage } from "./PrizeSettlementPolicyPage";

vi.mock("../../api/admin", () => ({
  prizeSettlementPolicy: vi.fn(),
  updatePrizeSettlementPolicy: vi.fn(),
}));
vi.mock("../../api/session", () => ({ useSession: () => ({ user: { id: 7, roles: ["ADMIN"] } }) }));

const policyMock = vi.mocked(prizeSettlementPolicy);
const updateMock = vi.mocked(updatePrizeSettlementPolicy);

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}><PrizeSettlementPolicyPage /></QueryClientProvider>);
}

describe("PrizeSettlementPolicyPage", () => {
  afterEach(cleanup);
  beforeEach(() => {
    vi.clearAllMocks();
    policyMock.mockResolvedValue({
      enabled: false,
      version: 2,
      updatedBy: 7,
      updatedAt: "2026-12-01T00:00:00Z",
      updateReason: "Initial pause",
    });
    updateMock.mockResolvedValue({
      enabled: true,
      version: 3,
      updatedBy: 7,
      updatedAt: "2026-12-02T00:00:00Z",
      updateReason: "Operational checks passed",
    });
  });

  it("shows paused behavior and resumes settlement with a required reason", async () => {
    renderPage();
    expect(await screen.findByText("Prize payouts are paused")).toBeInTheDocument();
    expect(screen.getByText(/authorized staff may review them/i)).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText("Change reason (required)"), {
      target: { value: "Operational checks passed" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Resume prize payouts" }));

    await waitFor(() => expect(updateMock).toHaveBeenCalledWith(true, "Operational checks passed"));
  });

  it("does not allow changing the policy without a reason", async () => {
    renderPage();
    const button = await screen.findByRole("button", { name: "Resume prize payouts" });
    expect(button).toBeDisabled();
  });
});
