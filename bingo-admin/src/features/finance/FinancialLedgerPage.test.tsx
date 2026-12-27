import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { type PropsWithChildren } from "react";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { useSession, type AdminAuthSession } from "../../api/session";
import {
  financialLedgerBackfillReport,
  financialLedgerJournal,
  financialLedgerJournals,
  financialLedgerTrialBalance,
  financialLedgerUnbalancedJournals,
  financialLedgerWalletReconciliation,
} from "../../api/admin";
import i18n from "../../i18n";
import { FinancialLedgerPage } from "./FinancialLedgerPage";

vi.mock("../../api/admin", () => ({
  financialLedgerBackfillReport: vi.fn(),
  financialLedgerJournal: vi.fn(),
  financialLedgerJournals: vi.fn(),
  financialLedgerTrialBalance: vi.fn(),
  financialLedgerUnbalancedJournals: vi.fn(),
  financialLedgerWalletReconciliation: vi.fn(),
}));

vi.mock("../../api/session", () => ({
  hasPermission: vi.fn((user: { effectivePermissions?: string[] } | null, permission: string) =>
    user?.effectivePermissions?.includes(permission) === true),
  useSession: vi.fn(),
}));

const journalMock = vi.mocked(financialLedgerJournal);
const backfillMock = vi.mocked(financialLedgerBackfillReport);
const journalsMock = vi.mocked(financialLedgerJournals);
const trialBalanceMock = vi.mocked(financialLedgerTrialBalance);
const integrityMock = vi.mocked(financialLedgerUnbalancedJournals);
const reconciliationMock = vi.mocked(financialLedgerWalletReconciliation);
const sessionMock = vi.mocked(useSession);

function sessionWithPermissions(effectivePermissions: string[]): AdminAuthSession {
  return {
    accessToken: "test-token",
    tokenType: "Bearer",
    user: {
      id: 7,
      displayName: "Finance staff",
      email: null,
      phoneNumber: null,
      roles: [],
      identityType: "STAFF",
      staffRoles: [],
      effectivePermissions,
      status: "ACTIVE",
      createdAt: "",
      updatedAt: "",
    },
  };
}

function createWrapper({ children }: PropsWithChildren) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return (
    <QueryClientProvider client={queryClient}>
      <MemoryRouter>{children}</MemoryRouter>
    </QueryClientProvider>
  );
}

function createWrapperAt(initialEntry: string) {
  return function Wrapper({ children }: PropsWithChildren) {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    return (
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[initialEntry]}>{children}</MemoryRouter>
      </QueryClientProvider>
    );
  };
}

