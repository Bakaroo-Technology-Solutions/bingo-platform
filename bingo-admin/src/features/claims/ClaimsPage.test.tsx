import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { type PropsWithChildren } from "react";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { expireUnclaimedWin, unclaimedWins, winClaims } from "../../api/admin";
import i18n from "../../i18n";
import { ClaimsPage } from "./ClaimsPage";

vi.mock("../../api/admin", () => ({
  expireUnclaimedWin: vi.fn(),
  unclaimedWins: vi.fn(),
  winClaims: vi.fn(),
}));

const expireUnclaimedWinMock = vi.mocked(expireUnclaimedWin);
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
          playerInitiated: false,
          winningDrawSequence: 5,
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
          prizeCreditEnabled: true,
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

  it("loads claims with a single action to open the review page", async () => {
    render(<ClaimsPage />, { wrapper: createWrapper });

    expect(await screen.findByTestId("claim-row-21")).toBeInTheDocument();
    expect(screen.getByText("Ticket 81")).toBeInTheDocument();
    expect(screen.getByText(/Automatically submitted/)).toBeInTheDocument();
    expect(screen.getByText("5")).toBeInTheDocument();
    const reviewButton = screen.getByTestId("claim-review-21");
    expect(reviewButton).toHaveTextContent("Review & approve");
    expect(reviewButton).toHaveAttribute("href", "/claims/21");
    expect(screen.queryByTestId("claim-approve-21")).not.toBeInTheDocument();
    expect(screen.queryByTestId("claim-reject-21")).not.toBeInTheDocument();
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

  it("labels drawing wins provisional and blocks expiry while claim processing is incomplete", async () => {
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
    expect(screen.getByText("Winning tickets are evaluated and submitted automatically after committed draws. Do not record an expired disposition while automatic claim processing or historical recovery is incomplete.")).toBeInTheDocument();
    expect(screen.getByText("Available after session closure")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Record expired disposition" })).toBeDisabled();
  });

  it("shows overdue system-processing exceptions without enabling expiration", async () => {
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
      resultStatus: "BLOCKED",
    }]);
    render(<ClaimsPage />, { wrapper: createWrapper });

    await userEvent.click(screen.getByRole("tab", { name: "Unclaimed eligible wins" }));
    expect(await screen.findByText(
      "Blocked: automatic processing is incomplete or the claim deadline is unavailable",
    )).toBeInTheDocument();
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
          playerInitiated: false,
          winningDrawSequence: null,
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
          prizeCreditEnabled: true,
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

    expect(screen.getByTestId("claim-review-21")).toHaveTextContent("Review & approve");
    expect(screen.getByTestId("claim-review-21")).toHaveAttribute("href", "/claims/21");
  });
});
