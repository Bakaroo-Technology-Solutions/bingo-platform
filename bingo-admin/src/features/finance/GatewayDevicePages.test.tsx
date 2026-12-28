import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type {
  DepositBankAccountResponse,
  PaymentGatewayDeviceDetailsResponse,
  PaymentGatewayInvitationResponse,
} from "../../api/admin";
import { ApiError } from "../../api/types";
import i18n from "../../i18n";
import { GatewayDeviceDetailsPage } from "./GatewayDeviceDetailsPage";
import { GatewayDeviceRegistrationPage } from "./GatewayDeviceRegistrationPage";

const api = vi.hoisted(() => ({
  createInvitation: vi.fn(),
  recoverInvitation: vi.fn(),
  replaceInvitation: vi.fn(),
  receivingAccounts: vi.fn(),
  providers: vi.fn(),
  deviceAudit: vi.fn(),
  deviceDetails: vi.fn(),
  updateAssignment: vi.fn(),
  updateDevice: vi.fn(),
}));

vi.mock("../../api/admin", () => ({
  createPaymentGatewayInvitation: api.createInvitation,
  recoverPaymentGatewayInvitation: api.recoverInvitation,
  replacePaymentGatewayInvitation: api.replaceInvitation,
  depositReceivingAccounts: api.receivingAccounts,
  paymentGatewayProviders: api.providers,
  paymentGatewayDeviceAudit: api.deviceAudit,
  paymentGatewayDeviceDetails: api.deviceDetails,
  updatePaymentGatewayAssignment: api.updateAssignment,
  updatePaymentGatewayDevice: api.updateDevice,
}));