describe("FinancialLedgerPage", () => {
  afterEach(cleanup);

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    sessionMock.mockReset().mockReturnValue(sessionWithPermissions([
      "FINANCE_LEDGER_VIEW",
      "FINANCE_LEDGER_BACKFILL_PREVIEW",
    ]));
    backfillMock.mockReset();
    journalMock.mockReset();
    journalsMock.mockReset().mockResolvedValue({
      content: [{
        id: 8,
        sourceType: "BINGO_TICKET",
        sourceId: "91",
        eventType: "TICKET_SALE",
        operationId: "ticket-operation-91",
        postingReference: "TICKET-SALE-91",
        currency: "ETB",
        description: "Ticket sale for session #3 ticket #91",
        synthetic: true,
        actorUserId: 7,
        reversalOfJournalId: null,
        postedAt: "2026-10-20T15:07:22Z",
        totalDebits: "10.00",
        totalCredits: "10.00",
      }],
      page: 0,
      size: 25,
      totalElements: 1,
      totalPages: 1,
      first: true,
      last: true,
    });
    trialBalanceMock.mockReset().mockResolvedValue({
      currency: "ETB",
      syntheticOnly: false,
      asOf: null,
      timezone: "UTC",
      totalDebits: "10.00",
      totalCredits: "10.00",
      difference: "0.00",
      accounts: [{
        accountCode: "TICKET_SALES_REVENUE",
        accountName: "Gross bingo ticket sales",
        accountType: "REVENUE",
        normalBalance: "CREDIT",
        currency: "ETB",
        totalDebits: "0.00",
        totalCredits: "10.00",
        balance: "10.00",
      }],
    });
    integrityMock.mockReset().mockResolvedValue({
      content: [],
      page: 0,
      size: 25,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    });
    reconciliationMock.mockReset().mockResolvedValue({
      content: [{
        playerId: 7,
        playerName: "Test Player",
        currency: "ETB",
        walletExists: true,
        ledgerEntriesExist: true,
        walletTransferableBalance: "50.00",
        ledgerTransferableBalance: "48.00",
        transferableDifference: "2.00",
        walletPromotionalBalance: "0.00",
        ledgerPromotionalBalance: "0.00",
        promotionalDifference: "0.00",
      }],
      page: 0,
      size: 25,
      totalElements: 1,
      totalPages: 1,
      first: true,
      last: true,
    });
  });

  it("shows journal details with their balanced lines", async () => {
    journalMock.mockResolvedValue({
      journal: {
        id: 8,
        sourceType: "BINGO_TICKET",
        sourceId: "91",
        eventType: "TICKET_SALE",
        operationId: "ticket-operation-91",
        postingReference: "TICKET-SALE-91",
        currency: "ETB",
        description: "Ticket sale for session #3 ticket #91",
        synthetic: true,
        actorUserId: 7,
        reversalOfJournalId: null,
        postedAt: "2026-10-20T15:07:22Z",
        totalDebits: "10.00",
        totalCredits: "10.00",
      },
      lines: [
        { lineNumber: 1, accountCode: "PLAYER_WALLET_LIABILITY", accountName: "Wallet liability", walletOwnerId: 7, debitAmount: "10.00", creditAmount: "0.00", currency: "ETB" },
        { lineNumber: 2, accountCode: "TICKET_SALES_REVENUE", accountName: "Ticket sales", walletOwnerId: null, debitAmount: "0.00", creditAmount: "10.00", currency: "ETB" },
      ],
    });
    render(<FinancialLedgerPage />, { wrapper: createWrapper });

    expect(await screen.findByText("Synthetic QA")).toBeInTheDocument();
    await userEvent.click(await screen.findByTestId("financial-ledger-journal-8"));

    expect(await screen.findByText("PLAYER_WALLET_LIABILITY")).toBeInTheDocument();
    expect(screen.getByText("Ticket sales")).toBeInTheDocument();
    expect(screen.getByText("Synthetic QA journal: not bank evidence, real funds, or settlement.")).toBeInTheDocument();
  });

  it("passes the journal search and paging filters to the API", async () => {
    render(<FinancialLedgerPage />, { wrapper: createWrapper });
    await screen.findByTestId("financial-ledger-journal-8");

    expect(journalsMock).toHaveBeenCalledWith(undefined, "ETB", undefined, 0, 25);
    await userEvent.type(
      screen.getByRole("textbox", { name: "Search source, event, reference, or description" }),
      "withdrawal",
    );

    await waitFor(() => expect(journalsMock).toHaveBeenLastCalledWith("withdrawal", "ETB", undefined, 0, 25));
  });

  it("loads and displays the read-only historical backfill preview on demand", async () => {
    backfillMock.mockResolvedValue({
      dryRun: true,
      walletTransactionsScanned: 12,
      journalsPlanned: 3,
      journalsPosted: 0,
      journalsAlreadyPosted: 9,
      walletsOutOfBalance: 2,
      exceptions: ["wallet transaction #5: missing transfer evidence"],
      exceptionsTruncated: false,
      journalCandidatesAssessed: 1,
      journalsMatched: 0,
      journalConflicts: 0,
      candidatesWithInsufficientEvidence: 0,
      journalAssessments: [{
        sourceType: "WALLET_TRANSACTION",
        sourceId: "5",
        eventType: "DEPOSIT_CREDIT",
        status: "MISSING",
        reason: "No journal exists for this committed credit",
      }],
      assessmentsTruncated: false,
    });

    render(<FinancialLedgerPage />, { wrapper: createWrapper });

    expect(backfillMock).not.toHaveBeenCalled();
    const journalsTab = screen.getByRole("tab", { name: "Journals" });
    await userEvent.click(screen.getByRole("button", { name: "Preview historical backfill" }));

    expect(await screen.findByText(/12 wallet transactions scanned/)).toBeInTheDocument();
    expect(screen.getByText("Read-only preview; no journals were written.")).toBeInTheDocument();
    expect(screen.getByText(/0 journals posted/)).toBeInTheDocument();
    expect(screen.getByText(/1 journal candidate\(s\) require investigation/)).toBeInTheDocument();
    expect(screen.getByText("WALLET_TRANSACTION #5")).toBeInTheDocument();
    expect(screen.getByText("No journal exists for this committed credit")).toBeInTheDocument();
    const previewHeading = screen.getByRole("heading", { name: "Historical backfill preview" });
    expect(journalsTab.compareDocumentPosition(previewHeading) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    const exceptionSummary = screen.getByText("Unresolved source evidence (1)");
    expect(exceptionSummary.closest("details")).not.toHaveAttribute("open");
    await userEvent.click(exceptionSummary);
    expect(exceptionSummary.closest("details")).toHaveAttribute("open");
    expect(screen.getByText("wallet transaction #5: missing transfer evidence")).toBeInTheDocument();
  });

  it("hides the preview action and skips the API call without preview permission", () => {
    sessionMock.mockReturnValue(sessionWithPermissions(["FINANCE_LEDGER_VIEW"]));
    render(<FinancialLedgerPage />, {
      wrapper: createWrapperAt("/finance/ledger?source-check=run"),
    });

    expect(screen.queryByRole("button", { name: "Preview historical backfill" })).not.toBeInTheDocument();
    expect(backfillMock).not.toHaveBeenCalled();
  });

  it("loads the trial balance for the selected currency", async () => {
    render(<FinancialLedgerPage />, { wrapper: createWrapper });
    await userEvent.click(screen.getByRole("tab", { name: "Trial balance" }));

    expect(await screen.findByText("TICKET_SALES_REVENUE")).toBeInTheDocument();
    expect(trialBalanceMock).toHaveBeenCalledWith(
      "ETB", false, undefined, Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC",
    );
    expect(await screen.findByText("Total debits: 10.00 ETB")).toBeInTheDocument();
    expect(screen.getByText("Difference (debits − credits): 0.00 ETB")).toBeInTheDocument();
  });

  it("opens wallet reconciliation from a dashboard drill-down link", async () => {
    render(<FinancialLedgerPage />, {
      wrapper: createWrapperAt("/finance/ledger?tab=wallet-reconciliation&currency=ALL"),
    });

    expect(await screen.findByTestId("wallet-reconciliation-7-ETB")).toBeInTheDocument();
    expect(reconciliationMock).toHaveBeenCalledWith(undefined, 0, 25);
    expect(screen.getByRole("tab", { name: "Wallet reconciliation" })).toHaveAttribute("aria-selected", "true");
  });

  it("runs the historical source completeness preview only from its explicit drill-down link", async () => {
    backfillMock.mockResolvedValue({
      dryRun: true,
      walletTransactionsScanned: 0,
      journalsPlanned: 1,
      journalsPosted: 0,
      journalsAlreadyPosted: 0,
      walletsOutOfBalance: 0,
      exceptions: [],
      exceptionsTruncated: false,
      journalCandidatesAssessed: 1,
      journalsMatched: 0,
      journalConflicts: 0,
      candidatesWithInsufficientEvidence: 0,
      journalAssessments: [],
      assessmentsTruncated: false,
    });
    render(<FinancialLedgerPage />, {
      wrapper: createWrapperAt("/finance/ledger?source-check=run"),
    });

    expect(await screen.findByRole("heading", { name: "Historical backfill preview" })).toBeInTheDocument();
    expect(backfillMock).toHaveBeenCalledTimes(1);
    expect(screen.getByRole("tab", { name: "Journal integrity" })).toHaveAttribute("aria-selected", "true");
  });

  it("shows the clearly labeled synthetic-only view and its imbalance", async () => {
    trialBalanceMock.mockResolvedValue({
      currency: "ETB", syntheticOnly: true, asOf: null, timezone: "UTC",
      totalDebits: "10.10", totalCredits: "10.00", difference: "0.10",
      accounts: [{
        accountCode: "INACTIVE_ACTIVITY", accountName: "Inactive account with activity",
        accountType: "EXPENSE", normalBalance: "DEBIT", currency: "ETB",
        totalDebits: "10.10", totalCredits: "10.00", balance: "0.10",
      }],
    });
    render(<FinancialLedgerPage />, { wrapper: createWrapper });
    await userEvent.click(screen.getByRole("tab", { name: "Trial balance" }));
    await userEvent.click(screen.getByRole("combobox", { name: "Journal source" }));
    await userEvent.click(await screen.findByRole("option", { name: "Synthetic-only view" }));

    expect(await screen.findByText("INACTIVE_ACTIVITY")).toBeInTheDocument();
    expect(screen.getByText(/Synthetic-only journals/)).toBeInTheDocument();
    expect(screen.getByText("Difference (debits − credits): 0.10 ETB")).toBeInTheDocument();
    await waitFor(() => expect(trialBalanceMock).toHaveBeenLastCalledWith(
      "ETB", true, undefined, Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC",
    ));
  });

  it("passes the explicit as-of timestamp and timezone", async () => {
    render(<FinancialLedgerPage />, { wrapper: createWrapper });
    await userEvent.click(screen.getByRole("tab", { name: "Trial balance" }));
    await userEvent.type(screen.getByLabelText("As of cutoff"), "2026-10-20T12:00");
    await userEvent.clear(screen.getByLabelText("Timezone (IANA)"));
    await userEvent.type(screen.getByLabelText("Timezone (IANA)"), "America/New_York");

    await waitFor(() => expect(trialBalanceMock).toHaveBeenLastCalledWith(
      "ETB", false, "2026-10-20T12:00", "America/New_York",
    ));
  });

  it("highlights wallet balances that do not match ledger liabilities", async () => {
    render(<FinancialLedgerPage />, { wrapper: createWrapper });
    await userEvent.click(screen.getByRole("tab", { name: "Wallet reconciliation" }));

    expect(await screen.findByTestId("wallet-reconciliation-7-ETB")).toBeInTheDocument();
    await waitFor(() => expect(screen.getByText("2.00 ETB")).toBeInTheDocument());
  });

  it("shows unbalanced journals and requests the selected real or synthetic scope", async () => {
    integrityMock.mockResolvedValue({
      content: [{
        journalId: 42,
        sourceType: "WALLET_WITHDRAWAL",
        sourceId: "17",
        eventType: "WITHDRAWAL_REQUEST",
        operationId: "withdrawal-operation",
        currency: "ETB",
        synthetic: false,
        postedAt: "2026-10-20T15:07:22Z",
        lineCount: 1,
        totalDebits: "5.00",
        totalCredits: "0.00",
        difference: "5.00",
        exceptionReason: "DEBITS_DO_NOT_EQUAL_CREDITS",
      }],
      page: 0,
      size: 25,
      totalElements: 1,
      totalPages: 1,
      first: true,
      last: true,
    });
    render(<FinancialLedgerPage />, { wrapper: createWrapper });
    await userEvent.click(screen.getByRole("tab", { name: "Journal integrity" }));

    expect(await screen.findByTestId("journal-integrity-42")).toBeInTheDocument();
    expect(screen.getByText("WITHDRAWAL_REQUEST")).toBeInTheDocument();
    expect(integrityMock).toHaveBeenCalledWith("ETB", false, 0, 25);
    await userEvent.click(screen.getByRole("combobox", { name: "Journal source" }));
    await userEvent.click(await screen.findByRole("option", { name: "Synthetic-only view" }));
    await waitFor(() => expect(integrityMock).toHaveBeenLastCalledWith("ETB", true, 0, 25));
  });
});
