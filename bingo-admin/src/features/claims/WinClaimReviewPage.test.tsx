import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  adminPrizeEntitlement,
  adminSessionDetail,
  adminTicketDetail,
  adminWinClaimDetail,
  approveWinClaim,
  rejectWinClaim,
  sessionDraws,
} from "../../api/admin";
import type {
  DrawEventResponse,
  GameSessionResponse,
  PrizeEntitlementResponse,
  TicketResponse,
  WinClaimResponse,
} from "../../api/admin";
import i18n from "../../i18n";
import { WinClaimReviewPage } from "./WinClaimReviewPage";

const sessionState = vi.hoisted(() => ({
  roles: [] as string[],
  permissions: ["GAME_CLAIM_REVIEW", "GAME_CLAIM_APPROVE", "GAME_CLAIM_REJECT"] as string[],
}));

vi.mock("../../api/admin", () => ({
  adminPrizeEntitlement: vi.fn(),
  adminSessionDetail: vi.fn(),
  adminTicketDetail: vi.fn(),
  adminWinClaimDetail: vi.fn(),
  approveWinClaim: vi.fn(),
  rejectWinClaim: vi.fn(),
  sessionDraws: vi.fn(),
}));

vi.mock("../../api/session", () => ({
  useSession: () => ({ user: { roles: sessionState.roles, effectivePermissions: sessionState.permissions } }),
  hasPermission: (user: { effectivePermissions?: string[] }, permission: string) =>
    user.effectivePermissions?.includes(permission) === true,
}));

const adminPrizeEntitlementMock = vi.mocked(adminPrizeEntitlement);
const adminSessionDetailMock = vi.mocked(adminSessionDetail);
const adminTicketDetailMock = vi.mocked(adminTicketDetail);
const adminWinClaimDetailMock = vi.mocked(adminWinClaimDetail);
const approveWinClaimMock = vi.mocked(approveWinClaim);
const rejectWinClaimMock = vi.mocked(rejectWinClaim);
const sessionDrawsMock = vi.mocked(sessionDraws);

const claim: WinClaimResponse = {
  id: 21,
  ticketId: 81,
  publicTicketCode: "TK-81",
  sessionId: 15,
  sessionName: "Friday Bingo",
  claimantId: 10,
  claimantDisplayName: "Test Player",
  claimantPhoneNumber: "0912345678",
  claimedPattern: "LINE",
  status: "PENDING_REVIEW",
  serverValidationPassed: true,
  playerInitiated: false,
  winningDrawSequence: 2,
  serverValidationCode: "WINNING_PATTERN_CONFIRMED",
  serverValidationMessage: null,
  drawSequenceSnapshot: 3,
  calledNumbersSnapshot: [1, 16, 31],
  evidenceJson: "{\"sequence\":3}",
  operationId: "claim-operation-21",
  reviewNote: null,
  reviewedBy: null,
  reviewedAt: null,
  entitlementId: null,
  createdAt: "2026-10-20T15:07:22Z",
  updatedAt: "2026-10-20T15:07:22Z",
  prizeCreditEnabled: true,
};

const session: GameSessionResponse = {
  version: 1,
  id: 15,
  roomId: 4,
  roomName: "Main Hall",
  sessionName: "Friday Bingo",
  state: "CLOSED",
  scheduledStartAt: "2026-10-20T14:00:00Z",
  startedAt: "2026-10-20T14:00:00Z",
  endedAt: "2026-10-20T15:00:00Z",
  ticketPrice: "50.00",
  prizePercentage: "50.00",
  currency: "ETB",
  sessionCapacity: 100,
  maxTicketsPerPlayer: 10,
  ticketSalesCloseOnSessionStart: true,
  allowMultipleWinnersPerPrize: false,
  configuredPatterns: ["LINE"],
  configuredPrizes: [{ prizeType: "LINE", amount: 250, settlementPath: "PLAYER_WALLET" }],
  ticketCount: 20,
  drawCount: 3,
  createdAt: "2026-10-20T13:00:00Z",
  updatedAt: "2026-10-20T15:00:00Z",
};

