import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { type PropsWithChildren } from "react";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { approveDeposit, deposits, verifyDeposit } from "../../api/admin";
import { clearSession, writeSession } from "../../api/session";
import i18n from "../../i18n";
import { DepositsPage } from "./DepositsPage";

vi.mock("../../api/admin", () => ({
  approveDeposit: vi.fn(),
  deposits: vi.fn(),
  rejectDeposit: vi.fn(),
  verifyDeposit: vi.fn(),
}));

const depositsMock = vi.mocked(deposits);
const approveMock = vi.mocked(approveDeposit);
const verifyMock = vi.mocked(verifyDeposit);

function depositResponse(status = "PENDING") {
  return {
    content: [
      {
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
      },
    ],
    page: 0,
    size: 20,
    totalElements: 42,
    totalPages: 3,
    first: true,
    last: false,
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
      <MemoryRouter>{children}</MemoryRouter>
    </QueryClientProvider>
  );
}

function createDepositRoutesWrapper({ children }: PropsWithChildren) {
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

function createPendingDepositsWrapper({ children }: PropsWithChildren) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return (
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={["/deposits?status=PENDING"]}>{children}</MemoryRouter>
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
    depositsMock.mockReset();
    depositsMock.mockResolvedValue(depositResponse());
    approveMock.mockReset().mockResolvedValue(depositResponse().content[0] as never);
    verifyMock.mockReset().mockResolvedValue({ outcome: "MATCHED" } as never);
  });

  it("shows deposit and player details and links to the detail page", async () => {
    render(<DepositsPage />, { wrapper: createWrapper });

    expect(await screen.findByTestId("deposit-row-32")).toBeInTheDocument();
    expect(screen.getByText("TXN-8842")).toBeInTheDocument();
    expect(screen.getByText("Player Name")).toBeInTheDocument();
    expect(screen.getByText("+251911000014")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "deposit-operation-32" })).toBeInTheDocument();
    expect(screen.queryByText("View details")).not.toBeInTheDocument();
    expect(screen.queryByText("Deposit #32")).not.toBeInTheDocument();
    expect(screen.queryByText("Player #14")).not.toBeInTheDocument();
    expect(screen.getByTestId("deposit-details-32")).toBeInTheDocument();
    expect(screen.queryByTestId("deposit-verify-32")).not.toBeInTheDocument();
    expect(screen.queryByTestId("deposit-review-32")).not.toBeInTheDocument();
    expect(depositsMock).toHaveBeenCalledWith(0, 20, undefined, undefined);
  });

  it("shows masked references and lets support verify without a linked receiving account", async () => {
    writeSessionWithRoles(["SUPPORT"]);
    depositsMock.mockResolvedValue({
      ...depositResponse(),
      content: [{ ...depositResponse().content[0], receivingBankAccountId: null }],
    });
    render(<DepositsPage />, { wrapper: createWrapper });

    await screen.findByTestId("deposit-row-32");

    expect(screen.getByText("****8842")).toBeInTheDocument();
    expect(screen.getByTestId("deposit-verify-32")).toBeInTheDocument();
    expect(screen.getByTestId("deposit-reject-32")).toBeInTheDocument();
    expect(screen.queryByTestId("deposit-approve-32")).not.toBeInTheDocument();
    const user = userEvent.setup();
    await user.click(screen.getByTestId("deposit-verify-32"));
    expect(await screen.findByRole("textbox", { name: "Bank statement payment reference" })).toBeInTheDocument();
    expect(screen.queryByText("TXN-8842")).not.toBeInTheDocument();
  });

  it("uses a filled destructive confirmation when support rejects a deposit", async () => {
    writeSessionWithRoles(["SUPPORT"]);
    const user = userEvent.setup();
    render(<DepositsPage />, { wrapper: createWrapper });

    await user.click(await screen.findByTestId("deposit-details-32"));
    await user.click(await screen.findByRole("button", { name: "Reject" }));

    await screen.findByRole("dialog");
    expect(screen.getByRole("button", { name: "Reject" })).toHaveClass("MuiButton-containedError");
    expect(screen.getByRole("button", { name: "Cancel" })).not.toHaveClass("MuiButton-containedError");
  });

  it("lets administrators approve only a deposit verified by another user", async () => {
    writeSessionWithRoles(["ADMIN"]);
    depositsMock.mockResolvedValue({
      ...depositResponse(),
      content: depositResponse().content.map((deposit) => ({ ...deposit, verifiedBy: 6, statementRecordedByUserId: 8 })),
    });
    render(<DepositsPage />, { wrapper: createWrapper });

    expect(await screen.findByTestId("deposit-approve-32")).toBeEnabled();
  });

  it("disables self-approval and explains that another staff member must approve", async () => {
    const user = userEvent.setup();
    depositsMock.mockResolvedValue({
      ...depositResponse(),
      content: depositResponse().content.map((deposit) => ({ ...deposit, verifiedBy: 5, statementRecordedByUserId: 8 })),
    });
    render(<DepositsPage />, { wrapper: createWrapper });

    const approveButton = await screen.findByTestId("deposit-approve-32");
    expect(approveButton).toBeDisabled();
    await user.hover(approveButton.parentElement!);
    expect(await screen.findByRole("tooltip")).toHaveTextContent("A different authorized staff member must approve this verified deposit.");
  });

  it("displays localized labels for canonical deposit statuses", async () => {
    depositsMock.mockResolvedValue(depositResponse("PENDING"));
    const user = userEvent.setup();
    render(<DepositsPage />, { wrapper: createWrapper });

    expect(await screen.findByText("Pending")).toBeInTheDocument();
    expect(screen.queryByText("VERIFIED")).not.toBeInTheDocument();
    await user.click(screen.getByRole("combobox", { name: "Status" }));

    expect(
      screen.getAllByRole("option").map((option) => option.textContent),
    ).toEqual(["All statuses", "Pending", "Approved", "Rejected"]);
  });

  it("opens the reference verification dialog for support", async () => {
    writeSessionWithRoles(["SUPPORT"]);
    const user = userEvent.setup();
    render(<DepositsPage />, { wrapper: createDepositRoutesWrapper });

    await user.click(await screen.findByTestId("deposit-verify-32"));
    expect(await screen.findByRole("dialog")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Verify and deposit" })).toBeDisabled();
    expect(screen.getByTestId("deposit-reject-32")).toBeInTheDocument();
  });

  it("automatically credits a support-verified reference match", async () => {
    writeSessionWithRoles(["SUPPORT"]);
    depositsMock.mockResolvedValue({
      ...depositResponse(),
      content: [{ ...depositResponse().content[0], receivingBankAccountId: null }],
    });
    const user = userEvent.setup();
    render(<DepositsPage />, { wrapper: createWrapper });

    await user.click(await screen.findByTestId("deposit-verify-32"));
    await user.type(await screen.findByRole("textbox", { name: "Bank statement payment reference" }), "TXN-8842");
    await user.click(screen.getByRole("button", { name: "Verify and deposit" }));

    await waitFor(() => {
      expect(verifyMock).toHaveBeenCalledWith(32, "TXN-8842", expect.stringMatching(/-verify$/));
      expect(approveMock).toHaveBeenCalledWith(32, {
        reviewNote: "SUPPORT_REFERENCE_MATCHED",
        idempotencyKey: expect.stringMatching(/-approve$/),
      });
    });
  });

  it("does not credit a support reference mismatch", async () => {
    writeSessionWithRoles(["SUPPORT"]);
    verifyMock.mockResolvedValue({ outcome: "REFERENCE_MISMATCH" } as never);
    const user = userEvent.setup();
    render(<DepositsPage />, { wrapper: createWrapper });

    await user.click(await screen.findByTestId("deposit-verify-32"));
    await user.type(await screen.findByRole("textbox", { name: "Bank statement payment reference" }), "WRONG-REF");
    await user.click(screen.getByRole("button", { name: "Verify and deposit" }));

    expect(await screen.findByText("The payment reference did not match the player's submitted reference. Check it and try again.")).toBeInTheDocument();
    expect(approveMock).not.toHaveBeenCalled();
  });

  it("lets administrators inspect and verify rejected deposits", async () => {
    depositsMock.mockResolvedValue(depositResponse("REJECTED"));
    const user = userEvent.setup();
    render(<DepositsPage />, { wrapper: createWrapper });

    await screen.findByTestId("deposit-row-32");

    await user.click(screen.getByTestId("deposit-details-32"));

    expect(
      await screen.findByRole("heading", { name: "Deposit details #32" }),
    ).toBeInTheDocument();
    expect(screen.getByTestId("deposit-verify-32")).toBeInTheDocument();
  });

  it("uses the pending status when opened from the dashboard review metric", async () => {
    render(<DepositsPage />, { wrapper: createPendingDepositsWrapper });

    await screen.findByTestId("deposit-row-32");
    expect(depositsMock).toHaveBeenCalledWith(0, 20, undefined, "PENDING");
  });

  it("passes search and status filters to the server", async () => {
    const user = userEvent.setup();
    render(<DepositsPage />, { wrapper: createWrapper });

    await screen.findByTestId("deposit-row-32");
    await user.type(
      screen.getByRole("textbox", { name: "Search deposit, player, payment reference, or operation" }),
      "TXN",
    );
    await waitFor(() => expect(depositsMock).toHaveBeenLastCalledWith(0, 20, "TXN", undefined));

    await user.click(screen.getByRole("combobox", { name: "Status" }));
    await user.click(await screen.findByRole("option", { name: "Approved" }));
    await waitFor(() => expect(depositsMock).toHaveBeenLastCalledWith(0, 20, "TXN", "APPROVED"));
  });

  it("requests the next server page", async () => {
    const user = userEvent.setup();
    render(<DepositsPage />, { wrapper: createWrapper });

    await screen.findByTestId("deposit-row-32");
    await user.click(screen.getByRole("button", { name: "Go to next page" }));

    await waitFor(() => expect(depositsMock).toHaveBeenLastCalledWith(1, 20, undefined, undefined));
  });
});
