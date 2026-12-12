import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, fireEvent } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { listRooms, sessionDetail } from "../../api/admin";
import i18n from "../../i18n";
import { SessionEditPage } from "./SessionEditPage";

vi.mock("../../api/admin", () => ({
  listRooms: vi.fn(),
  sessionDetail: vi.fn(),
  updateSession: vi.fn(),
  updateSessionState: vi.fn(),
}));

describe("SessionEditPage pattern preview", () => {
  afterEach(async () => {
    cleanup();
    await i18n.changeLanguage("en");
  });

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    vi.mocked(listRooms).mockResolvedValue([
      {
        id: 2,
        name: "Main Hall",
        description: null,
        ticketPrice: "4.00",
        prizePercentage: 10,
        currency: "ETB",
        timezone: "Africa/Addis_Ababa",
        scheduleRule: "DAILY",
        sessionCapacity: 50,
        maxTicketsPerPlayer: 10,
        ticketSalesCloseOnSessionStart: true,
        allowMultipleWinnersPerPrize: false,
        active: true,
        configuredPatterns: ["LINE"],
        configuredPrizes: [
          { prizeType: "LINE", amount: 25, settlementPath: "PLAYER_WALLET" },
        ],
        createdAt: "2026-10-25T09:00:00Z",
        updatedAt: "2026-10-25T10:00:00Z",
      },
    ]);
    vi.mocked(sessionDetail).mockResolvedValue({
      id: 17,
      version: 0,
      roomId: 2,
      roomName: "Main Hall",
      sessionName: "Evening Bingo",
      state: "DRAFT",
      scheduledStartAt: "2027-10-25T10:00:00Z",
      startedAt: null,
      endedAt: null,
      ticketPrice: "4.00",
      prizePercentage: 10,
      currency: "ETB",
      sessionCapacity: 50,
      maxTicketsPerPlayer: 10,
      ticketSalesCloseOnSessionStart: true,
      allowMultipleWinnersPerPrize: false,
      configuredPatterns: ["LINE"],
      configuredPrizes: [
        { prizeType: "LINE", amount: 25, settlementPath: "PLAYER_WALLET" },
      ],
      ticketCount: 0,
      drawCount: 0,
      createdAt: "2026-10-25T09:00:00Z",
      updatedAt: "2026-10-25T10:00:00Z",
    });
  });

  it("previews the configured pattern while editing a session", async () => {
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/sessions/17/edit"]}>
          <Routes>
            <Route
              path="/sessions/:sessionId/edit"
              element={<SessionEditPage />}
            />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    fireEvent.click(await screen.findByRole("button", { name: "Preview pattern" }));
    expect(
      await screen.findByRole("dialog", { name: "Pattern preview: Line" }),
    ).toBeInTheDocument();
  });
});
