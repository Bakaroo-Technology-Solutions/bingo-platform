import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  createTelebirrDepositAccount,
  setTelebirrDepositAccountActive,
  telebirrDepositAccounts,
} from "../../api/admin";
import { TelebirrDepositAccountsPage } from "./TelebirrDepositAccountsPage";

vi.mock("../../api/admin", () => ({
  createTelebirrDepositAccount: vi.fn(),
  setTelebirrDepositAccountActive: vi.fn(),
  telebirrDepositAccounts: vi.fn(),
}));

const accountsMock = vi.mocked(telebirrDepositAccounts);
const createMock = vi.mocked(createTelebirrDepositAccount);
const setActiveMock = vi.mocked(setTelebirrDepositAccountActive);

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <TelebirrDepositAccountsPage />
    </QueryClientProvider>,
  );
}

describe("TelebirrDepositAccountsPage", () => {
  afterEach(cleanup);

  beforeEach(() => {
    vi.clearAllMocks();
    accountsMock.mockResolvedValue([]);
    createMock.mockResolvedValue({
      id: 8,
      fullName: "Ephrem Tesfaye",
      phoneNumber: "251914708903",
      active: true,
      playerDepositsEnabled: true,
    });
    setActiveMock.mockResolvedValue({
      id: 8,
      fullName: "Ephrem Tesfaye",
      phoneNumber: "251914708903",
      active: false,
      playerDepositsEnabled: false,
    });
  });

  it("normalizes the number on creation and avoids ambiguous retries until refreshed", async () => {
    accountsMock
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce([
        {
          id: 8,
          fullName: "Ephrem Tesfaye",
          phoneNumber: "251914708903",
          active: true,
          playerDepositsEnabled: true,
        },
      ]);
    renderPage();

    fireEvent.change(await screen.findByLabelText("Full registered name"), {
      target: { value: "Ephrem Tesfaye" },
    });
    fireEvent.change(screen.getByLabelText("Telebirr phone number"), {
      target: { value: "+251 914-708-903" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Add number" }));

    await waitFor(() =>
      expect(createMock).toHaveBeenCalledWith(
        {
          fullName: "Ephrem Tesfaye",
          phoneNumber: "+251914708903",
        },
        expect.any(Object),
      ),
    );
    expect(await screen.findByText("Ephrem Tesfaye")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Deactivate" })).toBeInTheDocument();
  });

  it("requires confirmation before deactivating a number", async () => {
    accountsMock.mockResolvedValue([
      {
        id: 8,
        fullName: "Ephrem Tesfaye",
        phoneNumber: "251914708903",
        active: true,
        playerDepositsEnabled: true,
      },
    ]);
    renderPage();

    fireEvent.click(await screen.findByRole("button", { name: "Deactivate" }));

    expect(
      await screen.findByRole("heading", {
        name: "Deactivate Telebirr number?",
      }),
    ).toBeInTheDocument();
    expect(setActiveMock).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole("button", { name: "Cancel" }));
    await waitFor(() =>
      expect(
        screen.queryByRole("heading", {
          name: "Deactivate Telebirr number?",
        }),
      ).not.toBeInTheDocument(),
    );
    expect(setActiveMock).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole("button", { name: "Deactivate" }));
    fireEvent.click(
      await screen.findByRole("button", { name: "Confirm" }),
    );

    await waitFor(() =>
      expect(setActiveMock).toHaveBeenCalledWith(8, false),
    );
  });

  it("requires confirmation before activating a number", async () => {
    accountsMock.mockResolvedValue([
      {
        id: 8,
        fullName: "Ephrem Tesfaye",
        phoneNumber: "251914708903",
        active: false,
        playerDepositsEnabled: false,
      },
    ]);
    renderPage();

    fireEvent.click(await screen.findByRole("button", { name: "Activate" }));

    expect(
      await screen.findByRole("heading", {
        name: "Activate Telebirr number?",
      }),
    ).toBeInTheDocument();
    expect(setActiveMock).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Confirm" }));

    await waitFor(() =>
      expect(setActiveMock).toHaveBeenCalledWith(8, true),
    );
  });
});
