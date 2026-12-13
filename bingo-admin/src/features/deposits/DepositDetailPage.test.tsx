import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { type PropsWithChildren } from "react";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { approveDeposit, deposit, depositReceivingAccounts, depositStatementEntries, reconcileDepositStatementEntry, rejectDeposit, remediateDepositReceivingAccount, verifyDeposit } from "../../api/admin";
import { ApiError } from "../../api/types";
import { clearSession, writeSession } from "../../api/session";
import i18n from "../../i18n";
import { DepositDetailPage } from "./DepositDetailPage";

vi.mock("../../api/admin", () => ({
  approveDeposit: vi.fn(), deposit: vi.fn(), depositReceivingAccounts: vi.fn(),
  depositStatementEntries: vi.fn(), reconcileDepositStatementEntry: vi.fn(),
  rejectDeposit: vi.fn(), remediateDepositReceivingAccount: vi.fn(), verifyDeposit: vi.fn(),
}));

const approveMock = vi.mocked(approveDeposit);
const depositMock = vi.mocked(deposit);
const accountsMock = vi.mocked(depositReceivingAccounts);
const entriesMock = vi.mocked(depositStatementEntries);
const reconcileMock = vi.mocked(reconcileDepositStatementEntry);
const rejectMock = vi.mocked(rejectDeposit);
const remediationMock = vi.mocked(remediateDepositReceivingAccount);
const verifyMock = vi.mocked(verifyDeposit);

function claim(status = "PENDING") {
  return {
    id: 32, operationId: "deposit-operation-32", playerId: 14, receivingBankAccountId: 7,
    playerDisplayName: "Player Name", playerPhoneNumber: "+251911000014", submittedCashAmount: "100.00",
    currency: "ETB", conversionRateSnapshot: "1.000000", calculatedCreditAmount: "100.00",
    normalizedTelebirrReference: "TXN-8842", status, submittedAt: "2026-10-20T15:07:22Z",
    reviewedBy: null, reviewedAt: null, reviewNote: null, verifiedBy: null, verifiedAt: null,
    statementRecordedByUserId: null, paymentInstructions: null,
  } as Awaited<ReturnType<typeof deposit>>;
}

function staff(roles: string[], id = 5) {
  writeSession({ accessToken: "test-token", tokenType: "Bearer", user: {
    id, displayName: "Deposit Reviewer", phoneNumber: "251911000005", roles, status: "ACTIVE",
    createdAt: "2026-01-01T00:00:00.000Z", updatedAt: "2026-01-01T00:00:00.000Z", preferredLanguage: "en",
  } });
}

function wrapper({ children }: PropsWithChildren) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return <QueryClientProvider client={client}><MemoryRouter initialEntries={["/deposits/32"]}><Routes>
    <Route path="/deposits/:depositId" element={children} /><Route path="/deposits" element={<div />} />
  </Routes></MemoryRouter></QueryClientProvider>;
}

const page = { content: [{ id: 81, receivingBankAccountId: 7, transactionReference: "******8842", amount: "100.00",
  currency: "ETB", transactionDate: "2026-10-20", settlementState: "SETTLED", source: "BANK_STATEMENT_RECONCILIATION", recordedByUserId: 8 }],
  page: 0, size: 20, totalElements: 1, totalPages: 1, first: true, last: true } as Awaited<ReturnType<typeof depositStatementEntries>>;

