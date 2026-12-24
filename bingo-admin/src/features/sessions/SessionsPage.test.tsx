import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { type PropsWithChildren } from "react";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  type AdminSessionSummaryResponse,
  listRooms,
  listSessions,
  updateSessionState,
} from "../../api/admin";
import type { PageResponse } from "../../api/types";
import i18n from "../../i18n";
import { SessionsPage } from "./SessionsPage";

vi.mock("../../api/admin", () => ({
  listRooms: vi.fn(),
  listSessions: vi.fn(),
  updateSessionState: vi.fn(),
}));

vi.mock("../../api/session", () => ({
  useSession: () => ({
    user: {
      roles: ["ADMIN"],
      effectivePermissions: [
        "GAME_SESSION_VIEW",
        "GAME_SESSION_CREATE",
        "GAME_SESSION_UPDATE",
        "GAME_SESSION_START",
        "GAME_SESSION_CANCEL",
      ],
    },
  }),
  hasPermission: (user: { effectivePermissions?: string[] }, permission: string) =>
    user.effectivePermissions?.includes(permission) === true,
}));

const listRoomsMock = vi.mocked(listRooms);
const listSessionsMock = vi.mocked(listSessions);

function sessionFixture(
  overrides: Partial<AdminSessionSummaryResponse> = {},
): AdminSessionSummaryResponse {
  return {
    id: 15,
    version: 0,
    roomId: 4,
    roomName: "Evening Room",
    sessionName: "Friday Draw",
    state: "OPEN",
    scheduledStartAt: "2099-10-21T15:00:00Z",
    ticketSalesCutoffAt: "2099-10-21T14:00:00Z",
    startedAt: null,
    endedAt: null,
    ticketPrice: "10.00",
    prizePercentage: "12.5",
    currency: "ETB",
    sessionCapacity: 100,
    ticketCount: 18,
    drawCount: 0,
    winClaimCount: 0,
    supportTicketCount: 0,
    configuredPrizes: [],
    ...overrides,
  };
}