const ticket: TicketResponse = {
  id: 81,
  sessionId: 15,
  ownerId: 10,
  publicTicketCode: "TK-81",
  operationId: "ticket-operation-81",
  grid: [
    [1, 16, 31, 46, 61],
    [2, 17, 32, 47, 62],
    [3, 18, 0, 48, 63],
    [4, 19, 34, 49, 64],
    [5, 20, 35, 50, 65],
  ],
  purchasedAt: "2026-10-20T13:30:00Z",
};

const draws: DrawEventResponse[] = [
  { id: 1, sessionId: 15, sequenceNo: 1, numberDrawn: 1, operationId: "draw-1", drawnAt: "2026-10-20T14:01:00Z" },
  { id: 2, sessionId: 15, sequenceNo: 2, numberDrawn: 16, operationId: "draw-2", drawnAt: "2026-10-20T14:02:00Z" },
  { id: 3, sessionId: 15, sequenceNo: 3, numberDrawn: 31, operationId: "draw-3", drawnAt: "2026-10-20T14:03:00Z" },
];

const credit: PrizeEntitlementResponse = {
  id: 24,
  winClaimId: 21,
  sessionId: 15,
  ticketId: 81,
  claimantId: 10,
  claimantDisplayName: "Test Player",
  claimedPattern: "LINE",
  claimStatus: "APPROVED",
  sessionName: "Friday Bingo",
  publicTicketCode: "TK-81",
  prizeType: "LINE",
  settlementPath: "PLAYER_WALLET",
  status: "SETTLED",
  prizeAmount: "250.00",
  currency: "ETB",
  operationId: "credit-operation-24",
  createdAt: "2026-10-20T15:08:00Z",
  settledAt: "2026-10-20T15:08:00Z",
  settledBy: 7,
  settlementReference: null,
  settlementNote: null,
  payoutsEnabled: true,
};

function renderReviewPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={["/claims/21"]}>
        <Routes>
          <Route path="/claims/:claimId" element={<WinClaimReviewPage />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe("WinClaimReviewPage", () => {
  afterEach(cleanup);

  beforeEach(async () => {
    sessionState.roles = [];
    sessionState.permissions = ["GAME_CLAIM_REVIEW", "GAME_CLAIM_APPROVE", "GAME_CLAIM_REJECT"];
    await i18n.changeLanguage("en");
    adminPrizeEntitlementMock.mockReset();
    adminSessionDetailMock.mockReset();
    adminTicketDetailMock.mockReset();
    adminWinClaimDetailMock.mockReset();
    approveWinClaimMock.mockReset();
    rejectWinClaimMock.mockReset();
    sessionDrawsMock.mockReset();
    adminWinClaimDetailMock.mockResolvedValue(claim);
    adminSessionDetailMock.mockResolvedValue(session);
    adminTicketDetailMock.mockResolvedValue(ticket);
    sessionDrawsMock.mockResolvedValue(draws);
    adminPrizeEntitlementMock.mockResolvedValue(credit);
  });

  it("shows claim, session, ticket grid, and draw context before a decision", async () => {
    renderReviewPage();

    expect(await screen.findByRole("heading", { name: "Review claim #21" })).toBeInTheDocument();
    expect(await screen.findByText(/Friday Bingo \(#15\)/)).toBeInTheDocument();
    expect(await screen.findByText(/Main Hall \(#4\)/)).toBeInTheDocument();
    expect(screen.getByText("Automatically submitted by the system")).toBeInTheDocument();
    expect(screen.getByText("Winning draw sequence").parentElement).toHaveTextContent("2");
    expect(screen.getByText("TK-81 (#81)")).toBeInTheDocument();
    expect(screen.getByRole("table", { name: "Bingo ticket numbers" })).toBeInTheDocument();
    expect(screen.getByText("Draw history through claim")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Approve" })).toBeEnabled();
    expect(screen.getByRole("button", { name: "Reject" })).toBeEnabled();
  });

  it("blocks approval while prize credits are suspended but leaves rejection available", async () => {
    adminWinClaimDetailMock.mockResolvedValue({ ...claim, prizeCreditEnabled: false });
    renderReviewPage();

    expect(await screen.findByText(/cannot be approved until an Admin resumes crediting/i)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Approve" })).toBeDisabled();
    await waitFor(() => expect(screen.getByRole("button", { name: "Reject" })).toBeEnabled());
  });

  it("allows a permissioned finance approver to approve claims without granting rejection", async () => {
    sessionState.roles = [];
    sessionState.permissions = ["GAME_CLAIM_REVIEW", "GAME_CLAIM_APPROVE"];
    renderReviewPage();

    const approveButton = await screen.findByRole("button", { name: "Approve" });
    await waitFor(() => expect(approveButton).toBeEnabled());
    expect(screen.queryByRole("button", { name: "Reject" })).not.toBeInTheDocument();
  });

  it("does not grant claim actions to a legacy admin role without explicit permissions", async () => {
    sessionState.permissions = [];
    renderReviewPage();

    expect(await screen.findByRole("button", { name: "Approve" })).toBeDisabled();
    expect(screen.queryByRole("button", { name: "Reject" })).not.toBeInTheDocument();
  });

  it("requires a rejection reason from the dropdown", async () => {
    const user = userEvent.setup();
    rejectWinClaimMock.mockResolvedValue({ ...claim, status: "REJECTED" });
    renderReviewPage();

    await screen.findByText(/Main Hall \(#4\)/);
    await user.click(await screen.findByRole("button", { name: "Reject" }));
    expect(screen.queryByRole("combobox", { name: "Decision" })).not.toBeInTheDocument();
    expect(screen.queryByRole("textbox", { name: "Rejection reason" })).not.toBeInTheDocument();
    const confirmButton = screen.getByRole("button", { name: "Confirm" });
    expect(confirmButton).toBeDisabled();
    const rejectionReason =
      "Claimed pattern does not match the ticket.";
    await user.click(screen.getByRole("combobox", { name: "Rejection reason" }));
    await user.click(await screen.findByRole("option", { name: rejectionReason }));
    expect(confirmButton).toBeEnabled();
    await user.click(confirmButton);

    await waitFor(() => {
      expect(rejectWinClaimMock).toHaveBeenCalledWith(21, {
        reviewNote: rejectionReason,
        idempotencyKey: expect.any(String),
      });
    });
    expect(approveWinClaimMock).not.toHaveBeenCalled();
    expect(await screen.findByText("Claim rejected successfully.")).toBeInTheDocument();
  });

  it("approves only after validation context loads and exposes the wallet credit audit", async () => {
    const user = userEvent.setup();
    adminWinClaimDetailMock
      .mockResolvedValueOnce(claim)
      .mockResolvedValue({ ...claim, status: "APPROVED", entitlementId: 24 });
    approveWinClaimMock.mockResolvedValue({ ...claim, status: "APPROVED", entitlementId: 24 });
    renderReviewPage();

    await screen.findByText(/Main Hall \(#4\)/);
    await user.click(await screen.findByRole("button", { name: "Approve" }));
    const validationNote =
      "The winning pattern was confirmed against the draw history.";
    await user.click(screen.getByRole("combobox", { name: "Validation note" }));
    await user.click(await screen.findByRole("option", { name: validationNote }));
    await user.click(screen.getByRole("button", { name: "Confirm" }));

    await waitFor(() => {
      expect(approveWinClaimMock).toHaveBeenCalledWith(21, {
        reviewNote: validationNote,
        idempotencyKey: expect.any(String),
      });
    });
    await user.click(await screen.findByRole("button", { name: "View prize entitlement #24" }));
    expect(await screen.findByText("credit-operation-24")).toBeInTheDocument();
    const creditDialog = screen.getByRole("dialog");
    expect(within(creditDialog).getByText("Test Player")).toBeInTheDocument();
    expect(await within(creditDialog).findByText("0912345678")).toBeInTheDocument();
    expect(adminPrizeEntitlementMock).toHaveBeenCalledWith(24);
  });
});