describe("DepositDetailPage", () => {
  afterEach(() => { cleanup(); clearSession(); });
  beforeEach(async () => {
    await i18n.changeLanguage("en"); clearSession(); staff(["SUPPORT"]);
    depositMock.mockReset().mockResolvedValue(claim());
    accountsMock.mockReset().mockResolvedValue([{ id: 7, bankName: "Test Bank", maskedAccountNumber: "••••1234",
      accountHolderName: "Bingo Platform", currency: "ETB", active: true, playerDepositsEnabled: true }]);
    entriesMock.mockReset().mockResolvedValue(page);
    reconcileMock.mockReset().mockResolvedValue({ id: 81, receivingBankAccountId: 7, transactionReference: "TXN-8842",
      amount: "100.00", currency: "ETB", transactionDate: "2026-10-20", settlementState: "SETTLED", source: "BANK_STATEMENT_RECONCILIATION", recordedByUserId: 5 });
    verifyMock.mockReset().mockResolvedValue({ outcome: "MATCHED" } as Awaited<ReturnType<typeof verifyDeposit>>);
    approveMock.mockReset().mockResolvedValue(claim("APPROVED"));
    rejectMock.mockReset().mockResolvedValue(claim("REJECTED"));
    remediationMock.mockReset().mockResolvedValue(claim());
  });

  it("records evidence, then prevents its recorder from verifying it", async () => {
    staff(["ADMIN"]);
    depositMock.mockResolvedValue(claim("REJECTED"));
    const user = userEvent.setup(); render(<DepositDetailPage />, { wrapper });
    await user.type(await screen.findByRole("textbox", { name: "Bank statement transaction reference" }), "TXN-8842");
    await user.type(screen.getByRole("spinbutton", { name: "Statement amount" }), "100.00");
    await user.click(screen.getByRole("button", { name: "Record statement evidence" }));
    expect(await screen.findByText("Statement evidence recorded. A different staff member must verify it.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Verify selected statement entry" })).toBeDisabled();
    expect(reconcileMock).toHaveBeenCalledWith(expect.objectContaining({ receivingBankAccountId: 7, transactionReference: "TXN-8842", amount: "100", currency: "ETB" }), expect.stringMatching(/-statement$/));
    expect(verifyMock).not.toHaveBeenCalled();
  });

  it("lets a different eligible actor rediscover and verify a masked statement entry", async () => {
    staff(["ADMIN"]);
    depositMock.mockResolvedValue(claim("REJECTED"));
    const user = userEvent.setup(); render(<DepositDetailPage />, { wrapper });
    await user.type(await screen.findByRole("textbox", { name: "Bank statement transaction reference" }), "TXN-8842");
    await user.click(screen.getByRole("button", { name: "Search reconciled statement entries" }));
    await user.click(await screen.findByRole("combobox", { name: "Reconciled statement entry" }));
    await user.click(await screen.findByRole("option", { name: /#81/ }));
    await user.click(screen.getByRole("button", { name: "Verify selected statement entry" }));
    await waitFor(() => expect(verifyMock).toHaveBeenCalledWith(32, 81, expect.any(String)));
    expect(entriesMock).toHaveBeenCalledWith(32, "TXN-8842", 0);
    expect(await screen.findByText("Payment reference matched. A different authorized staff member must approve this deposit.")).toBeInTheDocument();
  });

  it("prevents the verifier from approving and allows a third actor with a review note", async () => {
    staff(["ADMIN"]);
    const user = userEvent.setup(); depositMock.mockResolvedValue({ ...claim(), verifiedBy: 5, statementRecordedByUserId: 8 });
    render(<DepositDetailPage />, { wrapper });
    expect(await screen.findByText("You verified this deposit. A different authorized staff member must approve it.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Approve and credit deposit" })).not.toBeInTheDocument();
    cleanup(); staff(["ADMIN"], 9); depositMock.mockResolvedValue({ ...claim(), verifiedBy: 5, statementRecordedByUserId: 8 });
    render(<DepositDetailPage />, { wrapper });
    await user.type(await screen.findByRole("textbox", { name: "Review note" }), "Reviewed bank evidence");
    await user.click(screen.getByRole("button", { name: "Approve and credit deposit" }));
    expect(approveMock).toHaveBeenCalledWith(32, { reviewNote: "Reviewed bank evidence", idempotencyKey: expect.any(String) });
  });

  it("lets support verify and automatically credit a matching reference without a receiving-account link", async () => {
    depositMock.mockResolvedValue({ ...claim(), receivingBankAccountId: null });
    const user = userEvent.setup(); render(<DepositDetailPage />, { wrapper });

    expect(await screen.findByText("****8842")).toBeInTheDocument();
    expect(screen.queryByText("TXN-8842")).not.toBeInTheDocument();
    await user.type(await screen.findByRole("textbox", { name: "Bank statement payment reference" }), "TXN-8842");
    await user.click(screen.getByRole("button", { name: "Verify and deposit" }));

    await waitFor(() => {
      expect(verifyMock).toHaveBeenCalledWith(32, "TXN-8842", expect.stringMatching(/-verify$/));
      expect(approveMock).toHaveBeenCalledWith(32, {
        reviewNote: "SUPPORT_REFERENCE_MATCHED",
        idempotencyKey: expect.stringMatching(/-approve$/),
      });
    });
  });

  it("requires support evidence when remediating a legacy claim", async () => {
    staff(["ADMIN"]); depositMock.mockResolvedValue({ ...claim("REJECTED"), receivingBankAccountId: null });
    const user = userEvent.setup(); render(<DepositDetailPage />, { wrapper });
    expect(await screen.findByText("This claim has no linked company Telebirr account. Link one after reviewing supporting evidence.")).toBeInTheDocument();
    const button = screen.getByRole("button", { name: "Bind receiving account with evidence" });
    expect(button).toBeDisabled();
    await user.click(screen.getByRole("combobox", { name: "Receiving account" }));
    await user.click(await screen.findByRole("option", { name: /Test Bank/ }));
    await user.type(screen.getByRole("textbox", { name: "Supporting evidence record reference" }), "CASE-123");
    await user.click(button);
    expect(remediationMock).toHaveBeenCalledWith(32, 7, "CASE-123", expect.any(String));
  });

  it("keeps a reconciliation idempotency key for an ambiguous retry", async () => {
    staff(["ADMIN"]);
    depositMock.mockResolvedValue(claim("REJECTED"));
    const user = userEvent.setup(); reconcileMock.mockRejectedValueOnce(new ApiError("unknown", { outcomeUnknown: true })).mockResolvedValueOnce({ id: 81 } as never);
    render(<DepositDetailPage />, { wrapper });
    const reference = await screen.findByRole("textbox", { name: "Bank statement transaction reference" });
    await user.type(reference, "TXN-RETRY"); await user.type(screen.getByRole("spinbutton", { name: "Statement amount" }), "100");
    await user.click(screen.getByRole("button", { name: "Record statement evidence" }));
    await waitFor(() => expect(reference).toBeDisabled());
    await user.click(screen.getByRole("button", { name: "Retry recording with the same key" }));
    await waitFor(() => expect(reconcileMock).toHaveBeenCalledTimes(2));
    expect(reconcileMock.mock.calls[1][1]).toBe(reconcileMock.mock.calls[0][1]);
  });
});
