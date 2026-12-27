import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  playerDeposits,
  playerSupportTickets,
  playerTickets,
  playerWalletTransactions,
  playerWinClaims,
  type WalletTransactionResponse,
} from "../../api/admin";
import { PlayerActivityDialog } from "./PlayerActivityDialog";

const sessionState = vi.hoisted(() => ({
  user: {
    effectivePermissions: [] as string[],
  },
}));

vi.mock("../../api/admin", () => ({
  playerDeposits: vi.fn(),
  playerSupportTickets: vi.fn(),
  playerTickets: vi.fn(),
  playerWalletTransactions: vi.fn(),
  playerWinClaims: vi.fn(),
}));

vi.mock("../../api/session", () => ({
  hasPermission: (user: { effectivePermissions?: string[] } | null | undefined, permission: string) =>
    user?.effectivePermissions?.includes(permission) === true,
  useSession: () => sessionState,
}));

const playerDepositsMock = vi.mocked(playerDeposits);
const playerSupportTicketsMock = vi.mocked(playerSupportTickets);
const playerTicketsMock = vi.mocked(playerTickets);
const playerWalletTransactionsMock = vi.mocked(playerWalletTransactions);
const playerWinClaimsMock = vi.mocked(playerWinClaims);

function createPage<T>(content: T[], totalElements = content.length) {
  return {
    content,
    page: 0,
    size: 10,
    totalElements,
    totalPages: Math.ceil(totalElements / 10),
    first: true,
    last: totalElements <= 10,
  };
}

function createWrapper() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return function Wrapper({ children }: { children: React.ReactNode }) {
    return (
      <QueryClientProvider client={queryClient}>
        <MemoryRouter>{children}</MemoryRouter>
      </QueryClientProvider>
    );
  };
}

