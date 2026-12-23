import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type {
  DepositBankAccountResponse,
  PaymentGatewayDeviceDetailsResponse,
  PaymentGatewayInvitationResponse,
} from "../../api/admin";
import i18n from "../../i18n";
import { GatewayDeviceDetailsPage } from "./GatewayDeviceDetailsPage";
import { GatewayDeviceRegistrationPage } from "./GatewayDeviceRegistrationPage";

const api = vi.hoisted(() => ({
  createInvitation: vi.fn(),
  receivingAccounts: vi.fn(),
  deviceAudit: vi.fn(),
  deviceDetails: vi.fn(),
  updateAssignment: vi.fn(),
  updateDevice: vi.fn(),
}));

vi.mock("../../api/admin", () => ({
  createPaymentGatewayInvitation: api.createInvitation,
  depositReceivingAccounts: api.receivingAccounts,
  paymentGatewayDeviceAudit: api.deviceAudit,
  paymentGatewayDeviceDetails: api.deviceDetails,
  updatePaymentGatewayAssignment: api.updateAssignment,
  updatePaymentGatewayDevice: api.updateDevice,
}));

const accounts: DepositBankAccountResponse[] = [
  {
    id: 1,
    bankName: "TELEBIRR",
    maskedAccountNumber: "****1234",
    accountHolderName: "Bingo",
    currency: "ETB",
    active: true,
    playerDepositsEnabled: true,
  },
  {
    id: 2,
    bankName: "TELEBIRR",
    maskedAccountNumber: "****5678",
    accountHolderName: "Bingo Secondary",
    currency: "ETB",
    active: true,
    playerDepositsEnabled: true,
  },
  {
    id: 3,
    bankName: "TELEBIRR",
    maskedAccountNumber: "****9999",
    accountHolderName: "Disabled",
    currency: "ETB",
    active: false,
    playerDepositsEnabled: true,
  },
];

const deviceDetails: PaymentGatewayDeviceDetailsResponse = {
  device: {
    deviceIdentifier: "gateway/qa-01",
    displayName: "QA Gateway",
    paymentProvider: "TELEBIRR",
    receivingBankAccountId: 1,
    assignmentVersion: 1,
    receivingSubscriptionId: null,
    singleSimAuthorized: true,
    deviceStatus: "ACTIVE",
    credentialStatus: "ACTIVE",
    healthStatus: "ONLINE",
    applicationVersion: "1.2.3",
    reportedParserVersion: "telebirr-incoming-template-v3",
    lastHeartbeatAt: "2026-04-15T12:30:00Z",
    lastSuccessfulEventDeliveryAt: "2026-04-15T12:29:00Z",
    pendingEventCount: 0,
    smsPermissionAvailable: true,
    paymentUploadStalled: false,
    registeredAt: "2026-04-15T12:00:00Z",
    revokedAt: null,
  },
  activity: {
    receivedPaymentEvents: 12,
    matchedPayments: 8,
    unmatchedPayments: 4,
    pendingVerification: 2,
    verificationExceptions: 1,
    failedPaymentProcessing: 0,
  },
  alerts: [{
    id: 7,
    alertType: "EXTENDED_OFFLINE",
    deviceIdentifier: "gateway/qa-01",
    status: "OPEN",
    firstSeenAt: "2026-04-15T12:00:00Z",
    lastSeenAt: "2026-04-15T12:30:00Z",
    occurrenceCount: 3,
    resolvedAt: null,
  }],
};

