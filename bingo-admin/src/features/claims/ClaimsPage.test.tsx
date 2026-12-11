import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { type PropsWithChildren } from "react";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { adminPrizeEntitlement, approveWinClaim, expireUnclaimedWin, rejectWinClaim, unclaimedWins, winClaims } from "../../api/admin";
import i18n from "../../i18n";
import { ClaimsPage } from "./ClaimsPage";

vi.mock("../../api/admin", () => ({
  approveWinClaim: vi.fn(),
  adminPrizeEntitlement: vi.fn(),
  expireUnclaimedWin: vi.fn(),
  rejectWinClaim: vi.fn(),
  unclaimedWins: vi.fn(),
  winClaims: vi.fn(),
}));

const approveWinClaimMock = vi.mocked(approveWinClaim);
const adminPrizeEntitlementMock = vi.mocked(adminPrizeEntitlement);
const expireUnclaimedWinMock = vi.mocked(expireUnclaimedWin);
const rejectWinClaimMock = vi.mocked(rejectWinClaim);
const unclaimedWinsMock = vi.mocked(unclaimedWins);
const winClaimsMock = vi.mocked(winClaims);

function createWrapper({ children }: PropsWithChildren) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return (
    <QueryClientProvider client={queryClient}>
      <MemoryRouter>{children}</MemoryRouter>
    </QueryClientProvider>
  );
}

function createPendingClaimsWrapper({ children }: PropsWithChildren) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return (
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={["/claims?status=PENDING_REVIEW"]}>{children}</MemoryRouter>
    </QueryClientProvider>
  );
}

