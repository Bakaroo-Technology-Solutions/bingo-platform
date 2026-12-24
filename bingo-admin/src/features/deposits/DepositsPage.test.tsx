import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { type PropsWithChildren } from "react";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { deposits } from "../../api/admin";
import { clearSession, writeSession } from "../../api/session";
import i18n from "../../i18n";
import { DepositsPage } from "./DepositsPage";

vi.mock("../../api/admin", () => ({ deposits: vi.fn() }));

const depositsMock = vi.mocked(deposits);

function depositResponse(status = "PENDING") {
  return {
    content: [{
      id: 32,
      receivingBankAccountId: 7,
      operationId: "deposit-operation-32",
      playerId: 14,
      playerDisplayName: "Player Name",
      playerPhoneNumber: "+251911000014",
      submittedCashAmount: "100.00",
      currency: "ETB",
      conversionRateSnapshot: "1.000000",
      calculatedCreditAmount: "100.00",
      normalizedTelebirrReference: "TXN-8842",
      status,
      submittedAt: "2026-10-20T15:07:22Z",
      reviewedBy: null,
      reviewedAt: null,
      reviewNote: null,
      verifiedBy: null,
      verifiedAt: null,
      statementRecordedByUserId: null,
      paymentInstructions: null,
      approvalPaymentReference: null,
      approvalReason: null,
      approvalMakerUserId: null,
      approvalSubmittedAt: null,
    }],
    page: 0,
    size: 20,
    totalElements: 1,
    totalPages: 1,
    first: true,
    last: true,
  };
}

function writeSessionWithRoles(roles: string[]) {
  writeSession({
    accessToken: "test-token",
    tokenType: "Bearer",
    user: {
      id: 5,
      displayName: "Review Admin",
      phoneNumber: "251911000005",
      roles,
      identityType: "STAFF",
      status: "ACTIVE",
      createdAt: "2026-01-01T00:00:00.000Z",
      updatedAt: "2026-01-01T00:00:00.000Z",
      preferredLanguage: "en",
    },
  });
}

function createWrapper({ children }: PropsWithChildren) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return (
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={["/deposits"]}>
        <Routes>
          <Route path="/deposits" element={children} />
          <Route path="/deposits/:depositId" element={<div data-testid="deposit-detail-route" />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>
  );
}

describe("DepositsPage", () => {
  afterEach(() => {
    cleanup();
    clearSession();
  });

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    clearSession();
    writeSessionWithRoles(["ADMIN"]);
    depositsMock.mockReset().mockResolvedValue(depositResponse());
  });

  it("shows deposits with a single Review action that opens the details page", async () => {
    const user = userEvent.setup();
    render(<DepositsPage />, { wrapper: createWrapper });

    const row = await screen.findByTestId("deposit-row-32");
    expect(within(row).getByText("****8842")).toBeInTheDocument();
    expect(within(row).queryByText("TXN-8842")).not.toBeInTheDocument();
    expect(within(row).getByText("Player Name")).toBeInTheDocument();
    expect(within(row).getByText("+251911000014")).toBeInTheDocument();
    const reviewButton = within(row).getByRole("button", { name: "Review deposit #32" });
    expect(reviewButton).toHaveTextContent("Review");
    expect(within(row).queryByRole("button", { name: "Approve" })).not.toBeInTheDocument();
    expect(within(row).queryByRole("button", { name: "Reject" })).not.toBeInTheDocument();

    await user.click(reviewButton);

    expect(await screen.findByTestId("deposit-detail-route")).toBeInTheDocument();
    expect(depositsMock).toHaveBeenCalledWith(0, 20, undefined, undefined);
  });

  it("masks payment references regardless of legacy staff role", async () => {
    writeSessionWithRoles(["SUPPORT"]);
    render(<DepositsPage />, { wrapper: createWrapper });

    const row = await screen.findByTestId("deposit-row-32");
    expect(within(row).getByText("****8842")).toBeInTheDocument();
    expect(within(row).queryByText("TXN-8842")).not.toBeInTheDocument();
    expect(within(row).getByRole("button", { name: "Review deposit #32" })).toBeInTheDocument();
  });

  it("offers a separate status filter for deposits awaiting administrator confirmation", async () => {
    const user = userEvent.setup();
    depositsMock.mockResolvedValue(depositResponse("COMPLETION_PENDING"));
    render(<DepositsPage />, { wrapper: createWrapper });

    expect(await screen.findByText("Awaiting administrator confirmation")).toBeInTheDocument();
    await user.click(screen.getByRole("combobox", { name: "Status" }));

    expect(screen.getAllByRole("option").map((option) => option.textContent)).toEqual([
      "All statuses", "Pending", "Awaiting confirmation", "Approved", "Rejected",
    ]);
  });

  it("passes search and status filters to the server", async () => {
    const user = userEvent.setup();
    render(<DepositsPage />, { wrapper: createWrapper });

    await screen.findByTestId("deposit-row-32");
    await user.type(screen.getByRole("textbox", { name: "Search deposit, player, payment reference, or operation" }), "player");
    await waitFor(() => expect(depositsMock).toHaveBeenLastCalledWith(0, 20, "player", undefined));

    await user.click(screen.getByRole("combobox", { name: "Status" }));
    await user.click(await screen.findByRole("option", { name: "Awaiting confirmation" }));
    await waitFor(() => expect(depositsMock).toHaveBeenLastCalledWith(0, 20, "player", "COMPLETION_PENDING"));
  });
});
