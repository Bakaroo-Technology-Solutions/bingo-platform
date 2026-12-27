import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { type PropsWithChildren } from "react";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  createRoom,
  getAdminRoom,
  listAdminRooms,
  updateRoom,
} from "../../api/admin";
import { patternExamples } from "./bingoPatternPreview";
import { RoomsPage } from "./RoomsPage";

vi.mock("../../api/admin", () => ({
  createRoom: vi.fn(),
  getAdminRoom: vi.fn(),
  listAdminRooms: vi.fn(),
  updateRoom: vi.fn(),
}));

const createRoomMock = vi.mocked(createRoom);
const getAdminRoomMock = vi.mocked(getAdminRoom);
const listAdminRoomsMock = vi.mocked(listAdminRooms);
const updateRoomMock = vi.mocked(updateRoom);

function createWrapperFor(initialEntry: string) {
  return function Wrapper({ children }: PropsWithChildren) {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    return (
      <MemoryRouter initialEntries={[initialEntry]}>
        <QueryClientProvider client={queryClient}>
          <Routes>
            <Route path="/rooms" element={children} />
            <Route path="/rooms/new" element={children} />
            <Route path="/rooms/:roomId/edit" element={children} />
          </Routes>
        </QueryClientProvider>
      </MemoryRouter>
    );
  };
}

const createWrapper = createWrapperFor("/rooms");

