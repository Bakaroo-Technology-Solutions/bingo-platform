import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  playerDetail,
  postDraw,
  sessionDetail,
  sessionDraws,
  sessionSettlementReconciliation,
  sessionWinners,
  updateSessionState,
} from "../../api/admin";
import { parseApiError } from "../../api/types";
import { SessionDetailPage } from "./SessionDetailPage";

const sessionState = vi.hoisted(() => ({
  roles: ["ADMIN"] as string[],
  permissions: ["GAME_SESSION_START", "GAME_SESSION_UPDATE", "GAME_SESSION_CANCEL", "FINANCE_LEDGER_VIEW"] as string[],
}));

vi.mock("../../api/admin", () => ({
  postDraw: vi.fn(),
  playerDetail: vi.fn(),
  sessionDetail: vi.fn(),
  sessionDraws: vi.fn(),
  sessionSettlementReconciliation: vi.fn(),
  sessionWinners: vi.fn(),
  updateSessionState: vi.fn(),
}));

vi.mock("../../api/session", () => ({
  useSession: () => ({
    accessToken: "test-token",
    user: { roles: sessionState.roles, effectivePermissions: sessionState.permissions },
  }),
  hasPermission: (user: { effectivePermissions?: string[] }, permission: string) =>
    user.effectivePermissions?.includes(permission) === true,
  consumeSessionExpired: () => false,
}));

vi.mock("./liveDrawSocket", () => ({
  connectLiveDrawStream: () => ({ close: vi.fn() }),
}));