const accounts: DepositBankAccountResponse[] = [
  {
    id: 1,
    bankName: "TELEBIRR",
    paymentProviderCode: "TELEBIRR",
    maskedAccountNumber: "****1234",
    accountHolderName: "Bingo",
    currency: "ETB",
    active: true,
    playerDepositsEnabled: true,
    gatewayAssignmentEnabled: true,
  },
  {
    id: 2,
    bankName: "TELEBIRR",
    paymentProviderCode: "TELEBIRR",
    maskedAccountNumber: "****5678",
    accountHolderName: "Bingo Secondary",
    currency: "ETB",
    active: true,
    playerDepositsEnabled: true,
    gatewayAssignmentEnabled: true,
  },
  {
    id: 3,
    bankName: "TELEBIRR",
    paymentProviderCode: "TELEBIRR",
    maskedAccountNumber: "****9999",
    accountHolderName: "Disabled",
    currency: "ETB",
    active: false,
    playerDepositsEnabled: true,
    gatewayAssignmentEnabled: true,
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
  const router = createMemoryRouter([
    { path: "/payment-gateways/devices/new", element: <GatewayDeviceRegistrationPage /> },
    { path: "/payment-gateways/devices/:deviceIdentifier", element: <GatewayDeviceDetailsPage /> },
    { path: "/payment-gateways/overview", element: <div>Gateway overview route</div> },
    { path: "/payment-gateways/devices", element: <div>Gateway devices route</div> },
    { path: "*", element: <div>Other route</div> },
  ], { initialEntries: [path] });
  return render(
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
}

describe("Payment Gateway device pages", () => {
  afterEach(cleanup);

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    window.sessionStorage.removeItem("bingo-admin:gateway-invitation-request-key");
    api.createInvitation.mockReset();
    api.recoverInvitation.mockReset().mockResolvedValue({
      status: "NOT_FOUND",
      invitationIdentifier: null,
      displayName: null,
      receivingBankAccountId: null,
      expiresAt: null,
      usedAt: null,
      deviceIdentifier: null,
    });
    api.replaceInvitation.mockReset();
    api.receivingAccounts.mockReset().mockResolvedValue(accounts);
    api.providers.mockReset().mockResolvedValue([{
      providerCode: "TELEBIRR",
      displayName: "Telebirr",
      currency: "ETB",
      gatewayEnrollmentSupported: true,
      eventIngestionSupported: true,
      playerDepositSupported: true,
      settingsEnabled: true,
      eligibleReceivingAccountCount: 2,
      selectableForGatewayEnrollment: true,
    }]);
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
    expect(api.createInvitation).toHaveBeenCalledWith(
      "Front Counter",
      1,
      null,
      true,
      expect.stringMatching(/^[0-9a-f-]{36}$/),
      "TELEBIRR",
    );
    expect(window.sessionStorage.getItem("bingo-admin:gateway-invitation-request-key")).toBeNull();
    expect(screen.getByText("Invitation created. The device is awaiting enrollment.")).toBeInTheDocument();
  });

  it("does not expose enrollment while the provider is disabled", async () => {
    api.providers.mockResolvedValueOnce([{
      providerCode: "TELEBIRR",
      displayName: "Telebirr",
      currency: "ETB",
      gatewayEnrollmentSupported: true,
      eventIngestionSupported: true,
      playerDepositSupported: true,
      settingsEnabled: false,
      eligibleReceivingAccountCount: 2,
      selectableForGatewayEnrollment: false,
    }]);
    renderPage("/payment-gateways/devices/new");

    expect(await screen.findByDisplayValue("No supported provider available")).toBeInTheDocument();
    expect(screen.queryByRole("combobox", { name: "Company receiving account" })).not.toBeInTheDocument();
  });

  it("removes the duplicate page breadcrumb and provides navigation back to gateway devices", async () => {
    const user = userEvent.setup();
    renderPage("/payment-gateways/devices/new");

    expect(screen.queryByRole("navigation", { name: "Breadcrumb" })).not.toBeInTheDocument();
    await user.click(await screen.findByRole("button", { name: /Back to Gateway Devices/ }));

    expect(await screen.findByText("Gateway devices route")).toBeInTheDocument();
  });

  it("allows correction and retry after a definitive validation rejection", async () => {
    const user = userEvent.setup();
    const invitation: PaymentGatewayInvitationResponse = {
      invitationIdentifier: "invitation-2",
      enrollmentToken: "replacement-token",
      paymentProvider: "TELEBIRR",
      receivingBankAccountId: 2,
      expiresAt: new Date(Date.now() + 10 * 60_000).toISOString(),
      displayName: "Front Counter",
      receivingSubscriptionId: null,
      singleSimAuthorized: true,
    };
    api.createInvitation
      .mockRejectedValueOnce(new ApiError("Account is not eligible", {
        status: 409,
        code: "GATEWAY_ACCOUNT_NOT_ELIGIBLE",
      }))
      .mockResolvedValueOnce(invitation);
    renderPage("/payment-gateways/devices/new");

    await user.type(await screen.findByRole("textbox", { name: "Device name" }), "Front Counter");
    await user.click(screen.getByRole("combobox", { name: "Company receiving account" }));
    await user.click(await screen.findByRole("option", { name: /Bingo · \*\*\*\*1234/ }));
    await user.click(screen.getByRole("button", { name: "Generate enrollment invitation" }));

    expect(await screen.findByText("Account is not eligible")).toBeInTheDocument();
    const accountSelect = screen.getByRole("combobox", { name: "Company receiving account" });
    expect(accountSelect).toBeEnabled();
    await user.click(accountSelect);
    await user.click(await screen.findByRole("option", { name: /Bingo Secondary · \*\*\*\*5678/ }));
    await user.click(screen.getByRole("button", { name: "Generate enrollment invitation" }));

    expect(await screen.findByDisplayValue("replacement-token")).toBeInTheDocument();
    expect(api.createInvitation).toHaveBeenCalledTimes(2);
  });

  it("recovers an ambiguous result and expires the old invitation before replacing it", async () => {
    const user = userEvent.setup();
    const invitation: PaymentGatewayInvitationResponse = {
      invitationIdentifier: "invitation-replacement",
      enrollmentToken: "fresh-token",
      paymentProvider: "TELEBIRR",
      receivingBankAccountId: 1,
      expiresAt: new Date(Date.now() + 10 * 60_000).toISOString(),
      displayName: "Front Counter",
      receivingSubscriptionId: null,
      singleSimAuthorized: true,
    };
    api.createInvitation.mockRejectedValue(new ApiError("Request timed out", {
      status: 0,
      code: "NETWORK_ERROR",
      outcomeUnknown: true,
    }));
    api.recoverInvitation.mockResolvedValue({
      status: "PENDING",
      invitationIdentifier: "invitation-original",
      displayName: "Front Counter",
      receivingBankAccountId: 1,
      expiresAt: new Date(Date.now() + 10 * 60_000).toISOString(),
      usedAt: null,
      deviceIdentifier: null,
    });
    api.replaceInvitation.mockResolvedValue(invitation);
    renderPage("/payment-gateways/devices/new");

    await user.type(await screen.findByRole("textbox", { name: "Device name" }), "Front Counter");
    await user.click(screen.getByRole("combobox", { name: "Company receiving account" }));
    await user.click(await screen.findByRole("option", { name: /Bingo · \*\*\*\*1234/ }));
    await user.click(screen.getByRole("button", { name: "Generate enrollment invitation" }));

    const replaceButton = await screen.findByRole("button", { name: "Expire and replace invitation" });
    expect(screen.queryByLabelText("Enrollment token")).not.toBeInTheDocument();
    expect(api.recoverInvitation).toHaveBeenCalledWith(expect.stringMatching(/^[0-9a-f-]{36}$/));
    await user.click(replaceButton);

    expect(await screen.findByDisplayValue("fresh-token")).toBeInTheDocument();
    expect(api.replaceInvitation).toHaveBeenCalledWith(
      "invitation-original",
      expect.stringMatching(/^[0-9a-f-]{36}$/),
    );
    expect(window.sessionStorage.getItem("bingo-admin:gateway-invitation-request-key")).toBeNull();
  });

  it("shows operational details and links payment activity with the device filter", async () => {
    renderPage("/payment-gateways/devices/gateway%2Fqa-01");

    expect(await screen.findByRole("heading", { name: "QA Gateway" })).toBeInTheDocument();
    expect(document.querySelector(".admin-table-page")).not.toBeInTheDocument();
    expect(screen.getByText("12", { selector: "h5" })).toBeInTheDocument();
    expect(screen.getByText("EXTENDED_OFFLINE")).toBeInTheDocument();
    expect(screen.getByRole("navigation", { name: "Gateway device sections" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Receiving account and SIM assignment" }))
      .toHaveAttribute("href", "#gateway-device-assignment");
    expect(screen.getByRole("link", { name: "Audit history" }))
      .toHaveAttribute("href", "#gateway-device-audit");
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
        1,
        2,
        null,
        true,
        "Move to secondary account",
      );
    });
  });

  it("requires a reason selection before revoking a device and audits the selected reason", async () => {
    const user = userEvent.setup();
    renderPage("/payment-gateways/devices/gateway%2Fqa-01");

    await user.click(await screen.findByRole("button", { name: "Revoke" }));
    const confirmButton = screen.getByRole("button", { name: "Confirm" });
    expect(confirmButton).toBeDisabled();
    await user.click(screen.getByRole("combobox", { name: "Reason for status change" }));
    await user.click(await screen.findByRole("option", { name: "Device replaced" }));
    await user.click(confirmButton);

    await waitFor(() => {
      expect(api.updateDevice).toHaveBeenCalledWith("gateway/qa-01", "revoke", "Device replaced");
    });
  });

  it("requires details when the status-change reason is Other", async () => {
    const user = userEvent.setup();
    renderPage("/payment-gateways/devices/gateway%2Fqa-01");

    await user.click(await screen.findByRole("button", { name: "Revoke" }));
    await user.click(screen.getByRole("combobox", { name: "Reason for status change" }));
    await user.click(await screen.findByRole("option", { name: "Other" }));

    const confirmButton = screen.getByRole("button", { name: "Confirm" });
    expect(confirmButton).toBeDisabled();
    await user.type(screen.getByRole("textbox", { name: "Other reason (required)" }), "Legacy device retired");
    await user.click(confirmButton);

    await waitFor(() => {
      expect(api.updateDevice).toHaveBeenCalledWith(
        "gateway/qa-01",
        "revoke",
        "Other: Legacy device retired",
      );
    });
  });

  it("blocks breadcrumb navigation for unsaved assignment edits and disables lifecycle actions", async () => {
    const user = userEvent.setup();
    renderPage("/payment-gateways/devices/gateway%2Fqa-01");

    await user.click(await screen.findByRole("button", { name: "Edit assignment" }));
    await user.type(screen.getByRole("textbox", { name: "Reason for assignment change" }), "Pending review");
    expect(screen.getByRole("button", { name: "Revoke" })).toBeDisabled();
    await user.click(screen.getByRole("link", { name: "Payment Gateways" }));

    expect(await screen.findByText("Leave without saving?")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Keep editing" }));
    await waitFor(() => {
      expect(screen.getByRole("textbox", { name: "Reason for assignment change" })).toBeInTheDocument();
    });

    await user.click(screen.getByRole("link", { name: "Payment Gateways" }));
    await user.click(screen.getByRole("button", { name: "Leave page" }));
    expect(await screen.findByText("Gateway overview route")).toBeInTheDocument();
  });

  it("rejects stale assignment edits and requires review of refreshed data", async () => {
    const user = userEvent.setup();
    const latestDetails = {
      ...deviceDetails,
      device: { ...deviceDetails.device, assignmentVersion: 2, receivingBankAccountId: 2 },
    };
    api.deviceDetails.mockResolvedValueOnce(deviceDetails).mockResolvedValueOnce(latestDetails);
    api.updateAssignment.mockRejectedValue(new ApiError("Assignment changed", {
      status: 409,
      code: "GATEWAY_ASSIGNMENT_VERSION_CONFLICT",
    }));
    renderPage("/payment-gateways/devices/gateway%2Fqa-01");

    await user.click(await screen.findByRole("button", { name: "Edit assignment" }));
    await user.click(screen.getByRole("combobox", { name: "Company receiving account" }));
    await user.click(await screen.findByRole("option", { name: /Bingo Secondary · \*\*\*\*5678/ }));
    await user.type(screen.getByRole("textbox", { name: "Reason for assignment change" }), "Change account");
    await user.click(screen.getByRole("button", { name: "Save assignment" }));

    const reviewButton = await screen.findByRole("button", { name: "Review latest assignment" });
    expect(reviewButton).toBeEnabled();
    await user.click(reviewButton);
    expect(screen.getByRole("button", { name: "Save assignment" })).toBeDisabled();

    await user.click(screen.getByRole("combobox", { name: "Company receiving account" }));
    await user.click(await screen.findByRole("option", { name: /Bingo · \*\*\*\*1234/ }));
    await user.type(screen.getByRole("textbox", { name: "Reason for assignment change" }), "Reviewed and updated");
    await user.click(screen.getByRole("button", { name: "Save assignment" }));
    await waitFor(() => {
      expect(api.updateAssignment).toHaveBeenLastCalledWith(
        "gateway/qa-01",
        2,
        1,
        null,
        true,
        "Reviewed and updated",
      );
    });
  });
});
