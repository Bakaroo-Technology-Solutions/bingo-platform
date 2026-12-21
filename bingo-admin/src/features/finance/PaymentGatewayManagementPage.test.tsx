import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { PaymentGatewayManagementPage } from "./PaymentGatewayManagementPage";
import i18n from "../../i18n";

const { eventsMock } = vi.hoisted(() => ({ eventsMock: vi.fn() }));

vi.mock("../../api/admin", () => ({
  createPaymentGatewayInvitation: vi.fn(),
  depositAutomationControl: vi.fn(),
  depositReceivingAccounts: vi.fn(),
  deposits: vi.fn(),
  paymentGatewayDeviceAudit: vi.fn(),
  paymentGatewayDevices: vi.fn(),
  paymentGatewayEvents: eventsMock,
  paymentGatewayExceptions: vi.fn(),
  paymentGatewayOverview: vi.fn(),
  resolvePaymentGatewayException: vi.fn(),
  retryPaymentGatewayMatching: vi.fn(),
  updateDepositAutomationControl: vi.fn(),
  updatePaymentGatewayDevice: vi.fn(),
  updatePaymentGatewayAssignment: vi.fn(),
}));

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={["/payment-gateways/payments"]}>
        <Routes>
          <Route path="/payment-gateways/:section" element={<PaymentGatewayManagementPage />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe("PaymentGatewayManagementPage", () => {
  afterEach(cleanup);

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    eventsMock.mockReset().mockResolvedValue({
      content: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    });
  });

  it("refetches event history when sort order changes", async () => {
    const user = userEvent.setup();
    renderPage();

    await screen.findByText("No payment events match these filters.");
    expect(eventsMock).toHaveBeenLastCalledWith(expect.objectContaining({
      sort: "receivedAt",
      direction: "desc",
    }));

    await user.click(screen.getByRole("button", { name: "Transaction reference" }));
    await waitFor(() => {
      expect(eventsMock).toHaveBeenLastCalledWith(expect.objectContaining({
        sort: "reference",
        direction: "asc",
      }));
    });
  });
});
