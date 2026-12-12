import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { privateGamePolicy, updatePrivateGamePolicy } from "../../api/admin";
import { PrivateGamePolicyPage } from "./PrivateGamePolicyPage";

vi.mock("../../api/admin", () => ({
  privateGamePolicy: vi.fn(),
  updatePrivateGamePolicy: vi.fn(),
}));
vi.mock("../../api/session", () => ({ useSession: () => ({ user: { id: 7, roles: ["ADMIN"] } }) }));

const policyMock = vi.mocked(privateGamePolicy);
const updateMock = vi.mocked(updatePrivateGamePolicy);
const policy = {
  winnerPayoutPercentage: "80.00",
  minimumPlatformFee: "5.00",
  version: 3,
  reason: "Initial private game policy",
  changedByUserId: null,
  changedAt: "2026-12-01T00:00:00Z",
};

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}><PrivateGamePolicyPage /></QueryClientProvider>);
}

describe("PrivateGamePolicyPage", () => {
  afterEach(cleanup);
  beforeEach(() => {
    vi.clearAllMocks();
    policyMock.mockResolvedValue(policy);
    updateMock.mockResolvedValue({ ...policy, winnerPayoutPercentage: "75.00", version: 4 });
  });

  it("shows current defaults and saves a validated, versioned policy change", async () => {
    renderPage();
    const percentage = await screen.findByLabelText("Winner payout (%)");
    const fee = screen.getByLabelText("Minimum platform fee (ETB)");
    expect(percentage).toHaveValue(80);
    expect(fee).toHaveValue(5);

    fireEvent.change(percentage, { target: { value: "75" } });
    fireEvent.change(fee, { target: { value: "8.5" } });
    fireEvent.change(screen.getByLabelText("Change reason (required)"), {
      target: { value: "Adjust private game economics" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Save policy" }));

    await waitFor(() => expect(updateMock).toHaveBeenCalledWith(
      75,
      8.5,
      "Adjust private game economics",
      3,
      expect.any(String),
    ));
  });
});