describe("PlayerActivityDialog", () => {
  afterEach(cleanup);

  beforeEach(() => {
    sessionState.user.effectivePermissions = [
      "FINANCE_LEDGER_VIEW",
      "FINANCE_DEPOSIT_VIEW",
      "SUPPORT_TICKET_VIEW",
      "GAME_TICKET_VIEW",
      "GAME_CLAIM_REVIEW",
    ];
    playerDepositsMock.mockReset().mockResolvedValue(createPage([]));
    playerSupportTicketsMock.mockReset().mockResolvedValue(createPage([]));
    playerTicketsMock.mockReset().mockResolvedValue(createPage([]));
    playerWalletTransactionsMock.mockReset().mockResolvedValue(createPage([]));
    playerWinClaimsMock.mockReset().mockResolvedValue(createPage([]));
  });

  it("limits activity tabs and queries to the permissions granted", async () => {
    sessionState.user.effectivePermissions = ["FINANCE_DEPOSIT_VIEW"];
    render(
      <PlayerActivityDialog
        open
        playerId={6}
        initialActivity="wallet"
        onClose={vi.fn()}
      />,
      { wrapper: createWrapper() },
    );

    expect(await screen.findByText("No records for this player.")).toBeInTheDocument();
    expect(screen.getByRole("tab", { name: "Deposits" })).toBeInTheDocument();
    expect(screen.queryByRole("tab", { name: "Wallet" })).not.toBeInTheDocument();
    expect(playerDepositsMock).toHaveBeenCalledWith(6, 0, 10);
    expect(playerWalletTransactionsMock).not.toHaveBeenCalled();
    expect(playerSupportTicketsMock).not.toHaveBeenCalled();
    expect(playerTicketsMock).not.toHaveBeenCalled();
    expect(playerWinClaimsMock).not.toHaveBeenCalled();
  });

  it("does not issue activity requests when no activity permission is granted", async () => {
    sessionState.user.effectivePermissions = [];
    render(
      <PlayerActivityDialog
        open
        playerId={6}
        initialActivity="wallet"
        onClose={vi.fn()}
      />,
      { wrapper: createWrapper() },
    );

    expect(
      await screen.findByText("You don’t have permission to view player activity."),
    ).toBeInTheDocument();
    expect(playerWalletTransactionsMock).not.toHaveBeenCalled();
    expect(playerDepositsMock).not.toHaveBeenCalled();
    expect(playerSupportTicketsMock).not.toHaveBeenCalled();
    expect(playerTicketsMock).not.toHaveBeenCalled();
    expect(playerWinClaimsMock).not.toHaveBeenCalled();
  });

  it("loads and renders rows for each player activity category", async () => {
    const user = userEvent.setup();
    playerWalletTransactionsMock.mockResolvedValue(
      createPage([
        {
          id: 1,
          operationId: "wallet-op-1",
          transactionType: "DEPOSIT_CREDIT",
          amount: "25.00",
          balanceBefore: "0.00",
          balanceAfter: "25.00",
          transferableBalanceBefore: null,
          transferableBalanceAfter: null,
          promotionalBalanceBefore: null,
          promotionalBalanceAfter: null,
          currency: "ETB",
          referenceType: "DEPOSIT",
          referenceId: null,
          note: null,
          metadataJson: null,
          createdAt: "2026-01-01T12:00:00Z",
        },
      ], 25),
    );
    playerDepositsMock.mockResolvedValue(
      createPage([
        {
          id: 2,
          operationId: "deposit-op-2",
          playerId: 6,
          receivingBankAccountId: null,
          playerDisplayName: "Player Six",
          playerPhoneNumber: null,
          submittedCashAmount: "30.00",
          currency: "ETB",
          conversionRateSnapshot: "1.00",
          calculatedCreditAmount: "30.00",
          normalizedTelebirrReference: "REF-2",
          status: "APPROVED",
          submittedAt: "2026-01-01T12:00:00Z",
          reviewedBy: null,
          reviewedAt: null,
          reviewNote: null,
          verifiedBy: null,
          verifiedAt: null,
          statementRecordedByUserId: null,
          paymentInstructions: null,
        },
      ]),
    );
    playerSupportTicketsMock.mockResolvedValue(
      createPage([
        {
          id: 3,
          ticketNumber: "SUP-3",
          requesterUserId: 6,
          subject: "Wallet help",
          category: "ACCOUNT",
          priority: "HIGH",
          status: "OPEN",
          assignedToUserId: null,
          linkedEntityType: null,
          linkedEntityId: null,
          createdAt: "2026-01-01T12:00:00Z",
          updatedAt: "2026-01-02T12:00:00Z",
        },
      ]),
    );
    playerTicketsMock.mockResolvedValue(
      createPage([
        {
          id: 4,
          sessionId: 5,
          ownerId: 6,
          publicTicketCode: "TICKET-4",
          operationId: "ticket-op-4",
          grid: [[1, 2, 3]],
          purchasedAt: "2026-01-01T12:00:00Z",
        },
      ]),
    );
    playerWinClaimsMock.mockResolvedValue(
      createPage([
        {
          id: 5,
          ticketId: 4,
          sessionId: 5,
          claimantId: 6,
          claimedPattern: "LINE",
          status: "PENDING",
          serverValidationPassed: false,
          playerInitiated: false,
          winningDrawSequence: null,
          serverValidationCode: null,
          serverValidationMessage: null,
          drawSequenceSnapshot: 10,
          calledNumbersSnapshot: [],
          evidenceJson: null,
          operationId: "claim-op-5",
          reviewNote: null,
          reviewedBy: null,
          reviewedAt: null,
          entitlementId: null,
          prizeCreditEnabled: true,
          createdAt: "2026-01-01T12:00:00Z",
          updatedAt: "2026-01-01T12:00:00Z",
        },
      ]),
    );

    render(
      <PlayerActivityDialog
        open
        playerId={6}
        initialActivity="wallet"
        onClose={vi.fn()}
      />,
      { wrapper: createWrapper() },
    );

    expect(await screen.findAllByText("25.00 ETB")).toHaveLength(2);
    expect(playerWalletTransactionsMock).toHaveBeenCalledWith(6, 0, 10);
    await user.click(screen.getByRole("tab", { name: "Deposits" }));
    expect(await screen.findByText("REF-2")).toBeInTheDocument();
    await user.click(screen.getByRole("tab", { name: "Support" }));
    expect(await screen.findByText("SUP-3")).toBeInTheDocument();
    await user.click(screen.getByRole("tab", { name: "Game tickets" }));
    expect(await screen.findByText("TICKET-4")).toBeInTheDocument();
    await user.click(screen.getByRole("tab", { name: "Win claims" }));
    expect(await screen.findByText("Failed")).toBeInTheDocument();
    expect(playerDepositsMock).toHaveBeenCalledWith(6, 0, 10);
    expect(playerSupportTicketsMock).toHaveBeenCalledWith(6, 0, 10);
    expect(playerTicketsMock).toHaveBeenCalledWith(6, 0, 10);
    expect(playerWinClaimsMock).toHaveBeenCalledWith(6, 0, 10);
  });

  it("shows loading and empty states, and allows closing", async () => {
    const user = userEvent.setup();
    let resolveWallet:
      | ((value: ReturnType<typeof createPage<WalletTransactionResponse>>) => void)
      | undefined;
    playerWalletTransactionsMock.mockReturnValue(
      new Promise((resolve) => {
        resolveWallet = resolve;
      }),
    );
    const onClose = vi.fn();

    render(
      <PlayerActivityDialog
        open
        playerId={6}
        initialActivity="wallet"
        onClose={onClose}
      />,
      { wrapper: createWrapper() },
    );

    expect(await screen.findByText("Fetching player wallet")).toBeInTheDocument();
    resolveWallet?.(createPage<WalletTransactionResponse>([]));
    expect(await screen.findByText("No records for this player.")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Close" }));
    expect(onClose).toHaveBeenCalledOnce();
  });

  it("offers retry after a load error and advances pagination", async () => {
    const user = userEvent.setup();
    playerWalletTransactionsMock
      .mockRejectedValueOnce(new Error("Request failed"))
      .mockResolvedValue(createPage([], 25));

    render(
      <PlayerActivityDialog
        open
        playerId={6}
        initialActivity="wallet"
        onClose={vi.fn()}
      />,
      { wrapper: createWrapper() },
    );

    await user.click(await screen.findByRole("button", { name: "Retry" }));
    expect(await screen.findByRole("button", { name: "Go to next page" })).toBeEnabled();
    await user.click(screen.getByRole("button", { name: "Go to next page" }));
    await waitFor(() =>
      expect(playerWalletTransactionsMock).toHaveBeenLastCalledWith(6, 1, 10),
    );
    await user.click(screen.getByRole("combobox", { name: "Rows per page:" }));
    await user.click(await screen.findByRole("option", { name: "20" }));
    await waitFor(() =>
      expect(playerWalletTransactionsMock).toHaveBeenLastCalledWith(6, 0, 20),
    );
  });

  it("shows a refresh error and retries the current activity", async () => {
    const user = userEvent.setup();
    playerWalletTransactionsMock
      .mockResolvedValueOnce(createPage([]))
      .mockRejectedValueOnce(new Error("Refresh failed"))
      .mockResolvedValue(createPage([]));

    render(
      <PlayerActivityDialog
        open
        playerId={6}
        initialActivity="wallet"
        onClose={vi.fn()}
      />,
      { wrapper: createWrapper() },
    );

    await screen.findByText("No records for this player.");
    await user.click(screen.getByTestId("list-refresh-button"));
    const alert = await screen.findByRole("alert");
    await user.click(within(alert).getByRole("button", { name: "Retry" }));
    await waitFor(() =>
      expect(playerWalletTransactionsMock).toHaveBeenLastCalledWith(6, 0, 10),
    );
  });
});
