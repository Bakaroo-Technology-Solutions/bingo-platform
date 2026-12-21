import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { PaymentGatewayManagementPage } from "./PaymentGatewayManagementPage";
import i18n from "../../i18n";

const { eventsMock, providerSettingsMock, providerSettingsUpdateMock, depositControlMock } = vi.hoisted(() => ({
  eventsMock: vi.fn(),
  providerSettingsMock: vi.fn(),
  providerSettingsUpdateMock: vi.fn(),
  depositControlMock: vi.fn(),
}));

vi.mock("../../api/admin", () => ({
  createPaymentGatewayInvitation: vi.fn(),
  depositAutomationControl: depositControlMock,
  depositReceivingAccounts: vi.fn(),
  deposits: vi.fn(),
  paymentGatewayDeviceAudit: vi.fn(),
  paymentGatewayDevices: vi.fn(),
  paymentGatewayEvents: eventsMock,
  paymentGatewayExceptions: vi.fn(),
  paymentGatewayOverview: vi.fn(),
  paymentGatewayProviderSettings: providerSettingsMock,
  resolvePaymentGatewayException: vi.fn(),
  retryPaymentGatewayMatching: vi.fn(),
  updateDepositAutomationControl: vi.fn(),
  updatePaymentGatewayDevice: vi.fn(),
  updatePaymentGatewayAssignment: vi.fn(),
  updatePaymentGatewayProviderSettings: providerSettingsUpdateMock,
}));

function renderPage(path = "/payment-gateways/payments") {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[path]}>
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
    providerSettingsMock.mockReset().mockResolvedValue({
      providerName: "TELEBIRR",
      enabled: true,
      authorizedSmsSenderIdentifiers: ["127"],
      currency: "ETB",
      providerTimezone: "Africa/Addis_Ababa",
      supportedParserVersion: "telebirr-incoming-template-v2",
      configurationVersion: 1,
      updatedByUserId: null,
      updatedAt: "2026-04-15T12:30:00Z",
    });
    providerSettingsUpdateMock.mockReset().mockResolvedValue({});
    depositControlMock.mockReset().mockResolvedValue({
      paused: true,
      automaticApprovalAvailable: false,
      version: 1,
      updatedByUserId: null,
      updatedAt: "2026-04-15T12:30:00Z",
      updateReason: null,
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

  it("updates the audited sender allowlist from the provider settings screen", async () => {
    const user = userEvent.setup();
    renderPage("/payment-gateways/settings");

    await screen.findByText("Telebirr provider settings");
    const senders = screen.getByLabelText("Authorized SMS sender identifiers");
    await user.clear(senders);
    await user.type(senders, "127, 123");
    await user.type(
      screen.getByLabelText("Configuration change reason (required)"),
      "Owner confirmed secondary shortcode",
    );
    await user.click(screen.getByRole("button", { name: "Save provider settings" }));

    await waitFor(() => {
      expect(providerSettingsUpdateMock).toHaveBeenCalledWith({
        enabled: true,
        authorizedSmsSenderIdentifiers: ["127", "123"],
        currency: "ETB",
        providerTimezone: "Africa/Addis_Ababa",
        supportedParserVersion: "telebirr-incoming-template-v2",
        reason: "Owner confirmed secondary shortcode",
      });
    });
  });
});
