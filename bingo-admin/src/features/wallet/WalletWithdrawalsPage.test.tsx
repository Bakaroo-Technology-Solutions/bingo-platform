import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { type PropsWithChildren } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  reviewWithdrawal,
  submitWithdrawalCompletion,
  withdrawals,
  type WithdrawalResponse,
} from "../../api/admin";
import i18n from "../../i18n";
import { WalletWithdrawalsPage } from "./WalletWithdrawalsPage";

vi.mock("../../api/admin", () => ({
  reviewWithdrawal: vi.fn(),
  submitWithdrawalCompletion: vi.fn(),
  withdrawals: vi.fn(),
}));

const withdrawalsMock = vi.mocked(withdrawals);
const reviewWithdrawalMock = vi.mocked(reviewWithdrawal);
const submitWithdrawalCompletionMock = vi.mocked(submitWithdrawalCompletion);

function createWrapper({ children }: PropsWithChildren) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return (
    <QueryClientProvider client={queryClient}>
      {children}
    </QueryClientProvider>
  );
}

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
    completionMakerUserId: 3,
    completionSubmittedAt: "2026-10-20T15:08:00Z",
    completionDecision: "APPROVED",
    ...overrides,
  };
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
    reviewWithdrawalMock.mockResolvedValue(withdrawal("COMPLETED"));
    submitWithdrawalCompletionMock.mockResolvedValue(
      withdrawal("COMPLETION_PENDING"),
    );
  });

  it("uses the operation GUID and Review button to open a terminal record preview", async () => {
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
    render(<WalletWithdrawalsPage />, { wrapper: createWrapper });

    const guidButton = await screen.findByRole("button", {
      name: rowData.operationId,
    });
    const row = screen.getByRole("row", {
      name: new RegExp(rowData.operationId),
    });
    expect(row).not.toHaveTextContent("#41");

    await user.click(guidButton);
    const dialog = await screen.findByRole("dialog");
    expect(
      within(dialog).getByRole("heading", { name: "Withdrawal details" }),
    ).toBeInTheDocument();
    expect(
      within(dialog).getByText(`Operation: ${rowData.operationId}`),
    ).toBeInTheDocument();
    expect(
      within(dialog).getByText("Transfer reference: TBR-123"),
    ).toBeInTheDocument();
    expect(
      within(dialog).queryByRole("button", { name: "Approve and complete" }),
    ).not.toBeInTheDocument();
    expect(reviewWithdrawalMock).not.toHaveBeenCalled();

    await user.click(within(dialog).getByRole("button", { name: "Close" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    const refreshedRow = screen.getByRole("row", {
      name: new RegExp(rowData.operationId),
    });
    await user.click(within(refreshedRow).getByRole("button", { name: "Review" }));

    expect(
      await screen.findByRole("heading", { name: "Withdrawal details" }),
    ).toBeInTheDocument();
  });

  it("opens the payout action from Review for a pending withdrawal", async () => {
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
    render(<WalletWithdrawalsPage />, { wrapper: createWrapper });

    const reviewButton = await screen.findByRole("button", { name: "Review" });
    const row = screen.getByRole("row", {
      name: new RegExp(rowData.operationId),
    });
    expect(within(row).queryByText("—")).not.toBeInTheDocument();
    fireEvent.click(reviewButton);

    expect(
      await screen.findByRole("heading", {
        name: "Record payout for independent approval",
      }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("textbox", { name: "External transfer reference" }),
    ).toBeInTheDocument();
  });
});
