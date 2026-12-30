import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  activatePrivateGamePolicy,
  createPrivateGamePolicy,
  deactivatePrivateGamePolicy,
  privateGamePolicyHistory,
} from "../../api/admin";
import { PrivateGamePolicyPage } from "./PrivateGamePolicyPage";

vi.mock("../../api/admin", () => ({
  activatePrivateGamePolicy: vi.fn(),
  createPrivateGamePolicy: vi.fn(),
  deactivatePrivateGamePolicy: vi.fn(),
  privateGamePolicyHistory: vi.fn(),
}));
vi.mock("../../api/session", () => ({
  useSession: () => ({ user: { id: 7, roles: [], effectivePermissions: ["GAME_POLICY_MANAGE"] } }),
  hasPermission: (user: { effectivePermissions?: string[] }, permission: string) =>
    user.effectivePermissions?.includes(permission) === true,
}));

const historyMock = vi.mocked(privateGamePolicyHistory);
const createMock = vi.mocked(createPrivateGamePolicy);
const activateMock = vi.mocked(activatePrivateGamePolicy);
const deactivateMock = vi.mocked(deactivatePrivateGamePolicy);
const policies = [
  {
    id: 2,
    winnerPayoutPercentage: "70.00",
    minimumPlatformFee: "4.00",
    status: "DRAFT" as const,
    version: 0,
    reason: "New game economics",
    createdAt: "2026-12-02T00:00:00Z",
    activatedAt: null,
  },
  {
    id: 1,
    winnerPayoutPercentage: "80.00",
    minimumPlatformFee: "5.00",
    status: "ACTIVE" as const,
    version: 1,
    reason: "Initial private game policy",
    createdAt: "2026-12-01T00:00:00Z",
    activatedAt: "2026-12-01T00:00:00Z",
  },
  {
    id: 0,
    winnerPayoutPercentage: "65.00",
    minimumPlatformFee: "3.00",
    status: "INACTIVE" as const,
    version: 4,
    reason: "Older policy",
    createdAt: "2026-11-30T00:00:00Z",
    activatedAt: "2026-11-30T00:00:00Z",
  },
];
const history = {
  content: policies,
  page: 0,
  size: 20,
  totalElements: 3,
  totalPages: 1,
  first: true,
  last: true,
};

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}><PrivateGamePolicyPage /></QueryClientProvider>);
}

describe("PrivateGamePolicyPage", () => {
  afterEach(cleanup);
  beforeEach(() => {
    vi.clearAllMocks();
    historyMock.mockResolvedValue(history);
    createMock.mockResolvedValue(policies[0]);
    activateMock.mockResolvedValue({ ...policies[0], status: "ACTIVE", version: 1 });
    deactivateMock.mockResolvedValue({ ...policies[1], status: "INACTIVE", version: 2 });
  });

  it("creates a draft and shows policy lifecycle states", async () => {
    renderPage();
    const percentage = await screen.findByLabelText("Winner payout (%)");
    const fee = screen.getByLabelText("Minimum platform fee (ETB)");
    await waitFor(() => {
      expect(percentage).toHaveValue("80.00");
      expect(fee).toHaveValue("5.00");
    });
    expect(await screen.findByRole("heading", { name: "Create draft" })).toBeVisible();
    expect(await screen.findByRole("heading", { name: "Policies" })).toBeVisible();
    expect(screen.getByText("New game economics")).toBeVisible();
    expect(screen.getByText("Initial private game policy")).toBeVisible();
    expect(screen.getByText("Older policy")).toBeVisible();
    expect(screen.getByText("DRAFT")).toBeVisible();
    expect(screen.getByText("ACTIVE")).toBeVisible();
    expect(screen.getByText("INACTIVE")).toBeVisible();
    expect(screen.getAllByRole("button", { name: "Activate" })).toHaveLength(2);
    expect(screen.getByRole("button", { name: "Deactivate" })).toBeVisible();

    fireEvent.change(percentage, { target: { value: "75" } });
    fireEvent.change(fee, { target: { value: "4.5" } });
    fireEvent.change(screen.getByLabelText("Change reason (required)"), {
      target: { value: "Adjust private game economics" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Create draft" }));

    await waitFor(() => expect(createMock).toHaveBeenCalledWith(
      "75",
      "4.5",
      "Adjust private game economics",
      expect.any(String),
    ));
  });

  it("activates drafts and inactive policies", async () => {
    renderPage();
    await screen.findByText("Older policy");
    const inactiveRow = screen.getByText("Older policy").closest("tr");
    expect(inactiveRow).not.toBeNull();
    fireEvent.click(inactiveRow!.querySelector("button")!);

    await waitFor(() => expect(activateMock).toHaveBeenCalledWith(0, 4, expect.any(String)));
  });

  it("deactivates the active policy", async () => {
    renderPage();
    await screen.findByText("Initial private game policy");
    fireEvent.click(screen.getByRole("button", { name: "Deactivate" }));

    await waitFor(() => expect(deactivateMock).toHaveBeenCalledWith(1, 1, expect.any(String)));
  });
});