describe("ClaimsPage", () => {
  afterEach(cleanup);

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    winClaimsMock.mockReset();
    approveWinClaimMock.mockReset();
    adminPrizeEntitlementMock.mockReset();
    rejectWinClaimMock.mockReset();
    expireUnclaimedWinMock.mockReset();
    unclaimedWinsMock.mockReset();
    unclaimedWinsMock.mockResolvedValue([]);
    winClaimsMock.mockResolvedValue({
      content: [
        {
          id: 21,
          ticketId: 81,
          publicTicketCode: "81",
          sessionId: 15,
          claimantId: 10,
          claimedPattern: "LINE",
          status: "PENDING_REVIEW",
          serverValidationPassed: true,
          serverValidationCode: null,
          serverValidationMessage: null,
          drawSequenceSnapshot: 42,
          calledNumbersSnapshot: [1, 2, 3],
          evidenceJson: "{}",
          operationId: "claim-operation-21",
          reviewNote: null,
          reviewedBy: null,
          reviewedAt: null,
          entitlementId: null,
          prizeStatus: null,
          prizeAmount: null,
          prizeCurrency: null,
          createdAt: "2026-10-20T15:07:22Z",
          updatedAt: "2026-10-20T15:07:22Z",
        },
      ],
      page: 0,
      size: 20,
      totalElements: 42,
      totalPages: 3,
      first: true,
      last: false,
    });
  });

  it("loads claims into the table and preserves review actions", async () => {
    render(<ClaimsPage />, { wrapper: createWrapper });

    expect(await screen.findByTestId("claim-row-21")).toBeInTheDocument();
    expect(screen.getByText("Ticket 81")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Approve" })).toBeEnabled();
    expect(screen.getByRole("button", { name: "Reject" })).toBeEnabled();
    expect(screen.getByTestId("claim-approve-21")).toHaveClass("MuiButton-containedPrimary");
    expect(screen.getByTestId("claim-reject-21")).toHaveClass("MuiButton-outlinedError");
    expect(winClaimsMock).toHaveBeenCalledWith(0, 20, undefined, undefined, undefined, undefined);
    expect(screen.getByRole("tab", { name: "Win claims" })).toHaveAttribute("aria-selected", "true");
    expect(screen.getByRole("tab", { name: "Unclaimed eligible wins" })).toHaveAttribute("aria-selected", "false");
  });

  it("shows eligible unclaimed liabilities and records a reasoned expired disposition", async () => {
    unclaimedWinsMock.mockResolvedValue([{
      sessionId: 15,
      sessionName: "Friday Game",
      ticketId: 81,
      ticketCode: "81",
      playerId: 10,
      playerName: "Player One",
      pattern: "LINE",
      prizeAmount: "25.00",
      currency: "ETB",
      claimDeadline: "2020-01-01T00:00:00Z",
      sessionState: "CLOSED",
      resultStatus: "ACTIONABLE",
    }]);
    expireUnclaimedWinMock.mockResolvedValue({} as Awaited<ReturnType<typeof expireUnclaimedWin>>);
    render(<ClaimsPage />, { wrapper: createWrapper });

    await userEvent.click(screen.getByRole("tab", { name: "Unclaimed eligible wins" }));
    expect(await screen.findByRole("tabpanel", { name: "Unclaimed eligible wins" })).toBeVisible();
    expect(screen.getByText("25.00 ETB")).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText("Expired win disposition reason"), "Claim period expired");
    await userEvent.click(screen.getByRole("button", { name: "Record expired disposition" }));
    await waitFor(() => expect(expireUnclaimedWinMock).toHaveBeenCalledWith(81, "LINE", "Claim period expired", expect.any(String)));
  });

  it("labels drawing wins provisional and prevents expiry disposition before closure", async () => {
    unclaimedWinsMock.mockResolvedValue([{
      sessionId: 15,
      sessionName: "Friday Game",
      ticketId: 81,
      ticketCode: "81",
      playerId: 10,
      playerName: "Player One",
      pattern: "LINE",
      prizeAmount: "25.00",
      currency: "ETB",
      claimDeadline: null,
      sessionState: "DRAWING",
      resultStatus: "PROVISIONAL",
    }]);
    render(<ClaimsPage />, { wrapper: createWrapper });

    await userEvent.click(screen.getByRole("tab", { name: "Unclaimed eligible wins" }));
    expect(await screen.findByText("Provisional (draw in progress)")).toBeInTheDocument();
    expect(screen.getByText("Wins shown during a draw are provisional. Closed-session wins remain liabilities until claimed or staff records an expired-win disposition after the deadline.")).toBeInTheDocument();
    expect(screen.getByText("Available after session closure")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Record expired disposition" })).toBeDisabled();
  });

  it("uses the pending review status when opened from the dashboard claim metric", async () => {
    render(<ClaimsPage />, { wrapper: createPendingClaimsWrapper });

    await screen.findByTestId("claim-row-21");
    expect(winClaimsMock).toHaveBeenCalledWith(0, 20, undefined, "PENDING_REVIEW", undefined, undefined);
  });

  it("passes search and selected filters to the server and resets to page zero", async () => {
    const user = userEvent.setup();
    render(<ClaimsPage />, { wrapper: createWrapper });

    await screen.findByTestId("claim-row-21");
    await user.type(screen.getByRole("textbox", { name: "Search claim, player, ticket, or session" }), "player");
    await waitFor(() =>
      expect(winClaimsMock).toHaveBeenLastCalledWith(0, 20, "player", undefined, undefined, undefined),
    );

    await user.click(screen.getByRole("combobox", { name: "Status" }));
    await user.click(await screen.findByRole("option", { name: "Approved" }));
    await waitFor(() =>
      expect(winClaimsMock).toHaveBeenLastCalledWith(0, 20, "player", "APPROVED", undefined, undefined),
    );

    await user.click(screen.getByRole("combobox", { name: "Pattern" }));
    await user.click(await screen.findByRole("option", { name: "Full house" }));
    await waitFor(() =>
      expect(winClaimsMock).toHaveBeenLastCalledWith(0, 20, "player", "APPROVED", "FULL_HOUSE", undefined),
    );

    await user.click(screen.getByRole("combobox", { name: "Validation" }));
    await user.click(await screen.findByRole("option", { name: "Passed" }));
    await waitFor(() =>
      expect(winClaimsMock).toHaveBeenLastCalledWith(0, 20, "player", "APPROVED", "FULL_HOUSE", true),
    );
  });

  it("requests the next server page", async () => {
    const user = userEvent.setup();
    render(<ClaimsPage />, { wrapper: createWrapper });

    await screen.findByTestId("claim-row-21");
    await user.click(screen.getByRole("button", { name: "Go to next page" }));

    await waitFor(() =>
      expect(winClaimsMock).toHaveBeenLastCalledWith(1, 20, undefined, undefined, undefined, undefined),
    );
  });

  it("keeps failed claims out of approval and allows staff to record a rejection decision", async () => {
    winClaimsMock.mockResolvedValue({
      content: [
        {
          id: 21,
          ticketId: 81,
          sessionId: 15,
          claimantId: 10,
          claimedPattern: "LINE",
          status: "FAILED_SERVER_VALIDATION",
          serverValidationPassed: false,
          serverValidationCode: "INVALID_PATTERN",
          serverValidationMessage: "The claim does not match the draw.",
          drawSequenceSnapshot: 42,
          calledNumbersSnapshot: [1, 2, 3],
          evidenceJson: "{}",
          operationId: "claim-operation-21",
          reviewNote: null,
          reviewedBy: null,
          reviewedAt: null,
          entitlementId: null,
          createdAt: "2026-10-20T15:07:22Z",
          updatedAt: "2026-10-20T15:07:22Z",
        },
      ],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
      first: true,
      last: true,
    });
    render(<ClaimsPage />, { wrapper: createWrapper });
    await screen.findByTestId("claim-row-21");

    expect(screen.getByTestId("claim-approve-21")).toBeDisabled();
    expect(screen.getByTestId("claim-reject-21")).toBeEnabled();
    expect(approveWinClaimMock).not.toHaveBeenCalled();
    expect(rejectWinClaimMock).not.toHaveBeenCalled();
  });

  it("requires a review reason and reports errors without duplicate claim approval", async () => {
    const user = userEvent.setup();
    approveWinClaimMock.mockRejectedValue({
      response: { status: 403, data: { code: "ACCESS_DENIED", message: "Internal authorization detail" } },
    });
    render(<ClaimsPage />, { wrapper: createWrapper });
    await screen.findByTestId("claim-row-21");

    await user.click(screen.getByTestId("claim-approve-21"));
    expect(screen.getByRole("dialog")).toHaveTextContent(/credits the verified prize amount/i);
    const confirm = screen.getByRole("button", { name: "Confirm" });
    expect(confirm).toBeDisabled();
    const note = screen.getByRole("textbox", { name: "Validation note" });
    await user.type(note, "   ");
    expect(confirm).toBeDisabled();
    expect(approveWinClaimMock).not.toHaveBeenCalled();
    await user.clear(note);
    await user.type(note, "Verified against draw");
    expect(confirm).toBeEnabled();
    await user.click(confirm);

    await waitFor(() => expect(screen.getAllByRole("alert").some((alert) =>
      alert.textContent?.includes("You don’t have permission to perform this action."),
    )).toBe(true));
    expect(approveWinClaimMock).toHaveBeenCalledTimes(1);
  });

  it("uses a filled destructive confirmation when rejecting a claim", async () => {
    const user = userEvent.setup();
    render(<ClaimsPage />, { wrapper: createWrapper });
    await screen.findByTestId("claim-row-21");

    await user.click(screen.getByTestId("claim-reject-21"));
    await user.type(screen.getByRole("textbox", { name: "Rejection reason" }), "Duplicate claim");

    expect(screen.getByRole("button", { name: "Confirm" })).toHaveClass("MuiButton-containedError");
    expect(screen.getByRole("button", { name: "Cancel" })).not.toHaveClass("MuiButton-containedError");
  });

  it("prevents duplicate claim approval while the server request is pending", async () => {
    const user = userEvent.setup();
    approveWinClaimMock.mockReturnValue(new Promise(() => {}));
    render(<ClaimsPage />, { wrapper: createWrapper });
    await screen.findByTestId("claim-row-21");

    await user.click(screen.getByTestId("claim-approve-21"));
    await user.type(screen.getByRole("textbox", { name: "Validation note" }), "Verified");
    const confirm = screen.getByRole("button", { name: "Confirm" });
    await user.click(confirm);
    await waitFor(() => expect(confirm).toBeDisabled());
    fireEvent.click(confirm);

    expect(approveWinClaimMock).toHaveBeenCalledTimes(1);
  });

  it("confirms approval credits the wallet and opens its audit record", async () => {
    const user = userEvent.setup();
    approveWinClaimMock.mockResolvedValue({ entitlementId: 24 } as Awaited<ReturnType<typeof approveWinClaim>>);
    adminPrizeEntitlementMock.mockResolvedValue({
      id: 24, winClaimId: 21, sessionId: 15, ticketId: 81, claimantId: 10,
      prizeType: "LINE", settlementPath: "PLAYER_WALLET", status: "SETTLED",
      prizeAmount: "25.00", currency: "ETB", operationId: "entitlement-op-24",
      createdAt: "2026-10-20T15:07:22Z", settledAt: "2026-10-20T15:07:22Z", settledBy: 7,
      settlementReference: null, settlementNote: null, payoutsEnabled: true,
    });
    render(<ClaimsPage />, { wrapper: createWrapper });
    await screen.findByTestId("claim-row-21");
    await user.click(screen.getByTestId("claim-approve-21"));
    expect(screen.getByRole("dialog")).toHaveTextContent(/credits the verified prize amount/i);
    await user.type(screen.getByRole("textbox", { name: "Validation note" }), "Validated");
    await user.click(screen.getByRole("button", { name: "Confirm" }));
    const viewEntitlement = await screen.findByRole("button", { name: "View wallet credit #24" });
    await user.click(viewEntitlement);
    expect(await screen.findByText("entitlement-op-24")).toBeInTheDocument();
    expect(adminPrizeEntitlementMock).toHaveBeenCalledWith(24);
  });
});
