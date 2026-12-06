import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { postDraw, sessionDetail, sessionDraws, sessionWinningTickets } from "../../api/admin";
import { SessionDetailPage } from "./SessionDetailPage";

const sessionState = vi.hoisted(() => ({ roles: ["ADMIN"] as string[] }));

vi.mock("../../api/admin", () => ({
  postDraw: vi.fn(),
  sessionDetail: vi.fn(),
  sessionDraws: vi.fn(),
  sessionWinningTickets: vi.fn(),
  updateSessionState: vi.fn(),
}));

vi.mock("../../api/session", () => ({
  useSession: () => ({
    accessToken: "test-token",
    user: { roles: sessionState.roles },
  }),
  consumeSessionExpired: () => false,
}));

vi.mock("./liveDrawSocket", () => ({
  connectLiveDrawStream: () => ({ close: vi.fn() }),
}));

describe("SessionDetailPage automatic draws", () => {
  afterEach(cleanup);

  beforeEach(() => {
    vi.clearAllMocks();
    sessionState.roles = ["ADMIN"];
    vi.mocked(sessionDetail).mockResolvedValue({
      id: 9,
      version: 0,
      roomId: 2,
      roomName: "Main Hall",
      sessionName: "Evening Bingo",
      state: "STARTED",
      scheduledStartAt: "2026-10-25T10:00:00Z",
      startedAt: "2026-10-25T10:00:00Z",
      endedAt: null,
      ticketPrice: "4.00",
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
    vi.mocked(sessionDraws).mockResolvedValue([]);
    vi.mocked(sessionWinningTickets).mockResolvedValue([]);
    vi.mocked(postDraw).mockResolvedValue({
      id: 41,
      sessionId: 9,
      sequenceNo: 1,
      numberDrawn: 57,
      operationId: "draw-op-41",
      drawnAt: "2026-10-25T10:00:10Z",
    });
  });

  it("has no number entry and displays the server-selected result", async () => {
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
    expect(screen.getByText("In progress")).toBeInTheDocument();
    expect(screen.getByText(/Earliest completion; split ties/)).toBeInTheDocument();
    expect(screen.queryByLabelText(/number drawn/i)).not.toBeInTheDocument();
    fireEvent.click(drawButton);

    await waitFor(() => expect(postDraw).toHaveBeenCalledWith(9));
    expect(await screen.findByTestId("automatic-draw-result")).toHaveTextContent("Server drew 57 at sequence 1.");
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

  it("shows winning ticket details when a session is completed", async () => {
    vi.mocked(sessionDetail).mockResolvedValue({
      id: 9,
      version: 1,
      roomId: 2,
      roomName: "Main Hall",
      sessionName: "Evening Bingo",
      state: "CLOSED",
      scheduledStartAt: "2026-10-25T10:00:00Z",
      startedAt: "2026-10-25T10:00:00Z",
      endedAt: "2026-10-25T11:00:00Z",
      ticketPrice: "4.00",
      currency: "ETB",
      sessionCapacity: 50,
      maxTicketsPerPlayer: 10,
      ticketSalesCloseOnSessionStart: true,
      allowMultipleWinnersPerPrize: false,
      configuredPatterns: ["LINE"],
      configuredPrizes: [],
      ticketCount: 1,
      drawCount: 75,
      createdAt: "2026-10-25T09:00:00Z",
      updatedAt: "2026-10-25T11:00:00Z",
    });
    vi.mocked(sessionWinningTickets).mockResolvedValue([
      {
        ticketId: 31,
        ticketCode: "TICKET-31",
        playerName: "Aster",
        prizeType: "LINE",
        prizeAmount: "10.01",
        currency: "ETB",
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

    expect(await screen.findByText("Winning tickets")).toBeInTheDocument();
    expect(screen.getByText("Completed")).toBeInTheDocument();
    expect(screen.getByText("TICKET-31")).toBeInTheDocument();
    expect(screen.getByText("Aster")).toBeInTheDocument();
    expect(screen.getByText("10.01 ETB")).toBeInTheDocument();
    expect(screen.getByText(/claim window expires/)).toBeInTheDocument();
    expect(sessionWinningTickets).toHaveBeenCalledWith(9);
  });
});
