import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { type PropsWithChildren } from "react";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  playerDeposits,
  playerDetail,
  reviewWalletAdjustmentRequest,
  submitWalletAdjustmentRequest,
  updatePlayerStatus,
  walletAdjustmentHistory,
} from "../../api/admin";
import { ApiError } from "../../api/types";
import { PlayerDetailPage } from "./PlayerDetailPage";

const sessionState = vi.hoisted(() => ({
  user: {
    effectivePermissions: [] as string[],
  },
}));

vi.mock("../../api/admin", () => ({
  submitWalletAdjustmentRequest: vi.fn(),
  reviewWalletAdjustmentRequest: vi.fn(),
  walletAdjustmentHistory: vi.fn(),
  updatePlayerStatus: vi.fn(),
  playerDeposits: vi.fn(),
  playerDetail: vi.fn(),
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

const submitWalletAdjustmentRequestMock = vi.mocked(submitWalletAdjustmentRequest);
const reviewWalletAdjustmentRequestMock = vi.mocked(reviewWalletAdjustmentRequest);
const walletAdjustmentHistoryMock = vi.mocked(walletAdjustmentHistory);
const playerDepositsMock = vi.mocked(playerDeposits);
const playerDetailMock = vi.mocked(playerDetail);
const updatePlayerStatusMock = vi.mocked(updatePlayerStatus);

const player = {
  id: 6,
  displayName: "Player Six",
  normalizedPhone: "251911000006",
  email: "player6@example.test",
  roles: ["PLAYER"] as "PLAYER"[],
  status: "ACTIVE",
  createdAt: "2026-01-01T00:00:00Z",
  updatedAt: "2026-10-20T00:00:00Z",
  walletCurrency: "ETB",
  walletAvailableBalance: "125.00",
  walletPromotionalBalance: "20.00",
  walletTransactionCount: 19,
  depositClaimCount: 2,
  supportTicketCount: 1,
  ticketCount: 8,
  winClaimCount: 1,
};

function createWrapper({ children }: PropsWithChildren) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return (
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={["/players/6"]}>
        <Routes>
          <Route path="/players/:playerId" element={children} />
          <Route path="/players" element={<div>Players list destination</div>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>
  );
}

describe("PlayerDetailPage", () => {
  afterEach(cleanup);

  beforeEach(() => {
    sessionState.user.effectivePermissions = [
      "FINANCE_WALLET_ADJUSTMENT_VIEW",
      "FINANCE_WALLET_ADJUSTMENT_REQUEST",
      "FINANCE_WALLET_ADJUSTMENT_APPROVE",
      "FINANCE_WALLET_ADJUSTMENT_REJECT",
      "FINANCE_LEDGER_VIEW",
      "FINANCE_DEPOSIT_VIEW",
      "SUPPORT_TICKET_VIEW",
      "GAME_TICKET_VIEW",
      "GAME_CLAIM_REVIEW",
    ];
    playerDetailMock.mockReset();
    submitWalletAdjustmentRequestMock.mockReset();
    reviewWalletAdjustmentRequestMock.mockReset();
    walletAdjustmentHistoryMock.mockReset().mockResolvedValue([]);
    updatePlayerStatusMock.mockReset();
    playerDepositsMock.mockReset();
    playerDetailMock.mockResolvedValue(player);
    submitWalletAdjustmentRequestMock.mockResolvedValue({
      id: 71,
      playerId: 6,
      makerUserId: 4,
      amount: "-12.50",
      currency: "ETB",
      reason: "Support correction",
      supportingReference: "CASE-18",
      status: "PENDING",
      operationId: "adjustment-op-1",
      checkerUserId: null,
      reviewNote: null,
      submittedAt: "2026-10-20T00:00:00Z",
      reviewedAt: null,
      journalId: null,
      postingReference: null,
      balanceBefore: null,
      balanceAfter: null,
      simulated: false,
    });
    updatePlayerStatusMock.mockResolvedValue({
      playerId: 6,
      status: "PENDING",
      updatedAt: "2026-10-23T00:00:00Z",
    });
  });

  it("shows player contact, status, wallet balances, and activity totals", async () => {
    const user = userEvent.setup();
    render(<PlayerDetailPage />, { wrapper: createWrapper });

    expect(await screen.findByText("Player Six")).toBeInTheDocument();

    await user.click(screen.getByRole("tab", { name: "Account details" }));
    const accountPanel = screen.getByRole("tabpanel", { name: "Account details" });
    expect(within(accountPanel).getByText("player6@example.test")).toBeVisible();

    await user.click(screen.getByRole("tab", { name: "Wallet & adjustments" }));
    const walletPanel = screen.getByRole("tabpanel", { name: "Wallet & adjustments" });
    expect(within(walletPanel).getByText("125.00 ETB")).toBeVisible();
    expect(within(walletPanel).getByText("20.00 ETB")).toBeVisible();

    await user.click(screen.getByRole("tab", { name: "Activity" }));
    const activityPanel = screen.getByRole("tabpanel", { name: "Activity" });
    expect(within(activityPanel).getByText("19")).toBeVisible();
    expect(screen.getByText("Player Six")).toBeInTheDocument();
  });

  it("only allows active players to become suspended", async () => {
    const user = userEvent.setup();
    render(<PlayerDetailPage />, { wrapper: createWrapper });

    await user.click(await screen.findByRole("button", { name: "Change account status" }));
    await user.click(screen.getByRole("combobox", { name: "Account status" }));
    expect(await screen.findByRole("option", { name: "Suspended" })).toBeInTheDocument();
    expect(screen.queryByRole("option", { name: "Active" })).not.toBeInTheDocument();
    expect(screen.queryByRole("option", { name: "Pending" })).not.toBeInTheDocument();
    expect(screen.queryByRole("option", { name: "Disabled" })).not.toBeInTheDocument();
    await user.click(screen.getByRole("option", { name: "Suspended" }));
    const save = screen.getByRole("button", { name: "Save status" });
    expect(save).toBeDisabled();
    await user.click(screen.getByRole("combobox", { name: "Reason" }));
    await user.click(await screen.findByRole("option", { name: "Suspected fraudulent activity" }));
    expect(save).toBeEnabled();
    await user.click(save);

    await waitFor(() =>
      expect(updatePlayerStatusMock).toHaveBeenCalledWith(
        6,
        "SUSPENDED",
        "SUSPECTED_FRAUD",
      ),
    );
  });

  it("only allows suspended players to become active", async () => {
    const user = userEvent.setup();
    playerDetailMock.mockResolvedValue({ ...player, status: "SUSPENDED" });
    render(<PlayerDetailPage />, { wrapper: createWrapper });

    await user.click(await screen.findByRole("button", { name: "Change account status" }));
    await user.click(screen.getByRole("combobox", { name: "Account status" }));
    expect(await screen.findByRole("option", { name: "Active" })).toBeInTheDocument();
    expect(screen.queryByRole("option", { name: "Pending" })).not.toBeInTheDocument();
    expect(screen.queryByRole("option", { name: "Suspended" })).not.toBeInTheDocument();
    expect(screen.queryByRole("option", { name: "Disabled" })).not.toBeInTheDocument();
    await user.click(screen.getByRole("option", { name: "Active" }));
    const save = screen.getByRole("button", { name: "Save status" });
    expect(save).toBeDisabled();
    await user.type(screen.getByRole("textbox", { name: "Reason" }), "Review complete");
    expect(save).toBeEnabled();
    await user.click(save);

    await waitFor(() =>
      expect(updatePlayerStatusMock).toHaveBeenCalledWith(
        6,
        "ACTIVE",
        "Review complete",
      ),
    );
  });

  it.each(["PENDING", "DISABLED"])(
    "does not allow account status changes from %s",
    async (status) => {
      playerDetailMock.mockResolvedValue({ ...player, status });
      render(<PlayerDetailPage />, { wrapper: createWrapper });

      expect(
        await screen.findByRole("button", { name: "Change account status" }),
      ).toBeDisabled();
    },
  );

  it("keeps a back-to-players button available while the profile is loading", async () => {
    const user = userEvent.setup();
    playerDetailMock.mockReturnValue(new Promise(() => {}));
    render(<PlayerDetailPage />, { wrapper: createWrapper });

    await screen.findByText("Fetching player profile");
    await user.click(screen.getByRole("link", { name: "Back to players" }));

    expect(screen.getByText("Players list destination")).toBeInTheDocument();
  });

  it("opens the selected player's deposit history from the summary", async () => {
    const user = userEvent.setup();
    playerDepositsMock.mockResolvedValue({
      content: [
        {
          id: 61,
          receivingBankAccountId: 7,
          operationId: "deposit-op-61",
          playerId: 6,
          playerDisplayName: "Player Six",
          playerPhoneNumber: "+251911000006",
          submittedCashAmount: "50.00",
          currency: "ETB",
          conversionRateSnapshot: "1.00",
          calculatedCreditAmount: "50.00",
          normalizedTelebirrReference: "REF-PLAYER-6",
          status: "APPROVED",
          submittedAt: "2026-10-01T10:00:00Z",
          reviewedBy: 1,
          reviewedAt: "2026-10-01T11:00:00Z",
          reviewNote: "Verified",
          verifiedBy: 3,
          verifiedAt: "2026-10-01T10:30:00Z",
          statementRecordedByUserId: 2,
          paymentInstructions: null,
        },
      ],
      page: 0,
      size: 10,
      totalElements: 1,
      totalPages: 1,
      first: true,
      last: true,
    });

    render(<PlayerDetailPage />, { wrapper: createWrapper });
    await screen.findByText("Player Six");
    await user.click(screen.getByRole("button", { name: "View deposits details" }));

    expect(await screen.findByText("REF-PLAYER-6")).toBeInTheDocument();
    expect(playerDepositsMock).toHaveBeenCalledWith(6, 0, 10);
  });

  it("submits a debit request with a required supporting reference", async () => {
    const user = userEvent.setup();
    render(<PlayerDetailPage />, { wrapper: createWrapper });

    await screen.findByText("Player Six");
    await user.click(screen.getByRole("button", { name: "Adjust wallet" }));
    await user.click(screen.getByRole("combobox", { name: "Direction" }));
    await user.click(await screen.findByRole("option", { name: "Debit" }));
    await user.type(screen.getByRole("spinbutton", { name: "Amount" }), "12.50");
    await user.type(screen.getByRole("textbox", { name: "Reason" }), "Support correction");
    await user.type(screen.getByRole("textbox", { name: "Reference" }), "CASE-18");
    await user.click(screen.getByRole("button", { name: "Review" }));
    await user.click(await screen.findByRole("button", { name: "Submit request" }));

    await waitFor(() =>
      expect(submitWalletAdjustmentRequestMock).toHaveBeenCalledWith(6, expect.objectContaining({
        amount: -12.5,
        currency: "ETB",
        reason: "Support correction",
        supportingReference: "CASE-18",
      })),
    );
    expect(await screen.findByText(/wallet balance has not changed/i)).toBeInTheDocument();
  });

  it("does not fetch or display wallet adjustment history without view permission", async () => {
    sessionState.user.effectivePermissions = [
      "FINANCE_WALLET_ADJUSTMENT_REQUEST",
    ];
    render(<PlayerDetailPage />, { wrapper: createWrapper });

    expect(await screen.findByText("Player Six")).toBeInTheDocument();
    expect(screen.queryByText("Wallet adjustment requests")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Adjust wallet" })).toBeEnabled();
    expect(walletAdjustmentHistoryMock).not.toHaveBeenCalled();
  });

  it("submits a wallet credit request as a positive amount", async () => {
    const user = userEvent.setup();
    render(<PlayerDetailPage />, { wrapper: createWrapper });
    await screen.findByText("Player Six");
    await user.click(screen.getByRole("button", { name: "Adjust wallet" }));
    await user.type(screen.getByRole("spinbutton", { name: "Amount" }), "25.75");
    await user.type(screen.getByRole("textbox", { name: "Reason" }), "Approved correction");
    await user.type(screen.getByRole("textbox", { name: "Reference" }), "CASE-25");
    await user.click(screen.getByRole("button", { name: "Review" }));
    await user.click(await screen.findByRole("button", { name: "Submit request" }));

    await waitFor(() =>
      expect(submitWalletAdjustmentRequestMock).toHaveBeenCalledWith(6, expect.objectContaining({
        amount: 25.75,
        currency: "ETB",
        reason: "Approved correction",
        supportingReference: "CASE-25",
      })),
    );
  });

  it("allows a checker to review a pending adjustment request", async () => {
    const user = userEvent.setup();
    walletAdjustmentHistoryMock.mockResolvedValue([
      {
        id: 71,
        playerId: 6,
        makerUserId: 4,
        amount: "25.00",
        currency: "ETB",
        reason: "Correction",
        supportingReference: "CASE-71",
        status: "PENDING",
        operationId: "adjustment-op-71",
        checkerUserId: null,
        reviewNote: null,
        submittedAt: "2026-10-20T00:00:00Z",
        reviewedAt: null,
        journalId: null,
        postingReference: null,
        balanceBefore: null,
        balanceAfter: null,
        simulated: false,
      },
    ]);
    reviewWalletAdjustmentRequestMock.mockResolvedValue({} as Awaited<
      ReturnType<typeof reviewWalletAdjustmentRequest>
    >);
    render(<PlayerDetailPage />, { wrapper: createWrapper });

    await screen.findByText("Player Six");
    await user.click(screen.getByRole("tab", { name: "Wallet & adjustments" }));
    expect(await screen.findByText("Reason: Correction")).toBeInTheDocument();
    expect(screen.getByText("Supporting reference: CASE-71")).toBeInTheDocument();
    await user.click(await screen.findByRole("button", { name: "Approve request" }));
    await user.type(screen.getByRole("textbox", { name: "Checker review note" }), "Evidence reviewed");
    await user.click(screen.getByRole("button", { name: "Approve" }));

    await waitFor(() =>
      expect(reviewWalletAdjustmentRequestMock).toHaveBeenCalledWith(71, "approve", "Evidence reviewed", expect.any(String)),
    );
  });

  it("rejects zero-value adjustments and reports an API permission error", async () => {
    const user = userEvent.setup();
    submitWalletAdjustmentRequestMock.mockRejectedValue({
      response: { status: 403, data: { code: "ACCESS_DENIED", message: "Internal authorization detail" } },
    });
    render(<PlayerDetailPage />, { wrapper: createWrapper });
    await screen.findByText("Player Six");
    await user.click(screen.getByRole("button", { name: "Adjust wallet" }));
    await user.type(screen.getByRole("spinbutton", { name: "Amount" }), "0");
    await user.type(screen.getByRole("textbox", { name: "Reason" }), "Invalid adjustment");
    expect(screen.getByRole("button", { name: "Review" })).toBeDisabled();

    await user.clear(screen.getByRole("spinbutton", { name: "Amount" }));
    await user.type(screen.getByRole("spinbutton", { name: "Amount" }), "4");
    await user.type(screen.getByRole("textbox", { name: "Reference" }), "CASE-4");
    await user.click(screen.getByRole("button", { name: "Review" }));
    await user.click(await screen.findByRole("button", { name: "Submit request" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "You don’t have permission to perform this action.",
    );
  });

  it("prevents duplicate wallet adjustments while the confirmation is pending", async () => {
    const user = userEvent.setup();
    submitWalletAdjustmentRequestMock.mockReturnValue(new Promise(() => {}));
    render(<PlayerDetailPage />, { wrapper: createWrapper });
    await screen.findByText("Player Six");
    await user.click(screen.getByRole("button", { name: "Adjust wallet" }));
    await user.type(screen.getByRole("spinbutton", { name: "Amount" }), "5");
    await user.type(screen.getByRole("textbox", { name: "Reason" }), "Pending adjustment");
    await user.type(screen.getByRole("textbox", { name: "Reference" }), "CASE-5");
    await user.click(screen.getByRole("button", { name: "Review" }));

    const confirm = await screen.findByRole("button", { name: "Submit request" });
    await user.click(confirm);
    await waitFor(() => expect(confirm).toBeDisabled());
    fireEvent.click(confirm);

    expect(submitWalletAdjustmentRequestMock).toHaveBeenCalledTimes(1);
  });

  it("reuses the idempotency key when retrying an uncertain adjustment submission", async () => {
    const user = userEvent.setup();
    submitWalletAdjustmentRequestMock
      .mockRejectedValueOnce(new ApiError("unknown", { outcomeUnknown: true }))
      .mockResolvedValueOnce({ id: 90 } as Awaited<ReturnType<typeof submitWalletAdjustmentRequest>>);
    render(<PlayerDetailPage />, { wrapper: createWrapper });
    await screen.findByText("Player Six");
    await user.click(screen.getByRole("button", { name: "Adjust wallet" }));
    await user.type(screen.getByRole("spinbutton", { name: "Amount" }), "5");
    await user.type(screen.getByRole("textbox", { name: "Reason" }), "Retry correction");
    await user.type(screen.getByRole("textbox", { name: "Reference" }), "CASE-90");
    await user.click(screen.getByRole("button", { name: "Review" }));
    await user.click(await screen.findByRole("button", { name: "Submit request" }));
    await screen.findByRole("button", { name: "Retry same request" });
    await user.click(screen.getByRole("button", { name: "Retry same request" }));
    await waitFor(() => expect(submitWalletAdjustmentRequestMock).toHaveBeenCalledTimes(2));
    const firstKey = submitWalletAdjustmentRequestMock.mock.calls[0][1].idempotencyKey;
    const retryKey = submitWalletAdjustmentRequestMock.mock.calls[1][1].idempotencyKey;
    expect(firstKey).toBeTruthy();
    expect(retryKey).toBe(firstKey);
  });
});
