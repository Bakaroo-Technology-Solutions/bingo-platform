import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter, Route, Routes, useParams } from "react-router-dom";
import { withdrawals, type WithdrawalResponse } from "../../api/admin";
import i18n from "../../i18n";
import { WalletWithdrawalsPage } from "./WalletWithdrawalsPage";

vi.mock("../../api/admin", () => ({
  withdrawals: vi.fn(),
}));

const withdrawalsMock = vi.mocked(withdrawals);

function withdrawal(
  status: string,
  overrides: Partial<WithdrawalResponse> = {},
): WithdrawalResponse {
  return {
    id: 41,
    operationId: "withdrawal-operation-41",
    playerId: 7,
    playerDisplayName: "Aster Player",
    playerPhoneNumber: "251911000007",
    amount: "250.00",
    currency: "ETB",
    destinationType: "TELEBIRR",
    accountName: "Aster Player",
    phoneNumber: "251911000007",
    bankName: null,
    accountNumber: null,
    status,
    createdAt: "2026-10-20T15:07:22Z",
    reviewedBy: null,
    reviewedAt: null,
    transferReference: "TBR-123",
    reviewNote: "Verified externally",
    paymentEvidence: "Transfer screenshot",
    rejectionReason: null,
    approvalReason: null,
    completionMakerUserId: 3,
    completionSubmittedAt: "2026-10-20T15:08:00Z",
    completionDecision: "APPROVED",
    ...overrides,
  };
}

function DetailRoute() {
  const { withdrawalId } = useParams();
  return <div data-testid="withdrawal-detail-route">{withdrawalId}</div>;
}

function renderList(initialEntry = "/wallet/withdrawals") {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[initialEntry]}>
        <Routes>
          <Route path="/wallet/withdrawals" element={<WalletWithdrawalsPage />} />
          <Route path="/wallet/withdrawals/:withdrawalId" element={<DetailRoute />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe("WalletWithdrawalsPage", () => {
  afterEach(cleanup);

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    vi.clearAllMocks();
    withdrawalsMock.mockResolvedValue({
      content: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    });
  });

  it("uses Action as the table heading and opens a withdrawal detail page from Review", async () => {
    const user = userEvent.setup();
    const rowData = withdrawal("COMPLETED");
    withdrawalsMock.mockResolvedValue({
      content: [rowData],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
      first: true,
      last: true,
    });
    renderList();

    expect(await screen.findByRole("columnheader", { name: "Actions" })).toBeInTheDocument();
    const row = await screen.findByRole("row", { name: new RegExp(rowData.operationId) });
    expect(row).not.toHaveTextContent("#41");
    await user.click(within(row).getByRole("button", { name: "Review" }));

    expect(await screen.findByTestId("withdrawal-detail-route")).toHaveTextContent("41");
  });

  it("opens the details page from the operation ID", async () => {
    const user = userEvent.setup();
    const rowData = withdrawal("PENDING", {
      completionMakerUserId: null,
      completionSubmittedAt: null,
      completionDecision: null,
      transferReference: null,
      paymentEvidence: null,
      reviewNote: null,
    });
    withdrawalsMock.mockResolvedValue({
      content: [rowData],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
      first: true,
      last: true,
    });
    renderList();

    await user.click(await screen.findByRole("button", { name: rowData.operationId }));

    expect(await screen.findByTestId("withdrawal-detail-route")).toHaveTextContent("41");
  });

  it("shows All statuses and requests the unfiltered withdrawal list", async () => {
    const user = userEvent.setup();
    renderList();

    const statusFilter = screen.getByRole("combobox", { name: "Status" });
    await user.click(statusFilter);
    await user.click(await screen.findByRole("option", { name: "All statuses" }));

    expect(statusFilter).toHaveTextContent("All statuses");
    await waitFor(() =>
      expect(withdrawalsMock).toHaveBeenLastCalledWith(0, 20, undefined, undefined),
    );
  });

  it("applies a completed-status dashboard link", async () => {
    renderList("/wallet/withdrawals?status=COMPLETED");

    await waitFor(() => expect(withdrawalsMock).toHaveBeenCalledWith(0, 20, undefined, "COMPLETED"));
    expect(screen.getByRole("combobox", { name: "Status" })).toHaveTextContent("Completed");
  });
});
