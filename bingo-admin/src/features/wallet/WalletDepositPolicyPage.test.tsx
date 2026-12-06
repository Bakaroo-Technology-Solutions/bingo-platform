import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { currentWalletDepositPolicy, saveWalletDepositPolicy, walletDepositPolicyHistory } from "../../api/admin";
import { WalletDepositPolicyPage } from "./WalletDepositPolicyPage";

vi.mock("../../api/admin", () => ({
  currentWalletDepositPolicy: vi.fn(),
  saveWalletDepositPolicy: vi.fn(),
  walletDepositPolicyHistory: vi.fn(),
}));

const currentPolicyMock = vi.mocked(currentWalletDepositPolicy);
const savePolicyMock = vi.mocked(saveWalletDepositPolicy);
const policyHistoryMock = vi.mocked(walletDepositPolicyHistory);

function renderPage() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <WalletDepositPolicyPage />
    </QueryClientProvider>,
  );
}

describe("WalletDepositPolicyPage", () => {
  afterEach(cleanup);

  beforeEach(() => {
    vi.clearAllMocks();
    currentPolicyMock.mockResolvedValue({
      id: null,
      maximumAmount: "10000.00",
      currency: "ETB",
      effectiveFrom: null,
      changedByUserId: null,
      reason: null,
      createdAt: null,
      updatedAt: null,
      deploymentFallback: true,
    });
    savePolicyMock.mockResolvedValue({
      id: 1,
      maximumAmount: "25000.00",
      currency: "ETB",
      effectiveFrom: "2026-12-06T00:00:00Z",
      changedByUserId: 1,
      reason: "Increase limit",
      createdAt: "2026-12-06T00:00:00Z",
      updatedAt: "2026-12-06T00:00:00Z",
      deploymentFallback: false,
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

  it("uses the deployment fallback and allows an administrator to update the deposit maximum", async () => {
    renderPage();

    const maximum = await screen.findByLabelText("Maximum deposit (ETB)");
    expect(maximum).toHaveValue("10000.00");

    fireEvent.change(maximum, { target: { value: "25000.00" } });
    fireEvent.change(screen.getByLabelText("Reason"), { target: { value: "Increase limit" } });
    fireEvent.click(screen.getByRole("button", { name: "Save policy" }));

    await waitFor(() => expect(savePolicyMock).toHaveBeenCalledWith(
      { maximumAmount: "25000.00", reason: "Increase limit" },
      expect.any(String),
    ));
  });

  it("retries the exact decimal string with the original idempotency key", async () => {
    savePolicyMock.mockRejectedValueOnce(new Error("Request timed out"));
    renderPage();

    const maximum = await screen.findByLabelText("Maximum deposit (ETB)");
    fireEvent.change(maximum, { target: { value: "99999999999999999.99" } });
    fireEvent.change(screen.getByLabelText("Reason"), { target: { value: "Increase limit" } });
    fireEvent.click(screen.getByRole("button", { name: "Save policy" }));

    await waitFor(() => expect(savePolicyMock).toHaveBeenCalledTimes(1));
    const request = { maximumAmount: "99999999999999999.99", reason: "Increase limit" };
    const idempotencyKey = savePolicyMock.mock.calls[0][1];
    await screen.findByRole("button", { name: "Retry same request" });
    expect(maximum).toBeDisabled();
    expect(screen.getByLabelText("Reason")).toBeDisabled();

    fireEvent.click(screen.getByRole("button", { name: "Retry same request" }));
    await waitFor(() => expect(savePolicyMock).toHaveBeenCalledTimes(2));
    expect(savePolicyMock).toHaveBeenNthCalledWith(2, request, idempotencyKey);
  });
});
