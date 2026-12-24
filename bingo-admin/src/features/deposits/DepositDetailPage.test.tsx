import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { type PropsWithChildren } from "react";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { approveDeposit, confirmDeposit, deposit, depositPaymentEvidence, rejectDeposit } from "../../api/admin";
import { clearSession, writeSession } from "../../api/session";
import i18n from "../../i18n";
import { DepositDetailPage } from "./DepositDetailPage";

vi.mock("../../api/admin", () => ({
  approveDeposit: vi.fn(),
  confirmDeposit: vi.fn(),
  deposit: vi.fn(),
  depositPaymentEvidence: vi.fn(),
  rejectDeposit: vi.fn(),
}));

const approveMock = vi.mocked(approveDeposit);
const confirmMock = vi.mocked(confirmDeposit);
const depositMock = vi.mocked(deposit);
const paymentEvidenceMock = vi.mocked(depositPaymentEvidence);
const rejectMock = vi.mocked(rejectDeposit);

function claim(status = "PENDING", overrides: Record<string, unknown> = {}) {
  return {
    id: 32,
    operationId: "deposit-operation-32",
    playerId: 14,
    receivingBankAccountId: 7,
    playerDisplayName: "Player Name",
    playerPhoneNumber: "+251911000014",
    submittedCashAmount: "100.00",
    currency: "ETB",
    conversionRateSnapshot: "1.000000",
    calculatedCreditAmount: "100.00",
    normalizedTelebirrReference: "TXN-8842",
    status,
    verificationMode: "MANUAL",
    submittedAt: "2026-10-20T15:07:22Z",
    reviewedBy: null,
    reviewedAt: null,
    reviewNote: null,
    verifiedBy: null,
    verifiedAt: null,
    statementRecordedByUserId: null,
    sufficientVerificationEvidence: true,
    paymentInstructions: null,
    approvalPaymentReference: null,
    approvalReason: null,
    approvalMakerUserId: null,
    approvalSubmittedAt: null,
    ...overrides,
  } as Awaited<ReturnType<typeof deposit>>;
}

function staff(
  roles: string[],
  id = 5,
  effectivePermissions = [
    "FINANCE_DEPOSIT_VIEW",
    "FINANCE_DEPOSIT_APPROVAL_PREPARE",
    "FINANCE_DEPOSIT_CONFIRM",
    "FINANCE_DEPOSIT_REJECT",
  ],
) {
  writeSession({
    accessToken: "test-token",
    tokenType: "Bearer",
    user: {
      id,
      displayName: "Deposit Reviewer",
      phoneNumber: "251911000005",
      roles,
      effectivePermissions,
      status: "ACTIVE",
      createdAt: "2026-01-01T00:00:00.000Z",
      updatedAt: "2026-01-01T00:00:00.000Z",
      preferredLanguage: "en",
    },
  });
}

function wrapper({ children }: PropsWithChildren) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return (
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={["/deposits/32"]}>
        <Routes>
          <Route path="/deposits/:depositId" element={children} />
          <Route path="/deposits" element={<div data-testid="deposit-list-route" />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>
  );
}