function sessionPage(
  session = sessionFixture(),
): PageResponse<AdminSessionSummaryResponse> {
  return {
    content: [session],
    page: 0,
    size: 20,
    totalElements: 42,
    totalPages: 3,
    first: true,
    last: false,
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

describe("SessionsPage", () => {
  afterEach(async () => {
    cleanup();
    vi.unstubAllGlobals();
    window.sessionStorage.removeItem("admin-list-search:sessions");
    await i18n.changeLanguage("en");
  });

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    listRoomsMock.mockReset();
    listSessionsMock.mockReset();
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
        configuredPatterns: ["LINE"],
        configuredPrizes: [],
        createdAt: "2026-01-01T00:00:00Z",
        updatedAt: "2026-01-01T00:00:00Z",
      },
    ]);
    listSessionsMock.mockResolvedValue(sessionPage());
  });

  it("shows session navigation and state actions without an actions column", async () => {
    vi.stubGlobal("matchMedia", vi.fn((query: string) => ({
      matches: query.includes("min-width:1200px"), media: query, onchange: null,
      addListener: vi.fn(), removeListener: vi.fn(), addEventListener: vi.fn(), removeEventListener: vi.fn(), dispatchEvent: vi.fn(),
    })));
    render(<SessionsPage />, { wrapper: createWrapper });
    const table = await screen.findByRole("table", { name: "Sessions" });
    await within(table).findByRole("link", { name: "Friday Draw" });
    expect(within(table).getAllByRole("columnheader").map((header) => header.textContent)).toEqual([
      "Session", "Room", "Ticket price", "Prize (%)", "Prize", "Status", "Tickets", "Capacity", "Draws", "Scheduled start", "State actions",
    ]);
    expect(within(table).getByRole("button", { name: "Start" })).toBeEnabled();
    expect(within(table).getByRole("button", { name: "Cancel" })).toBeEnabled();
    expect(within(table).queryByRole("link", { name: "Edit" })).not.toBeInTheDocument();
    expect(within(table).getByRole("link", { name: "Friday Draw" })).toHaveAttribute(
      "href",
      "/sessions/15",
    );
    expect(within(table).queryByRole("link", { name: "Edit" })).not.toBeInTheDocument();
    expect(within(table).queryByRole("link", { name: "View tickets" })).not.toBeInTheDocument();
  });

  it("loads session rows and forwards search and server-side filters", async () => {
    const user = userEvent.setup();
    render(<SessionsPage />, { wrapper: createWrapper });

    expect(await screen.findByRole("link", { name: "Friday Draw" })).toBeInTheDocument();
    expect(screen.getByRole("article", { name: "Friday Draw" })).toBeInTheDocument();
    expect(screen.getByText("12.5%")).toBeInTheDocument();
    expect(screen.queryByText("Sales close")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Create session" })).toHaveAttribute("href", "/sessions/new");
    expect(screen.queryByRole("button", { name: "Open live view" })).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Start" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Cancel" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Started" })).not.toBeInTheDocument();
    expect(listSessionsMock).toHaveBeenCalledWith(0, 20, undefined, undefined, undefined, undefined);

    await user.type(screen.getByRole("textbox", { name: "Search sessions" }), "Friday");
    await waitFor(() =>
      expect(listSessionsMock).toHaveBeenLastCalledWith(0, 20, "Friday", undefined, undefined, undefined),
    );

    await user.click(screen.getByRole("combobox", { name: "Status" }));
    await user.click(await screen.findByRole("option", { name: "Open" }));
    await waitFor(() =>
      expect(listSessionsMock).toHaveBeenLastCalledWith(0, 20, "Friday", "OPEN", undefined, undefined),
    );

    await user.click(screen.getByRole("combobox", { name: "Room" }));
    await user.click(await screen.findByRole("option", { name: "Evening Room" }));
    await waitFor(() => expect(listSessionsMock).toHaveBeenLastCalledWith(0, 20, "Friday", "OPEN", 4, undefined));

    await user.click(screen.getByRole("combobox", { name: "Start date" }));
    await user.click(await screen.findByRole("option", { name: "Upcoming" }));
    await waitFor(() => expect(listSessionsMock).toHaveBeenLastCalledWith(0, 20, "Friday", "OPEN", 4, true));
  });

  it("keeps manual Start available when the scheduled start has passed", async () => {
    listSessionsMock.mockResolvedValue(
      sessionPage(
        sessionFixture({
          scheduledStartAt: new Date(Date.now() - 1000).toISOString(),
        }),
      ),
    );
    render(<SessionsPage />, { wrapper: createWrapper });

    await screen.findByRole("article", { name: "Friday Draw" });

    expect(screen.getByRole("link", { name: "Edit" })).toHaveAttribute(
      "href",
      "/sessions/15/edit",
    );
    expect(screen.getByRole("button", { name: "Start" })).toBeEnabled();
    expect(screen.getByRole("button", { name: "Cancel" })).toBeInTheDocument();
  });

  it("allows manual start before the scheduled start time", async () => {
    const user = userEvent.setup();
    listSessionsMock.mockResolvedValue(
      sessionPage(sessionFixture({
        scheduledStartAt: new Date(Date.now() + 60_000).toISOString(),
      })),
    );
    render(<SessionsPage />, { wrapper: createWrapper });

    await screen.findByRole("article", { name: "Friday Draw" });

    await user.click(screen.getByRole("button", { name: "Start" }));

    expect(updateSessionState).toHaveBeenCalledWith(
      15,
      "STARTED",
      0,
      expect.any(String),
    );
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("does not offer a settlement action after a session is closed", async () => {
    listSessionsMock.mockResolvedValue(
      sessionPage(sessionFixture({ state: "CLOSED" })),
    );
    render(<SessionsPage />, { wrapper: createWrapper });

    await screen.findByRole("article", { name: "Friday Draw" });

    expect(screen.queryByRole("button", { name: "Settle" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Settled" })).not.toBeInTheDocument();
  });

  it("requests the next server page", async () => {
    const user = userEvent.setup();
    render(<SessionsPage />, { wrapper: createWrapper });

    await screen.findByRole("link", { name: "Friday Draw" });
    await user.click(screen.getByRole("button", { name: "Go to next page" }));

    await waitFor(() =>
      expect(listSessionsMock).toHaveBeenLastCalledWith(1, 20, undefined, undefined, undefined, undefined),
    );
  });

  it("closes room information from the close button", async () => {
    const user = userEvent.setup();
    render(<SessionsPage />, { wrapper: createWrapper });

    await user.click(await screen.findByRole("button", { name: "Evening Room" }));
    expect(await screen.findByRole("dialog", { name: "Evening Room" })).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Close" }));

    await waitFor(() =>
      expect(screen.queryByRole("dialog", { name: "Evening Room" })).not.toBeInTheDocument(),
    );
  });

  it("restores safe filters and pagination while keeping free-text search private", async () => {
    window.sessionStorage.setItem("admin-list-search:sessions", "Friday");
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/sessions?status=OPEN&room=4&start=UPCOMING&page=2&size=10"]}>
          <SessionsPage />
        </MemoryRouter>
      </QueryClientProvider>,
    );

    const sessionLink = await screen.findByRole("link", { name: "Friday Draw" });
      expect(listSessionsMock).toHaveBeenCalledWith(2, 10, "Friday", "OPEN", 4, true);
    expect(sessionLink).toHaveAttribute("href", "/sessions/15?status=OPEN&room=4&start=UPCOMING&page=2&size=10");
  });

  it("shows translated session statuses while sending the original API value", async () => {
    await i18n.changeLanguage("am");
    const user = userEvent.setup();
    render(<SessionsPage />, { wrapper: createWrapper });

    await user.click(await screen.findByRole("combobox", { name: "ሁኔታ" }));
    await user.click(await screen.findByRole("option", { name: "ክፍት" }));

    await waitFor(() =>
      expect(listSessionsMock).toHaveBeenLastCalledWith(0, 20, undefined, "OPEN", undefined, undefined),
    );
  });

  it("shows the cancellation rule in a tooltip for an undrawn session with sold tickets", async () => {
    const user = userEvent.setup();
    render(<SessionsPage />, { wrapper: createWrapper });

    const cancellationRule = "Cancellation is available until the first draw, even when tickets have been sold.";
    const cancelButton = await screen.findByRole("button", { name: "Cancel" });

    expect(screen.queryByText(cancellationRule)).not.toBeInTheDocument();
    await user.hover(cancelButton);
    expect(await screen.findByRole("tooltip")).toHaveTextContent(cancellationRule);

    await user.click(cancelButton);
    expect(await screen.findByRole("dialog")).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Change session state: Friday Draw" }))
      .toBeInTheDocument();
    expect(screen.getByRole("dialog")).toHaveTextContent(
      "Cancel this undrawn game and refund all sold tickets to players’ wallets? Original promotional funding returns to the promotional balance.",
    );
  });
});
