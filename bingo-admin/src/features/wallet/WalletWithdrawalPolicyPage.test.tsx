import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  currentWalletWithdrawalPolicy,
  saveWalletWithdrawalPolicy,
  setWalletWithdrawalPolicyStatus,
  walletWithdrawalPolicyHistory,
} from "../../api/admin";
import { WalletWithdrawalPolicyPage } from "./WalletWithdrawalPolicyPage";

vi.mock("../../api/admin", () => ({
  currentWalletWithdrawalPolicy: vi.fn(),
  saveWalletWithdrawalPolicy: vi.fn(),
  setWalletWithdrawalPolicyStatus: vi.fn(),
  walletWithdrawalPolicyHistory: vi.fn(),
}));

const currentPolicyMock = vi.mocked(currentWalletWithdrawalPolicy);
const savePolicyMock = vi.mocked(saveWalletWithdrawalPolicy);
const policyStatusMock = vi.mocked(setWalletWithdrawalPolicyStatus);
const policyHistoryMock = vi.mocked(walletWithdrawalPolicyHistory);

function renderPage() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <WalletWithdrawalPolicyPage />
    </QueryClientProvider>,
  );
}

describe("WalletWithdrawalPolicyPage", () => {
  afterEach(cleanup);

  beforeEach(() => {
    vi.clearAllMocks();
    currentPolicyMock.mockResolvedValue({
      id: null,
      enabled: true,
      minimumAmount: "500.00",
      maximumAmount: "100000.00",
      dailyAmountLimit: "10000.00",
      dailyRequestLimit: 5,
      currency: "ETB",
      effectiveFrom: "1970-01-01T00:00:00Z",
      effectiveUntil: null,
      changedByUserId: null,
      reason: "Deployment fallback policy",
      createdAt: "2026-12-01T00:00:00Z",
      updatedAt: "2026-12-01T00:00:00Z",
      activeNow: true,
    });
    savePolicyMock.mockResolvedValue({
      id: 1,
      enabled: true,
      minimumAmount: "750.00",
      maximumAmount: "120000.00",
      dailyAmountLimit: "10000.00",
      dailyRequestLimit: 5,
      currency: "ETB",
      effectiveFrom: "2026-12-06T00:00:00Z",
      effectiveUntil: null,
      changedByUserId: 1,
      reason: null,
      createdAt: "2026-12-06T00:00:00Z",
      updatedAt: "2026-12-06T00:00:00Z",
      activeNow: true,
    });
    policyStatusMock.mockResolvedValue({
      id: 1,
      enabled: true,
      minimumAmount: "500.00",
      maximumAmount: "100000.00",
      dailyAmountLimit: "10000.00",
      dailyRequestLimit: 5,
      currency: "ETB",
      effectiveFrom: "2026-12-01T00:00:00Z",
      effectiveUntil: null,
      changedByUserId: 1,
      reason: null,
      createdAt: "2026-12-01T00:00:00Z",
      updatedAt: "2026-12-01T00:00:00Z",
      activeNow: true,
    });
    policyHistoryMock.mockResolvedValue({
      content: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    });
  });

  it("uses the effective deployment limits as admin defaults and allows editing them", async () => {
    renderPage();

    const minimum = await screen.findByLabelText("Minimum withdrawal (ETB)");
    const maximum = screen.getByLabelText("Maximum withdrawal (ETB)");
    expect(minimum).toHaveValue("500.00");
    expect(maximum).toHaveValue("100000.00");

    fireEvent.change(minimum, { target: { value: "750" } });
    fireEvent.change(maximum, { target: { value: "120000" } });
    fireEvent.click(screen.getByRole("button", { name: "Save policy" }));

    await waitFor(() =>     expect(savePolicyMock).toHaveBeenCalledWith(
      expect.objectContaining({ minimumAmount: "750", maximumAmount: "120000" }),
      expect.any(String),
    ));
  });
});