describe("DepositDetailPage", () => {
  afterEach(() => {
    cleanup();
    clearSession();
  });

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    clearSession();
    staff(["SUPPORT"]);
    depositMock.mockReset().mockResolvedValue(claim());
    paymentEvidenceMock.mockReset().mockResolvedValue([]);
    approveMock.mockReset().mockResolvedValue(claim("COMPLETION_PENDING", {
      approvalPaymentReference: "TXN-8842",
      approvalReason: "PAYMENT_REFERENCE_CONFIRMED",
      approvalMakerUserId: 5,
      approvalSubmittedAt: "2026-10-20T15:07:22Z",
    }));
    confirmMock.mockReset().mockResolvedValue(claim("APPROVED"));
    rejectMock.mockReset().mockResolvedValue(claim("REJECTED"));
  });

  it("records approval details without crediting the wallet", async () => {
    const user = userEvent.setup();
    render(<DepositDetailPage />, { wrapper });

    await screen.findByRole("heading", { name: "Deposit details #32" });
    await user.type(screen.getByRole("textbox", { name: "Payment reference" }), "TXN-8842");
    await user.click(screen.getByRole("combobox", { name: "Approval reason" }));
    await user.click(screen.getByRole("option", { name: "Payment reference confirmed" }));
    await user.click(screen.getByRole("button", { name: "Submit for independent confirmation" }));

    await waitFor(() => expect(approveMock).toHaveBeenCalledWith(32, {
      paymentReference: "TXN-8842",
      approvalReason: "PAYMENT_REFERENCE_CONFIRMED",
      idempotencyKey: expect.any(String),
    }));
    expect(confirmMock).not.toHaveBeenCalled();
    expect(await screen.findByText("Approval submitted. A different administrator must confirm before the player's wallet is credited.")).toBeInTheDocument();
  });

  it("shows SMS matches as unverified evidence without bypassing the existing approval workflow", async () => {
    depositMock.mockResolvedValue(claim("PENDING", {
      verificationMode: "SMS_ASSISTED",
      submissionMethod: "SMS_PASTE",
      playerTransactionAt: "2026-10-20T15:07:22Z",
    }));
    paymentEvidenceMock.mockResolvedValue([{
      paymentEventId: 91,
      eventIdentifier: "gateway-event-91",
      paymentProvider: "TELEBIRR",
      eventKind: "PAYMENT",
      transactionDirection: "INCOMING",
      amount: "100.00",
      currency: "ETB",
      matchingResult: "EXACT",
      matchingFailureReason: null,
      matchedAt: "2026-10-20T15:08:22Z",
      providerTransactionAt: "2026-10-20T15:07:22Z",
      smsReceivedAt: "2026-10-20T15:07:30Z",
      backendReceivedAt: "2026-10-20T15:08:22Z",
      matchingStatus: "MATCHED",
      verificationStatus: "UNVERIFIED",
      settlementStatus: "UNKNOWN",
      transactionReference: "TXN-8842",
      receivingAccountId: 7,
      payerPhoneMasked: "***0014",
      payerValidationStatus: "MATCHED",
      receivingAccountValidationStatus: "MATCHED",
      timestampValidationStatus: "MATCHED",
    }]);

    render(<DepositDetailPage />, { wrapper });

    expect(await screen.findByText("SMS matching is supporting evidence only. Continue through the authorized deposit review; SMS does not verify payment or authorize wallet credit.")).toBeInTheDocument();
    expect(await screen.findByText("Gateway payment evidence #91")).toBeInTheDocument();
    expect(await screen.findByRole("table", { name: "Player and gateway payment comparison" })).toBeInTheDocument();
    expect(screen.getByText("Company received")).toBeInTheDocument();
    expect(screen.getAllByText("TXN-8842").length).toBeGreaterThan(0);
    expect(screen.getAllByText("***0014").length).toBeGreaterThan(0);
    expect(screen.getByText("SMS_PASTE")).toBeInTheDocument();
    expect(screen.getByText("UNVERIFIED")).toBeInTheDocument();
    expect(screen.getByText("UNKNOWN")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Submit for independent confirmation" })).toBeInTheDocument();
  });

  it("shows a payment reference mismatch beside the payment reference field", async () => {
    approveMock.mockRejectedValue({
      config: { url: "/api/v1/admin/deposits/32/approve", method: "post" },
      response: {
        status: 400,
        data: {
          status: 400,
          code: "DEPOSIT_PAYMENT_REFERENCE_MISMATCH",
          message: "The payment reference must match the player's submitted reference",
        },
      },
    });
    const user = userEvent.setup();
    render(<DepositDetailPage />, { wrapper });

    await screen.findByRole("heading", { name: "Deposit details #32" });
    const referenceInput = screen.getByRole("textbox", { name: "Payment reference" });
    await user.type(referenceInput, "TXN-MISMATCH");
    await user.click(screen.getByRole("combobox", { name: "Approval reason" }));
    await user.click(screen.getByRole("option", { name: "Payment reference confirmed" }));
    await user.click(screen.getByRole("button", { name: "Submit for independent confirmation" }));

    const error = await screen.findByText("The payment reference must match the player's submitted reference.");
    expect(referenceInput).toHaveAttribute("aria-invalid", "true");
    expect(error).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("requires a different administrator to confirm before the wallet is credited", async () => {
    staff(["ADMIN"]);
    depositMock.mockResolvedValue(claim("COMPLETION_PENDING", {
      approvalPaymentReference: "TXN-8842",
      approvalReason: "PAYMENT_REFERENCE_CONFIRMED",
      approvalMakerUserId: 8,
      approvalSubmittedAt: "2026-10-20T15:07:22Z",
    }));
    const user = userEvent.setup();
    render(<DepositDetailPage />, { wrapper });

    expect(await screen.findAllByText("TXN-8842")).toHaveLength(2);
    await user.click(screen.getByRole("button", { name: "Confirm approval and credit wallet" }));

    await waitFor(() => expect(confirmMock).toHaveBeenCalledWith(32, expect.any(String)));
    expect(approveMock).not.toHaveBeenCalled();
  });

  it("does not allow the approval maker to confirm their own request", async () => {
    staff(["ADMIN"], 8);
    depositMock.mockResolvedValue(claim("COMPLETION_PENDING", {
      approvalMakerUserId: 8,
      approvalPaymentReference: "TXN-8842",
      approvalReason: "PAYMENT_REFERENCE_CONFIRMED",
    }));
    render(<DepositDetailPage />, { wrapper });

    expect(await screen.findByText("You submitted this approval. A different administrator must confirm it.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Confirm approval and credit wallet" })).toBeDisabled();
    expect(confirmMock).not.toHaveBeenCalled();
  });

  it("blocks final confirmation when independent statement verification is missing", async () => {
    staff(["ADMIN"]);
    depositMock.mockResolvedValue(claim("COMPLETION_PENDING", {
      approvalMakerUserId: 8,
      approvalPaymentReference: "TXN-8842",
      approvalReason: "PAYMENT_REFERENCE_CONFIRMED",
      sufficientVerificationEvidence: false,
    }));
    render(<DepositDetailPage />, { wrapper });

    expect(await screen.findByText("Verification required")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Confirm approval and credit wallet" })).toBeDisabled();
    expect(confirmMock).not.toHaveBeenCalled();
  });

  it("lets support reject a deposit with a selected reason", async () => {
    const user = userEvent.setup();
    render(<DepositDetailPage />, { wrapper });

    await screen.findByRole("heading", { name: "Deposit details #32" });
    await user.click(screen.getByRole("combobox", { name: "Decision" }));
    await user.click(screen.getByRole("option", { name: "Reject" }));
    await user.click(screen.getByRole("combobox", { name: "Rejection reason" }));
    await user.click(screen.getByRole("option", { name: "Payment not settled" }));
    await user.click(screen.getByRole("button", { name: "Reject deposit" }));

    await waitFor(() => expect(rejectMock).toHaveBeenCalledWith(32, {
      rejectionReason: "PAYMENT_NOT_SETTLED",
      idempotencyKey: expect.any(String),
    }));
    expect(approveMock).not.toHaveBeenCalled();
  });
});
