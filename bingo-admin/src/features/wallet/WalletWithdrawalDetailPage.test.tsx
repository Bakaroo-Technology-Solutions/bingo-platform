import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import {
  reviewWithdrawal,
  submitWithdrawalCompletion,
  withdrawalDetail,
  type WithdrawalResponse,
} from "../../api/admin";
import { clearSession, writeSession } from "../../api/session";
import i18n from "../../i18n";
import { WalletWithdrawalDetailPage } from "./WalletWithdrawalDetailPage";

vi.mock("../../api/admin", () => ({
  reviewWithdrawal: vi.fn(),
  submitWithdrawalCompletion: vi.fn(),
  withdrawalDetail: vi.fn(),
}));

const withdrawalDetailMock = vi.mocked(withdrawalDetail);
const reviewWithdrawalMock = vi.mocked(reviewWithdrawal);
const submitWithdrawalCompletionMock = vi.mocked(submitWithdrawalCompletion);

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
    transferReference: null,
    reviewNote: null,
    paymentEvidence: null,
    rejectionReason: null,
    approvalReason: null,
    completionMakerUserId: null,
    completionSubmittedAt: null,
    completionDecision: null,
    ...overrides,
  };
}

function renderDetail() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={["/wallet/withdrawals/41"]}>
        <Routes>
          <Route path="/wallet/withdrawals/:withdrawalId" element={<WalletWithdrawalDetailPage />} />
          <Route path="/wallet/withdrawals" element={<div>Withdrawal list</div>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe("WalletWithdrawalDetailPage", () => {
  afterEach(() => {
    cleanup();
    clearSession();
  });

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    clearSession();
    writeSession({
      accessToken: "test-token",
      tokenType: "Bearer",
      user: {
        id: 9,
        displayName: "Finance User",
        phoneNumber: null,
        roles: ["ADMIN"],
        effectivePermissions: [
          "FINANCE_WITHDRAWAL_PREPARE",
          "FINANCE_WITHDRAWAL_CONFIRM",
          "FINANCE_WITHDRAWAL_REJECT",
        ],
        status: "ACTIVE",
        createdAt: "2026-10-20T00:00:00Z",
        updatedAt: "2026-10-20T00:00:00Z",
      },
    });
    vi.clearAllMocks();
    reviewWithdrawalMock.mockResolvedValue(withdrawal("COMPLETED"));
    submitWithdrawalCompletionMock.mockResolvedValue(withdrawal("COMPLETION_PENDING"));
  });

  it("records the external payout on the withdrawal details page", async () => {
    const user = userEvent.setup();
    withdrawalDetailMock
      .mockResolvedValueOnce(withdrawal("PENDING"))
      .mockResolvedValue(withdrawal("COMPLETION_PENDING", {
        transferReference: "BANK-41",
        completionMakerUserId: 8,
      }));
    renderDetail();

    expect(await screen.findByRole("heading", { name: "Withdrawal details #41" })).toBeInTheDocument();
    expect(screen.getAllByText("250.00 ETB")).toHaveLength(2);
    expect(await screen.findByText("No payout has been recorded yet.")).toBeInTheDocument();
    await user.type(screen.getByRole("textbox", { name: "Telebirr transaction reference" }), "BANK-41");
    expect(screen.queryByRole("textbox", { name: "Transfer receipt or evidence" })).not.toBeInTheDocument();
    expect(screen.queryByRole("textbox", { name: "Staff review note" })).not.toBeInTheDocument();
    await user.click(screen.getByRole("combobox", { name: "Approval reason" }));
    await user.click(screen.getByRole("option", { name: "Telebirr transfer completed" }));
    await user.click(screen.getByRole("button", { name: "Submit for independent review" }));

    await waitFor(() => expect(submitWithdrawalCompletionMock).toHaveBeenCalledWith(
      41,
      expect.objectContaining({
        transferReference: "BANK-41",
        approvalReason: "TELEBIRR_TRANSFER_COMPLETED",
        idempotencyKey: expect.any(String),
      }),
    ));
    expect(await screen.findByText("BANK-41")).toBeInTheDocument();
  });

  it("submits a rejection reason selected from the dropdown", async () => {
    const user = userEvent.setup();
    withdrawalDetailMock.mockResolvedValue(withdrawal("PENDING"));
    reviewWithdrawalMock.mockResolvedValue(withdrawal("REJECTED", {
      rejectionReason: "DUPLICATE_REQUEST",
    }));
    renderDetail();

    await screen.findByRole("heading", { name: "Withdrawal details #41" });
    await user.click(screen.getByRole("combobox", { name: "Decision" }));
    await user.click(screen.getByRole("option", { name: "Reject" }));
    await user.click(screen.getByRole("combobox", { name: "Rejection reason" }));
    await user.click(screen.getByRole("option", { name: "Duplicate withdrawal request" }));
    await user.click(screen.getByRole("button", { name: "Reject and refund" }));

    await waitFor(() => expect(reviewWithdrawalMock).toHaveBeenCalledWith(
      41,
      "reject",
      expect.objectContaining({
        rejectionReason: "DUPLICATE_REQUEST",
        idempotencyKey: expect.any(String),
      }),
    ));
  });

  it("requires details when the Other rejection reason is selected", async () => {
    const user = userEvent.setup();
    withdrawalDetailMock.mockResolvedValue(withdrawal("PENDING"));
    renderDetail();

    await screen.findByRole("heading", { name: "Withdrawal details #41" });
    await user.click(screen.getByRole("combobox", { name: "Decision" }));
    await user.click(screen.getByRole("option", { name: "Reject" }));
    const submit = screen.getByRole("button", { name: "Reject and refund" });
    await user.click(screen.getByRole("combobox", { name: "Rejection reason" }));
    await user.click(screen.getByRole("option", { name: "Other" }));

    expect(submit).toBeDisabled();
    await user.type(screen.getByRole("textbox", { name: "Additional details" }), "Manual review details");
    expect(submit).toBeEnabled();
  });

  it("allows a different staff member to approve a recorded payout", async () => {
    const user = userEvent.setup();
    withdrawalDetailMock.mockResolvedValue(withdrawal("COMPLETION_PENDING", {
      transferReference: "BANK-41",
      completionMakerUserId: 8,
      completionSubmittedAt: "2026-10-20T15:08:00Z",
    }));
    renderDetail();

    await screen.findByRole("heading", { name: "Withdrawal details #41" });
    expect(screen.queryByRole("textbox", { name: "Staff review note" })).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Approve and complete" }));

    await waitFor(() => expect(reviewWithdrawalMock).toHaveBeenCalledWith(
      41,
      "complete",
      expect.objectContaining({
        idempotencyKey: expect.any(String),
      }),
    ));
  });

  it("does not let the payout maker review their own completion", async () => {
    writeSession({
      accessToken: "test-token",
      tokenType: "Bearer",
      user: {
        id: 8,
        displayName: "Support User",
        phoneNumber: null,
        roles: ["SUPPORT"],
        effectivePermissions: ["FINANCE_WITHDRAWAL_CONFIRM", "FINANCE_WITHDRAWAL_REJECT"],
        status: "ACTIVE",
        createdAt: "2026-10-20T00:00:00Z",
        updatedAt: "2026-10-20T00:00:00Z",
      },
    });
    withdrawalDetailMock.mockResolvedValue(withdrawal("COMPLETION_PENDING", {
      completionMakerUserId: 8,
      completionSubmittedAt: "2026-10-20T15:08:00Z",
    }));
    renderDetail();

    expect(await screen.findByText("The staff member who recorded this payout cannot approve or reject it. A different staff member must review it.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Approve and complete" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Reject" })).not.toBeInTheDocument();
  });

  it("returns to the withdrawal list", async () => {
    withdrawalDetailMock.mockResolvedValue(withdrawal("COMPLETED"));
    renderDetail();

    await screen.findByRole("heading", { name: "Withdrawal details #41" });
    fireEvent.click(screen.getByRole("button", { name: "← Back to withdrawals" }));

    expect(await screen.findByText("Withdrawal list")).toBeInTheDocument();
  });
});