describe("RoomsPage", () => {
  afterEach(() => {
    cleanup();
    window.sessionStorage.removeItem("admin-list-search:rooms");
  });

  beforeEach(() => {
    createRoomMock.mockReset().mockResolvedValue({
      id: 8,
      version: 1,
      name: "New Room",
      description: null,
      ticketPrice: "0.01",
      prizePercentage: 0,
      currency: "ETB",
      timezone: "Africa/Addis_Ababa",
      scheduleRule: "WEEKLY",
      sessionCapacity: 100,
      maxTicketsPerPlayer: 5,
      ticketSalesCloseOnSessionStart: true,
      allowMultipleWinnersPerPrize: true,
      active: true,
      configuredPatterns: ["LINE"],
      configuredPrizes: [
        { prizeType: "LINE", amount: 100, settlementPath: "PLAYER_WALLET" },
      ],
      createdAt: "2026-01-01T00:00:00Z",
      updatedAt: "2026-01-01T00:00:00Z",
    });
    getAdminRoomMock.mockReset();
    listAdminRoomsMock.mockReset();
    updateRoomMock.mockReset().mockResolvedValue({
      id: 7,
      version: 2,
      name: "Updated Room",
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
      configuredPrizes: [
        { prizeType: "LINE", amount: 100, settlementPath: "PLAYER_WALLET" },
      ],
      createdAt: "2026-01-01T00:00:00Z",
      updatedAt: "2026-01-02T00:00:00Z",
    });
    getAdminRoomMock.mockResolvedValue({
      id: 7,
      version: 1,
      name: "Evening Room",
      description: "Daily bingo",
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
      configuredPrizes: [
        { prizeType: "LINE", amount: 100, settlementPath: "PLAYER_WALLET" },
        { prizeType: "UNSUPPORTED_PATTERN", amount: 50, settlementPath: "PLAYER_WALLET" },
      ],
      createdAt: "2026-01-01T00:00:00Z",
      updatedAt: "2026-01-01T00:00:00Z",
    });
    listAdminRoomsMock.mockResolvedValue({
      content: [
        {
          id: 7,
          name: "Evening Room",
          description: "Daily bingo",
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
          configuredPrizes: [
            { prizeType: "LINE", amount: 100, settlementPath: "PLAYER_WALLET" },
          ],
          createdAt: "2026-01-01T00:00:00Z",
          updatedAt: "2026-01-01T00:00:00Z",
        },
      ],
      page: 0,
      size: 20,
      totalElements: 35,
      totalPages: 2,
      first: true,
      last: false,
    });
  });

  it("shows a back-to-rooms button in the editor header", async () => {
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/new") });

    const roomDetailsHeading = await screen.findByRole("heading", {
      name: "Room details",
    });
    expect(roomDetailsHeading.parentElement).toContainElement(
      screen.getByRole("button", { name: "Back to rooms" }),
    );
  });

  it("previews the selected bingo pattern", async () => {
    const user = userEvent.setup();
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/new") });

    await screen.findByRole("textbox", { name: "Room name" });
    await user.click(screen.getByRole("button", { name: "Preview pattern" }));

    let previewDialog = await screen.findByRole("dialog", {
      name: "Pattern preview: Two lines",
    });
    expect(
      within(previewDialog).getAllByRole("gridcell", {
        name: /Winning square/,
      }),
    ).toHaveLength(10);
    expect(
      within(previewDialog).getByRole("grid", { name: "Example bingo card" }),
    ).toBeInTheDocument();
    expect(within(previewDialog).getByText("Winning squares")).toBeInTheDocument();
    expect(
      within(previewDialog).getByRole("gridcell", { name: /Free space/ }),
    ).toBeInTheDocument();

    await user.click(within(previewDialog).getByRole("button", { name: "Close" }));
    await user.click(screen.getByRole("combobox", { name: "Pattern" }));
    await user.click(await screen.findByRole("option", { name: "Four corners" }));
    await user.click(screen.getByRole("button", { name: "Preview pattern" }));

    previewDialog = await screen.findByRole("dialog", {
      name: "Pattern preview: Four corners",
    });
    expect(
      within(previewDialog).getAllByRole("gridcell", {
        name: /Winning square/,
      }),
    ).toHaveLength(4);
  });

  it("previews existing prize patterns while editing a room", async () => {
    const user = userEvent.setup();
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/7/edit") });

    await screen.findByRole("textbox", { name: "Room name" });
    expect(screen.queryByRole("textbox", { name: "Game rules" })).not.toBeInTheDocument();
    const previewButtons = screen.getAllByRole("button", {
      name: "Preview pattern",
    });
    expect(previewButtons).toHaveLength(1);
    await user.click(previewButtons[0]);

    expect(
      await screen.findByRole("dialog", { name: "Pattern preview: Line" }),
    ).toBeInTheDocument();
  });

  it("updates the room name when the prize pattern changes during editing", async () => {
    const user = userEvent.setup();
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/7/edit") });

    const nameField = await screen.findByRole("textbox", { name: "Room name" });
    expect(nameField).toHaveValue("Evening Room");

    await user.click(screen.getByRole("combobox", { name: "Pattern" }));
    await user.click(await screen.findByRole("option", { name: "Four corners" }));

    expect(nameField).toHaveValue("Four corners");
  });

  it("uses the create-room sections on edit and keeps room history in a sidebar", async () => {
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/7/edit") });

    const roomSetup = await screen.findByRole("region", { name: "Room setup" });
    expect(
      within(roomSetup).getByRole("heading", { name: "Basic information" }),
    ).toBeInTheDocument();
    expect(
      within(roomSetup).getByRole("heading", { name: "Prize pattern" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("region", { name: "Prize calculation" }),
    ).toBeInTheDocument();
    const availability = screen.getByRole("heading", {
      name: "Availability and rules",
    });
    const roomHistory = await screen.findByRole("complementary", {
      name: "Room history",
    });
    expect(
      within(roomHistory).getByText("Created by"),
    ).toBeInTheDocument();
    expect(availability).toBeInTheDocument();
  });

  it("offers the supported suggested session cadences", async () => {
    const user = userEvent.setup();
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/new") });

    await user.click(
      await screen.findByRole("combobox", {
        name: "Suggested session cadence",
      }),
    );

    for (const cadence of ["Hourly", "Daily", "Weekly", "Biweekly", "Monthly"]) {
      expect(
        await screen.findByRole("option", { name: cadence }),
      ).toBeInTheDocument();
    }
  });

  it("offers common 75-ball patterns in prize setup", async () => {
    const user = userEvent.setup();
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/new") });

    await user.click(await screen.findByRole("combobox", { name: "Pattern" }));

    const expectedPatterns = [
      "Line",
      "Two lines",
      "Four corners",
      "Full house",
      "X shape",
      "T shape",
      "L shape",
      "Outer frame",
      "Postage stamp",
      "Horizontal line",
      "Vertical line",
      "Diagonal lines",
      "Big H",
      "Big U",
      "Big Z",
      "Small X",
      "Small T",
      "Small cross",
      "Square",
      "Rectangle",
      "Half house",
      "Non-crossing lines",
      "Line touching free space",
      "Line not touching free space",
      "Corner balls",
    ];
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent?.trim())).toEqual(
      expectedPatterns,
    );
  });

  it("previews Big Z with the complete descending diagonal", () => {
    expect(patternExamples.BIG_Z).toEqual([
      "#####",
      "...#.",
      "..#..",
      ".#...",
      "#####",
    ]);
  });

  it("groups prize pattern with basic information and defaults the room name to its pattern", async () => {
    const user = userEvent.setup();
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/new") });

    const roomSetup = await screen.findByRole("region", { name: "Room setup" });
    const prizePattern = within(roomSetup).getByRole("heading", {
      name: "Prize pattern",
    });
    expect(
      within(roomSetup).getByRole("heading", { name: "Basic information" }),
    ).toBeInTheDocument();
    const nameField = within(roomSetup).getByRole("textbox", { name: "Room name" });
    expect(
      prizePattern.compareDocumentPosition(nameField) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    expect(nameField).toHaveValue("Two lines");

    await user.click(screen.getByRole("combobox", { name: "Pattern" }));
    await user.click(await screen.findByRole("option", { name: "Four corners" }));
    expect(nameField).toHaveValue("Four corners");

    await user.clear(nameField);
    await user.type(nameField, "Friday Special");
    await user.click(screen.getByRole("combobox", { name: "Pattern" }));
    await user.click(await screen.findByRole("option", { name: "X shape" }));
    expect(nameField).toHaveValue("Friday Special");
  });

  it("does not offer settlement choices for room prizes", async () => {
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/new") });
    expect(await screen.findByRole("textbox", { name: "Room name" })).toBeInTheDocument();
    expect(screen.queryByRole("combobox", { name: "Settlement" })).not.toBeInTheDocument();
  });

  it("groups the inputs used to calculate the prize amount", async () => {
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/new") });

    const calculation = await screen.findByRole("region", {
      name: "Prize calculation",
    });
    expect(
      within(calculation).getByRole("textbox", { name: "Ticket price" }),
    ).toBeInTheDocument();
    expect(
      within(calculation).getByRole("textbox", {
        name: "Prize percentage (%)",
      }),
    ).toBeInTheDocument();
    expect(
      within(calculation).getByRole("textbox", { name: "Session capacity" }),
    ).toBeInTheDocument();
    expect(
      within(calculation).getByRole("textbox", { name: "Prize amount" }),
    ).toHaveAttribute("readonly");
  });

  it("forwards search, status, and pagination to the admin rooms API", async () => {
    const user = userEvent.setup();
    render(<RoomsPage />, { wrapper: createWrapper });

    expect(await screen.findByText("Evening Room")).toBeInTheDocument();
    expect(screen.getByText("Prize (%)")).toBeInTheDocument();
    expect(screen.getByText("12.5%")).toBeInTheDocument();
    expect(listAdminRoomsMock).toHaveBeenCalledWith(0, 20, undefined, undefined);

    await user.type(screen.getByRole("textbox", { name: "Search rooms" }), "Evening");
    await waitFor(() => expect(listAdminRoomsMock).toHaveBeenLastCalledWith(0, 20, "Evening", undefined));

    await user.click(screen.getByRole("combobox", { name: "Status" }));
    await user.click(await screen.findByRole("option", { name: "Active only" }));
    await waitFor(() => expect(listAdminRoomsMock).toHaveBeenLastCalledWith(0, 20, "Evening", true));

    await user.click(screen.getByRole("button", { name: "Go to next page" }));
    await waitFor(() => expect(listAdminRoomsMock).toHaveBeenLastCalledWith(1, 20, "Evening", true));

    await user.click(screen.getByRole("combobox", { name: "Rows per page:" }));
    await user.click(await screen.findByRole("option", { name: "50" }));
    await waitFor(() =>
      expect(listAdminRoomsMock).toHaveBeenLastCalledWith(0, 50, "Evening", true),
    );
    await user.click(screen.getByRole("button", { name: "Create room" }));
    expect(await screen.findByRole("heading", { name: "Room details" })).toBeInTheDocument();
  });

  it("enables save for an edited room only while fields differ from the original", async () => {
    const user = userEvent.setup();
    render(<RoomsPage />, { wrapper: createWrapper });

    await user.click(await screen.findByRole("button", { name: "Review" }));
    expect(await screen.findByRole("heading", { name: "Room details" })).toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: "Edit room" })).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Back to rooms" })).toBeInTheDocument();
    const saveButton = screen.getByRole("button", { name: "Save changes" });
    expect(saveButton).toBeDisabled();

    const nameField = screen.getByRole("textbox", { name: "Room name" });
    await user.clear(nameField);
    await user.type(nameField, "Updated Room");
    expect(saveButton).toBeEnabled();
    await user.clear(nameField);
    await user.type(nameField, "Evening Room");
    expect(saveButton).toBeDisabled();
    expect(updateRoomMock).not.toHaveBeenCalled();
  });

  it("creates a room after reviewing its configuration", async () => {
    const user = userEvent.setup();
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/new") });

    const nameField = await screen.findByRole("textbox", { name: "Room name" });
    expect(screen.getByRole("button", { name: "Back to rooms" })).toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: "Create room" })).not.toBeInTheDocument();
    expect(screen.queryByRole("textbox", { name: "Game rules" })).not.toBeInTheDocument();
    expect(screen.queryByText("Prize 1")).not.toBeInTheDocument();
    fireEvent.change(nameField, { target: { value: "New Room" } });
    const currencyField = screen.getByRole("textbox", { name: "Currency" });
    fireEvent.change(currencyField, { target: { value: "etb" } });
    fireEvent.change(screen.getByRole("textbox", { name: "Ticket price" }), {
      target: { value: "1.00" },
    });
    fireEvent.change(screen.getByRole("textbox", { name: "Prize percentage (%)" }), {
      target: { value: "60" },
    });
    fireEvent.change(screen.getByRole("textbox", { name: "Timezone" }), {
      target: { value: "UTC" },
    });
    await user.click(screen.getByRole("combobox", { name: "Suggested session cadence" }));
    await user.click(await screen.findByRole("option", { name: "Monthly" }));
    fireEvent.change(screen.getByRole("textbox", { name: "Session capacity" }), {
      target: { value: "100" },
    });
    fireEvent.change(screen.getByRole("textbox", { name: "Max tickets per player" }), {
      target: { value: "4" },
    });
    const prizeAmount = screen.getByRole("textbox", { name: "Prize amount" });
    expect(prizeAmount).toHaveValue("60.00");
    expect(prizeAmount).toHaveAttribute("readonly");
    expect(screen.queryByRole("button", { name: "Add prize" })).not.toBeInTheDocument();
    fireEvent.change(screen.getByRole("textbox", { name: "Ticket price" }), {
      target: { value: "2.00" },
    });
    expect(prizeAmount).toHaveValue("120.00");
    fireEvent.change(screen.getByRole("textbox", { name: "Ticket price" }), {
      target: { value: "1.00" },
    });
    fireEvent.change(screen.getByRole("textbox", { name: "Session capacity" }), {
      target: { value: "50" },
    });
    expect(prizeAmount).toHaveValue("30.00");
    fireEvent.change(screen.getByRole("textbox", { name: "Session capacity" }), {
      target: { value: "100" },
    });
    await user.click(screen.getByRole("checkbox", { name: "Room is active" }));
    await user.click(screen.getByRole("button", { name: "Create room" }));
    const confirmation = await screen.findByRole("dialog", { name: "Create room" });
    expect(confirmation).toHaveTextContent("Prize amount: 60.00 ETB");
    await user.click(screen.getByRole("button", { name: "Confirm" }));

    await waitFor(() =>
      expect(createRoomMock).toHaveBeenCalledWith(
        expect.objectContaining({
          name: "New Room",
          description: null,
          ticketPrice: "1.00",
          prizePercentage: "60",
          currency: "ETB",
          timezone: "UTC",
          scheduleRule: "MONTHLY",
          sessionCapacity: 100,
          maxTicketsPerPlayer: 4,
          ticketSalesCloseOnSessionStart: true,
          allowMultipleWinnersPerPrize: true,
          active: false,
          configuredPatterns: ["TWO_LINES"],
          configuredPrizes: [
            {
              prizeType: "TWO_LINES",
              amount: "60.00",
              settlementPath: "PLAYER_WALLET",
            },
          ],
        }),
      ),
    );
    expect(await screen.findByText("Evening Room")).toBeInTheDocument();
  }, 30_000);

  it("reports invalid ticket and prize values without opening confirmation", async () => {
    const user = userEvent.setup();
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/new") });

    await screen.findByRole("textbox", { name: "Room name" });
    await user.clear(screen.getByRole("textbox", { name: "Ticket price" }));
    await user.type(screen.getByRole("textbox", { name: "Ticket price" }), "1.234");
    await user.click(screen.getByRole("button", { name: "Create room" }));
    expect(
      await screen.findByText(
        "Ticket price must be at least 0.01 and have no more than two decimal places.",
      ),
    ).toBeInTheDocument();

    await user.clear(screen.getByRole("textbox", { name: "Ticket price" }));
    await user.type(screen.getByRole("textbox", { name: "Ticket price" }), "1.00");
    await user.click(screen.getByRole("button", { name: "Create room" }));
    expect(
      await screen.findByText("Each prize needs an amount of at least 0.01."),
    ).toBeInTheDocument();
    expect(screen.queryByRole("dialog", { name: "Create room" })).not.toBeInTheDocument();
  });

  it("requires a positive whole session capacity for prize calculation", async () => {
    const user = userEvent.setup();
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/new") });

    await screen.findByRole("textbox", { name: "Room name" });
    fireEvent.change(screen.getByRole("textbox", { name: "Prize percentage (%)" }), {
      target: { value: "60" },
    });
    fireEvent.change(screen.getByRole("textbox", { name: "Session capacity" }), {
      target: { value: "100.5" },
    });
    await user.click(screen.getByRole("button", { name: "Create room" }));
    expect(
      await screen.findByText("Session capacity must be a positive whole number."),
    ).toBeInTheDocument();
    expect(screen.queryByRole("dialog", { name: "Create room" })).not.toBeInTheDocument();
  });

  it("submits edited room changes and handles save failures", async () => {
    const user = userEvent.setup();
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/7/edit") });

    expect(await screen.findByRole("textbox", { name: "Room name" })).toBeInTheDocument();
    expect(screen.queryByRole("textbox", { name: "Game rules" })).not.toBeInTheDocument();
    expect(screen.queryByText("Prize 1")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Remove" })).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Add prize" }),
    ).not.toBeInTheDocument();
    await user.type(await screen.findByRole("textbox", { name: "Room name" }), "Updated");
    expect(
      screen.getByRole("textbox", { name: "Prize amount" }),
    ).not.toHaveAttribute("readonly");
    await user.click(screen.getByRole("button", { name: "Save changes" }));
    await user.click(await screen.findByRole("button", { name: "Confirm" }));
    await waitFor(() =>
      expect(updateRoomMock).toHaveBeenCalledWith(
        7,
        expect.objectContaining({
          version: 1,
          name: "Evening RoomUpdated",
          configuredPatterns: ["LINE"],
        }),
      ),
    );
    expect(await screen.findByText("Evening Room")).toBeInTheDocument();

    cleanup();
    updateRoomMock.mockRejectedValueOnce(new Error("Save failed"));
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/7/edit") });
    await user.type(await screen.findByRole("textbox", { name: "Room name" }), " again");
    await user.click(screen.getByRole("button", { name: "Save changes" }));
    await user.click(await screen.findByRole("button", { name: "Confirm" }));
    expect(
      await screen.findByText("Something went wrong. Please try again."),
    ).toBeInTheDocument();
  });

  it("confirms discarding unsaved room changes", async () => {
    const user = userEvent.setup();
    render(<RoomsPage />, { wrapper: createWrapperFor("/rooms/new") });

    await screen.findByRole("textbox", { name: "Room name" });
    await user.type(screen.getByRole("textbox", { name: "Room name" }), "Draft room");
    await user.click(screen.getByRole("button", { name: "Back to rooms" }));
    expect(await screen.findByRole("dialog", { name: "Discard unsaved changes?" })).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Discard" }));
    expect(await screen.findByText("Evening Room")).toBeInTheDocument();
    await waitFor(() =>
      expect(
        screen.queryByRole("dialog", { name: "Discard unsaved changes?" }),
      ).not.toBeInTheDocument(),
    );
  });
});
