import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { type PropsWithChildren } from "react";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { createSession, listRooms } from "../../api/admin";
import i18n from "../../i18n";
import { resolveEthiopianScheduleTime } from "./sessionScheduleTime";
import { SessionCreatePage } from "./SessionCreatePage";
import { currentCalendarPreference } from "../../utils/ethiopianDateTime";

vi.mock("../../api/admin", () => ({
  createSession: vi.fn(),
  listRooms: vi.fn(),
}));

const createSessionMock = vi.mocked(createSession);
const listRoomsMock = vi.mocked(listRooms);

function createWrapper({ children }: PropsWithChildren) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return (
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={["/sessions/new"]}>
        <Routes>
          <Route path="/sessions" element={<div>Sessions list</div>} />
          <Route path="/sessions/new" element={children} />
          <Route path="/sessions/:sessionId" element={<div>Created session details</div>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>
  );
}

describe("SessionCreatePage", () => {
  afterEach(async () => {
    cleanup();
    window.sessionStorage.removeItem("bingo-admin-session");
    await i18n.changeLanguage("en");
  });

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    createSessionMock.mockReset();
    listRoomsMock.mockReset();
    listRoomsMock.mockResolvedValue([
      {
        id: 4,
        name: "Evening Room",
        description: null,
        ticketPrice: "10.00",
        prizePercentage: "12.5",
        currency: "ETB",
        timezone: "Africa/Addis_Ababa",
        scheduleRule: "DAILY",
        sessionCapacity: 100,
        maxTicketsPerPlayer: 5,
        ticketSalesCloseOnSessionStart: true,
        allowMultipleWinnersPerPrize: true,
        active: true,
        configuredPatterns: ["LINE", "TWO_LINES"],
        configuredPrizes: [
          { prizeType: "LINE", amount: 100, settlementPath: "PLAYER_WALLET" },
          { prizeType: "TWO_LINES", amount: 50, settlementPath: "PLAYER_WALLET" },
        ],
        createdAt: "2026-01-01T00:00:00Z",
        updatedAt: "2026-01-01T00:00:00Z",
      },
    ]);
    createSessionMock.mockResolvedValue({
      id: 15,
      version: 0,
      roomId: 4,
      roomName: "Evening Room",
      sessionName: "Friday Draw",
      state: "OPEN",
      scheduledStartAt: "2026-10-21T15:00:00Z",
      startedAt: null,
      endedAt: null,
      ticketPrice: "10.00",
      prizePercentage: "20.25",
      currency: "ETB",
      sessionCapacity: 100,
      maxTicketsPerPlayer: 5,
      ticketSalesCloseOnSessionStart: true,
      allowMultipleWinnersPerPrize: true,
      configuredPatterns: ["LINE"],
      configuredPrizes: [],
      ticketCount: 0,
      drawCount: 0,
      createdAt: "2026-10-21T15:00:00Z",
      updatedAt: "2026-10-21T15:00:00Z",
    });
  });

  it("creates a session from its details page and opens the new session", async () => {
    const user = userEvent.setup();
    render(<SessionCreatePage />, { wrapper: createWrapper });

    const sessionDetailsHeading = await screen.findByRole("heading", {
      name: "Session details",
    });
    expect(sessionDetailsHeading.parentElement).toContainElement(
      screen.getByRole("button", { name: "Back to sessions" }),
    );

    await user.click(await screen.findByRole("combobox", { name: "Room" }));
    await user.click(await screen.findByRole("option", { name: "Evening Room" }));
    const nameInput = screen.getByRole("textbox", { name: "Session name" });
    expect(nameInput).toHaveValue("Daily Evening Room");
    const prizeCalculation = await screen.findByRole("region", {
      name: "Prize calculation",
    });
    expect(
      within(prizeCalculation).getByRole("heading", { name: "Session prizes" }),
    ).toBeInTheDocument();
    expect(
      within(prizeCalculation).getByRole("spinbutton", {
        name: "Session capacity override",
      }),
    ).toBeInTheDocument();
    expect(
      within(prizeCalculation).getByRole("spinbutton", {
        name: "Prize percentage (%)",
      }),
    ).toBeInTheDocument();
    expect(
      within(prizeCalculation).getByRole("textbox", {
        name: "Prize amount (ETB)",
      }),
    ).toBeInTheDocument();
    expect(
      within(prizeCalculation).getByRole("textbox", {
        name: "Ticket price (ETB)",
      }),
    ).toBeInTheDocument();
    expect(screen.getAllByRole("combobox", { name: "Pattern" })).toHaveLength(1);
    expect(screen.queryByRole("button", { name: "Add prize" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Remove" })).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Preview pattern" }));
    expect(
      await screen.findByRole("dialog", { name: "Pattern preview: Line" }),
    ).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Close" }));
    await user.clear(nameInput);
    await user.type(nameInput, "Friday Draw");
    const prizePercentage = screen.getByRole("spinbutton", { name: "Prize percentage (%)" });
    const ticketPrice = screen.getByRole("textbox", { name: "Ticket price (ETB)" });
    const sessionCapacity = screen.getByRole("spinbutton", { name: "Session capacity override" });
    const maxTicketsPerPlayer = screen.getByRole("spinbutton", {
      name: "Maximum tickets per player override",
    });
    expect(prizePercentage).toHaveValue(12.5);
    expect(ticketPrice).toHaveValue("10.00");
    expect(sessionCapacity).toHaveValue(100);
    expect(maxTicketsPerPlayer).toHaveValue(5);
    await user.clear(prizePercentage);
    await user.type(prizePercentage, "20.25");
    await user.clear(ticketPrice);
    await user.type(ticketPrice, "12.50");
    await user.type(screen.getByRole("textbox", { name: "Currency override" }), "USD");
    await user.clear(sessionCapacity);
    await user.type(sessionCapacity, "90");
    await user.clear(maxTicketsPerPlayer);
    await user.type(maxTicketsPerPlayer, "8");
    await user.click(screen.getByRole("button", { name: "Create session" }));

    await waitFor(() =>
      expect(createSessionMock).toHaveBeenCalledWith(
        4,
        expect.objectContaining({
          sessionName: "Friday Draw",
          state: "OPEN",
          scheduledStartAt: expect.any(String),
          ticketPrice: "12.50",
          prizePercentage: "20.25",
          currency: "USD",
          sessionCapacity: 90,
          maxTicketsPerPlayer: 8,
          ticketSalesCloseOnSessionStart: true,
          allowMultipleWinnersPerPrize: false,
        }),
        expect.any(String),
      ),
    );
    expect(await screen.findByText("Created session details")).toBeInTheDocument();
  });

  it("retries a create after a lost response with the same request key", async () => {
    createSessionMock.mockRejectedValueOnce(new Error("Network response lost"));
    const user = userEvent.setup();
    render(<SessionCreatePage />, { wrapper: createWrapper });

    await user.click(await screen.findByRole("combobox", { name: "Room" }));
    await user.click(await screen.findByRole("option", { name: "Evening Room" }));
    const nameInput = screen.getByRole("textbox", { name: "Session name" });
    await user.clear(nameInput);
    await user.type(nameInput, "Retry Draw");
    await user.click(screen.getByRole("button", { name: "Create session" }));
    await waitFor(() => expect(createSessionMock).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(screen.getByRole("button", { name: "Create session" })).toBeEnabled());
    const firstKey = createSessionMock.mock.calls[0][2];

    await user.click(screen.getByRole("button", { name: "Create session" }));
    await waitFor(() => expect(createSessionMock).toHaveBeenCalledTimes(2));
    expect(createSessionMock.mock.calls[1][2]).toBe(firstKey);
  });

  it("updates the session name when the prize pattern changes", async () => {
    const user = userEvent.setup();
    render(<SessionCreatePage />, { wrapper: createWrapper });

    await user.click(await screen.findByRole("combobox", { name: "Room" }));
    await user.click(await screen.findByRole("option", { name: "Evening Room" }));

    const nameInput = screen.getByRole("textbox", { name: "Session name" });
    expect(nameInput).toHaveValue("Daily Evening Room");

    await user.click(screen.getByRole("combobox", { name: "Pattern" }));
    await user.click(await screen.findByRole("option", { name: "Two lines" }));
    expect(nameInput).toHaveValue("Daily Two lines");

    await user.click(screen.getByRole("combobox", { name: "Pattern" }));
    await user.click(await screen.findByRole("option", { name: "Four corners" }));
    expect(nameInput).toHaveValue("Daily Four corners");
  });

  it("does not offer settlement choices and credits approved prizes to the player wallet", async () => {
    const user = userEvent.setup();
    render(<SessionCreatePage />, { wrapper: createWrapper });
    await user.click(await screen.findByRole("combobox", { name: "Room" }));
    await user.click(await screen.findByRole("option", { name: "Evening Room" }));
    expect(screen.queryByRole("combobox", { name: "Settlement" })).not.toBeInTheDocument();
    const nameInput = screen.getByRole("textbox", { name: "Session name" });
    await user.clear(nameInput);
    await user.type(nameInput, "Wallet Prize Draw");
    await user.click(screen.getByRole("button", { name: "Create session" }));

    await waitFor(() =>
      expect(createSessionMock).toHaveBeenCalledWith(
        4,
        expect.objectContaining({
          configuredPrizes: [
            { prizeType: "LINE", amount: "100", settlementPath: "PLAYER_WALLET" },
          ],
        }),
        expect.any(String),
      ),
    );
  });

  it("rejects invalid Ethiopian calendar dates and translates the guidance to Amharic", async () => {
    await i18n.changeLanguage("am");
    const result = resolveEthiopianScheduleTime(
      "2018-13-30",
      "12:00",
      "Africa/Addis_Ababa",
    );

    expect(result).toEqual({
      instant: null,
      error: "Enter a valid Ethiopian calendar date.",
    });
    expect(i18n.t(result.error!)).toBe(
      "ትክክለኛ የኢትዮጵያ ዘመን መቁጠሪያ ቀን ያስገቡ።",
    );
  });

  it("offers room creation when no rooms are available", async () => {
    listRoomsMock.mockResolvedValue([]);
    render(<SessionCreatePage />, { wrapper: createWrapper });

    expect(
      await screen.findByText("No rooms are available. Create a room before scheduling a session."),
    ).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Create room" })).toHaveAttribute("href", "/rooms/new");
    expect(screen.getByRole("button", { name: "Create session" })).toBeDisabled();
  });

  it("uses an Ethiopian calendar picker for the scheduled date", async () => {
    window.sessionStorage.setItem("bingo-admin-session", JSON.stringify({ user: { preferredLanguage: "en", preferredCalendar: "ETHIOPIAN" } }));
    const user = userEvent.setup();
    render(<SessionCreatePage />, { wrapper: createWrapper });

    await user.click(await screen.findByRole("combobox", { name: "Room" }));
    await user.click(await screen.findByRole("option", { name: "Evening Room" }));

    const dateField = screen.getByRole("textbox", { name: "Ethiopian calendar date" });
    expect(dateField).toHaveAttribute("readonly");

    await user.click(screen.getByRole("button", { name: "Open Ethiopian calendar date calendar" }));
    expect(screen.getByRole("button", { name: "Previous Ethiopian month" })).toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: /^Select / }).length).toBeGreaterThan(0);
  });

  it("uses a Gregorian date input when the preference resolves to Gregorian", async () => {
    window.sessionStorage.setItem("bingo-admin-session", JSON.stringify({ user: { preferredLanguage: "en", preferredCalendar: "GREGORIAN" } }));
    expect(currentCalendarPreference()).toBe("GREGORIAN");
    const user = userEvent.setup();
    render(<SessionCreatePage />, { wrapper: createWrapper });
    await user.click(await screen.findByRole("combobox", { name: "Room" }));
    await user.click(await screen.findByRole("option", { name: "Evening Room" }));
    expect(document.querySelector('input[type="date"]')).not.toBeNull();
  });

  it("asks before discarding edited fields and returns focus when editing continues", async () => {
    const user = userEvent.setup();
    render(<SessionCreatePage />, { wrapper: createWrapper });
    const nameInput = await screen.findByRole("textbox", { name: "Session name" });
    await user.type(nameInput, "Keep this draft");
    await user.click(screen.getByRole("button", { name: "Cancel" }));

    const dialog = screen.getByRole("dialog", { name: "Discard unsaved changes?" });
    await user.click(within(dialog).getByRole("button", { name: "Keep editing" }));
    expect(nameInput).toHaveValue("Keep this draft");
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(screen.getByRole("button", { name: "Cancel" })).toHaveFocus();

    await user.click(screen.getByRole("button", { name: "Cancel" }));
    await user.click(within(screen.getByRole("dialog", { name: "Discard unsaved changes?" })).getByRole("button", { name: "Discard" }));
    expect(await screen.findByText("Sessions list")).toBeInTheDocument();
  });

  it("keeps entered session details after a create API failure", async () => {
    createSessionMock.mockRejectedValueOnce(new Error("Failed"));
    const user = userEvent.setup();
    render(<SessionCreatePage />, { wrapper: createWrapper });

    await user.click(await screen.findByRole("combobox", { name: "Room" }));
    await user.click(await screen.findByRole("option", { name: "Evening Room" }));
    const nameInput = screen.getByRole("textbox", { name: "Session name" });
    await user.clear(nameInput);
    await user.type(nameInput, "Retry session");
    await user.click(screen.getByRole("button", { name: "Create session" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Something went wrong. Please try again.");
    expect(nameInput).toHaveValue("Retry session");
  });
});