describe("SessionDetailPage automatic draws", () => {
  afterEach(cleanup);

  const sessionFixture = (state = "STARTED") => ({
    id: 9,
    version: 0,
    roomId: 2,
    roomName: "Main Hall",
    sessionName: "Evening Bingo",
    state,
    scheduledStartAt: "2026-10-25T10:00:00Z",
    startedAt: "2026-10-25T10:00:00Z",
    endedAt: state === "CLOSED" ? "2026-10-25T10:20:00Z" : null,
    ticketPrice: "4.00",
    prizePercentage: "10.00",
    currency: "ETB",
    sessionCapacity: 50,
    maxTicketsPerPlayer: 10,
    ticketSalesCloseOnSessionStart: true,
    allowMultipleWinnersPerPrize: false,
    configuredPatterns: ["LINE"],
    configuredPrizes: [],
    ticketCount: 10,
    drawCount: 0,
    createdAt: "2026-10-25T09:00:00Z",
    updatedAt: "2026-10-25T10:00:00Z",
  });

  beforeEach(() => {
    vi.clearAllMocks();
    sessionState.roles = ["ADMIN"];
    sessionState.permissions = ["GAME_SESSION_START", "GAME_SESSION_UPDATE", "GAME_SESSION_CANCEL", "FINANCE_LEDGER_VIEW"];
    vi.mocked(sessionDetail).mockResolvedValue(sessionFixture());
    vi.mocked(sessionDraws).mockResolvedValue([]);
    vi.mocked(sessionSettlementReconciliation).mockResolvedValue({
      sessionId: 9,
      reconciled: true,
      exceptions: {},
    });
    vi.mocked(sessionWinners).mockResolvedValue([]);
    vi.mocked(postDraw).mockResolvedValue({
      id: 41,
      sessionId: 9,
      sequenceNo: 1,
      numberDrawn: 57,
      operationId: "draw-op-41",
      drawnAt: "2026-10-25T10:00:10Z",
    });
  });

  it("shows closed-session winners and opens basic player details", async () => {
    vi.mocked(sessionDetail).mockResolvedValue(sessionFixture("CLOSED"));
    vi.mocked(sessionWinners).mockResolvedValue([
      { playerId: 25, displayName: "Winner Player", patterns: ["LINE"] },
    ]);
    vi.mocked(playerDetail).mockResolvedValue({
      id: 25,
      displayName: "Winner Player",
      normalizedPhone: "+251911000025",
      email: "winner@example.com",
      roles: ["PLAYER"],
      status: "ACTIVE",
      createdAt: "2026-10-01T10:00:00Z",
      updatedAt: "2026-10-01T10:00:00Z",
      walletCurrency: "ETB",
      walletAvailableBalance: "0.00",
      walletPromotionalBalance: "0.00",
      walletTransactionCount: 0,
      depositClaimCount: 0,
      supportTicketCount: 0,
      ticketCount: 1,
      winClaimCount: 1,
    });
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/sessions/9"]}>
          <Routes>
            <Route path="/sessions/:sessionId" element={<SessionDetailPage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    expect(await screen.findByTestId("session-winners")).toHaveTextContent(
      "Winner Player",
    );
    expect(sessionWinners).toHaveBeenCalledWith(9);
    fireEvent.click(screen.getByRole("button", { name: "Winner Player" }));

    const dialog = await screen.findByRole("dialog");
    expect(await screen.findByText("+251911000025")).toBeInTheDocument();
    expect(screen.getByText("winner@example.com")).toBeInTheDocument();
    expect(dialog).toHaveTextContent("Player ID");
    expect(dialog).toHaveTextContent("Account status");
    expect(playerDetail).toHaveBeenCalledWith(25);
  });

  it("shows session reconciliation exceptions without changing financial records", async () => {
    vi.mocked(sessionDetail).mockResolvedValue(sessionFixture("CLOSED"));
    vi.mocked(sessionSettlementReconciliation).mockResolvedValue({
      sessionId: 9,
      reconciled: false,
      exceptions: { MISSING_TICKET_JOURNAL: 1, WALLET_LEDGER_DISCREPANCY: 2 },
    });
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/sessions/9"]}>
          <Routes>
            <Route path="/sessions/:sessionId" element={<SessionDetailPage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    fireEvent.click(await screen.findByRole("button", {
      name: "Check settlement reconciliation",
    }));

    expect(await screen.findByText("MISSING_TICKET_JOURNAL: 1")).toBeInTheDocument();
    expect(screen.getByText("WALLET_LEDGER_DISCREPANCY: 2")).toBeInTheDocument();
    expect(screen.getByText(/no records were changed/i)).toBeInTheDocument();
    expect(sessionSettlementReconciliation).toHaveBeenCalledWith(9);
  });

  it("keeps manual Start available when an open session's scheduled start has passed", async () => {
    vi.mocked(sessionDetail).mockResolvedValue({
      ...sessionFixture("OPEN"),
      scheduledStartAt: new Date(Date.now() - 60_000).toISOString(),
      startedAt: null,
    });
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/sessions/9"]}>
          <Routes>
            <Route path="/sessions/:sessionId" element={<SessionDetailPage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    expect(await screen.findByRole("link", { name: "Edit" })).toHaveAttribute(
      "href",
      "/sessions/9/edit",
    );
    expect(screen.getByRole("button", { name: "Start" })).toBeEnabled();
    expect(screen.getByRole("button", { name: "Cancel" })).toBeInTheDocument();
  });

  it("allows manual start before an open session's scheduled start", async () => {
    const user = userEvent.setup();
    vi.mocked(sessionDetail).mockResolvedValue({
      ...sessionFixture("OPEN"),
      scheduledStartAt: "2099-10-25T10:00:00Z",
      startedAt: null,
    });
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/sessions/9"]}>
          <Routes>
            <Route path="/sessions/:sessionId" element={<SessionDetailPage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    await user.click(await screen.findByTestId("session-transition-started"));

    await waitFor(() =>
      expect(updateSessionState).toHaveBeenCalledWith(
        9,
        "STARTED",
        0,
        expect.any(String),
      ),
    );
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("shows why an open session with no tickets cannot be started", async () => {
    const user = userEvent.setup();
    vi.mocked(sessionDetail).mockResolvedValue({
      ...sessionFixture("OPEN"),
      ticketCount: 0,
      startedAt: null,
    });
    vi.mocked(updateSessionState).mockRejectedValue(
      parseApiError({
        response: { status: 409, data: { code: "SESSION_NO_TICKETS_SOLD" } },
      }),
    );
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/sessions/9"]}>
          <Routes>
            <Route path="/sessions/:sessionId" element={<SessionDetailPage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    await user.click(await screen.findByTestId("session-transition-started"));

    expect(
      await screen.findByText(
        "This game cannot be started because no tickets have been sold.",
      ),
    ).toBeInTheDocument();
  });

  it("previews configured patterns from session details", async () => {
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/sessions/21"]}>
          <Routes>
            <Route path="/sessions/:sessionId" element={<SessionDetailPage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    await screen.findByText("Evening Bingo");
    fireEvent.click(await screen.findByRole("button", { name: "Preview pattern" }));
    expect(
      await screen.findByRole("dialog", { name: "Pattern preview: Line" }),
    ).toBeInTheDocument();
  });

  it("retries a manual draw after a lost response with the same key and shows the server result", async () => {
    vi.mocked(postDraw).mockRejectedValueOnce(new Error("Network response lost"));
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/sessions/9"]}>
          <Routes>
            <Route path="/sessions/:sessionId" element={<SessionDetailPage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    const drawButton = await screen.findByRole("button", { name: "Draw next number" });
    expect(screen.getByText(/Earliest completion; split ties/)).toBeInTheDocument();
    expect(screen.queryByLabelText(/number drawn/i)).not.toBeInTheDocument();
    fireEvent.click(drawButton);

    await waitFor(() => expect(postDraw).toHaveBeenCalledWith(9, expect.any(String)));
    await screen.findByText("Something went wrong. Please try again.");
    const firstKey = vi.mocked(postDraw).mock.calls[0][1];
    fireEvent.click(screen.getByRole("button", { name: "Draw next number" }));
    await waitFor(() => expect(postDraw).toHaveBeenCalledTimes(2));
    expect(vi.mocked(postDraw).mock.calls[1][1]).toBe(firstKey);
    expect(await screen.findByTestId("automatic-draw-result")).toHaveTextContent("Server drew 57 at sequence 1");
  });

  it("prevents a second request while the automatic draw is pending", async () => {
    vi.mocked(postDraw).mockReturnValue(new Promise(() => {}));
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/sessions/9"]}>
          <Routes>
            <Route path="/sessions/:sessionId" element={<SessionDetailPage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    const drawButton = await screen.findByRole("button", { name: "Draw next number" });
    fireEvent.click(drawButton);
    const pendingButton = await screen.findByRole("button", { name: "Drawing…" });
    expect(pendingButton).toBeDisabled();
    fireEvent.click(pendingButton);
    expect(postDraw).toHaveBeenCalledTimes(1);
  });

  it("renders draw history as compact, scrollable sequence chips", async () => {
    vi.mocked(sessionDraws).mockResolvedValue([
      {
        id: 41,
        sessionId: 9,
        sequenceNo: 1,
        numberDrawn: 57,
        operationId: "draw-op-41",
        drawnAt: "2026-10-25T10:00:10Z",
      },
      {
        id: 42,
        sessionId: 9,
        sequenceNo: 2,
        numberDrawn: 14,
        operationId: "draw-op-42",
        drawnAt: "2026-10-25T10:00:20Z",
      },
    ]);
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/sessions/9"]}>
          <Routes>
            <Route path="/sessions/:sessionId" element={<SessionDetailPage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    expect(await screen.findByTestId("draw-history")).toBeInTheDocument();
    expect(screen.getByTestId("draw-history-chip-1")).toHaveTextContent("#1");
    expect(screen.getByTestId("draw-history-chip-2")).toHaveTextContent("#2");
    expect(screen.getByTestId("draw-history-number-1")).toHaveTextContent("57");
    expect(screen.getByTestId("draw-history-number-2")).toHaveTextContent("14");
    expect(screen.getByTestId("draw-history-number-1")).toHaveStyle({
      fontWeight: "800",
    });
    expect(screen.queryByText("draw-op-41")).not.toBeInTheDocument();
  });

  it("does not allow SUPPORT users to trigger draws", async () => {
    sessionState.roles = ["SUPPORT"];
    sessionState.permissions = [];
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/sessions/9"]}>
          <Routes>
            <Route path="/sessions/:sessionId" element={<SessionDetailPage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    await screen.findAllByText("Live draw");
    expect(screen.queryByTestId("automatic-draw-button")).not.toBeInTheDocument();
    expect(postDraw).not.toHaveBeenCalled();
  });
});