function renderPage(path: string) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="/payment-gateways/devices/new" element={<GatewayDeviceRegistrationPage />} />
          <Route path="/payment-gateways/devices/:deviceIdentifier" element={<GatewayDeviceDetailsPage />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe("Payment Gateway device pages", () => {
  afterEach(cleanup);

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    api.createInvitation.mockReset();
    api.receivingAccounts.mockReset().mockResolvedValue(accounts);
    api.deviceAudit.mockReset().mockResolvedValue([]);
    api.deviceDetails.mockReset().mockResolvedValue(deviceDetails);
    api.updateAssignment.mockReset().mockResolvedValue(undefined);
    api.updateDevice.mockReset().mockResolvedValue(undefined);
  });

  it("creates an enrollment invitation from eligible accounts without exposing a backend URL field", async () => {
    const user = userEvent.setup();
    const invitation: PaymentGatewayInvitationResponse = {
      invitationIdentifier: "invitation-1",
      enrollmentToken: "one-time-token",
      paymentProvider: "TELEBIRR",
      receivingBankAccountId: 1,
      expiresAt: new Date(Date.now() + 10 * 60_000).toISOString(),
      displayName: "Front Counter",
      receivingSubscriptionId: null,
      singleSimAuthorized: true,
    };
    api.createInvitation.mockResolvedValue(invitation);
    renderPage("/payment-gateways/devices/new");

    expect(await screen.findByText("Company receiving account")).toBeInTheDocument();
    expect(screen.queryByLabelText(/Backend HTTPS URL/i)).not.toBeInTheDocument();
    expect(screen.queryByText("Disabled · ****9999")).not.toBeInTheDocument();

    await user.type(screen.getByRole("textbox", { name: "Device name" }), "Front Counter");
    await user.click(screen.getByRole("combobox", { name: "Company receiving account" }));
    await user.click(await screen.findByRole("option", { name: /Bingo · \*\*\*\*1234/ }));
    await user.click(screen.getByRole("button", { name: "Generate enrollment invitation" }));

    expect(await screen.findByDisplayValue("one-time-token")).toBeInTheDocument();
    expect(api.createInvitation).toHaveBeenCalledWith("Front Counter", 1, null, true);
    expect(screen.getByText("Invitation created. The device is awaiting enrollment.")).toBeInTheDocument();
  });

  it("shows operational details and links payment activity with the device filter", async () => {
    renderPage("/payment-gateways/devices/gateway%2Fqa-01");

    expect(await screen.findByRole("heading", { name: "QA Gateway" })).toBeInTheDocument();
    expect(screen.getByText("12", { selector: "h5" })).toBeInTheDocument();
    expect(screen.getByText("EXTENDED_OFFLINE")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "View received payments" }))
      .toHaveAttribute("href", "/payment-gateways/payments?deviceIdentifier=gateway%2Fqa-01");
  });

  it("requires a reason before saving an assignment and submits the selected account", async () => {
    const user = userEvent.setup();
    renderPage("/payment-gateways/devices/gateway%2Fqa-01");

    await user.click(await screen.findByRole("button", { name: "Edit assignment" }));
    await user.click(screen.getByRole("combobox", { name: "Company receiving account" }));
    await user.click(await screen.findByRole("option", { name: /Bingo Secondary · \*\*\*\*5678/ }));

    const saveButton = screen.getByRole("button", { name: "Save assignment" });
    expect(saveButton).toBeDisabled();
    await user.type(screen.getByRole("textbox", { name: "Reason for assignment change" }), "Move to secondary account");
    await user.click(saveButton);

    await waitFor(() => {
      expect(api.updateAssignment).toHaveBeenCalledWith(
        "gateway/qa-01",
        2,
        null,
        true,
        "Move to secondary account",
      );
    });
  });

  it("requires an audited reason before revoking a device", async () => {
    const user = userEvent.setup();
    renderPage("/payment-gateways/devices/gateway%2Fqa-01");

    await user.click(await screen.findByRole("button", { name: "Revoke" }));
    const confirmButton = screen.getByRole("button", { name: "Confirm" });
    expect(confirmButton).toBeDisabled();
    await user.type(screen.getByRole("textbox", { name: "Reason for status change" }), "Device replaced");
    await user.click(confirmButton);

    await waitFor(() => {
      expect(api.updateDevice).toHaveBeenCalledWith("gateway/qa-01", "revoke", "Device replaced");
    });
  });
});
