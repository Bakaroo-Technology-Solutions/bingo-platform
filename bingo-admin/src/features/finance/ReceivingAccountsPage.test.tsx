import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactNode } from "react";
import { MemoryRouter, Route, Routes, useLocation } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";
import { useSession, type AdminAuthSession } from "../../api/session";
import {
  createReceivingAccount,
  managedReceivingAccount,
  managedReceivingAccounts,
  paymentGatewayDevices,
  paymentGatewayEvents,
  paymentGatewayProviders,
  updateReceivingAccount,
} from "../../api/admin";
import type {
  PaymentGatewayDeviceResponse,
  PaymentGatewayEventResponse,
  PaymentGatewayProviderCatalogEntry,
  ReceivingAccountManagementResponse,
} from "../../api/admin";
import i18n from "../../i18n";
import {
  ReceivingAccountCreatePage,
  ReceivingAccountDetailsPage,
  ReceivingAccountsPage,
} from "./ReceivingAccountsPage";

vi.mock("../../api/admin", () => ({
  createReceivingAccount: vi.fn(),
  managedReceivingAccount: vi.fn(),
  managedReceivingAccounts: vi.fn(),
  paymentGatewayDevices: vi.fn(),
  paymentGatewayEvents: vi.fn(),
  paymentGatewayProviders: vi.fn(),
  updateReceivingAccount: vi.fn(),
}));

vi.mock("../../api/session", () => ({
  hasPermission: vi.fn((user: { effectivePermissions?: string[] } | null, permission: string) =>
    user?.effectivePermissions?.includes(permission) === true),
  useSession: vi.fn(),
}));

const sessionMock = vi.mocked(useSession);

function sessionWithPermissions(effectivePermissions: string[]): AdminAuthSession {
  return {
    accessToken: "test-token",
    tokenType: "Bearer",
    user: {
      id: 7,
      displayName: "Gateway staff",
      email: null,
      phoneNumber: null,
      roles: [],
      identityType: "STAFF",
      staffRoles: [],
      effectivePermissions,
      status: "ACTIVE",
      createdAt: "",
      updatedAt: "",
    },
  };
}

const account: ReceivingAccountManagementResponse = {
  id: 31,
  paymentProviderCode: "TELEBIRR",
  providerName: "Telebirr",
  integrationStatus: "READY",
  providerDepositsAvailable: true,
  providerGatewayEnrollmentSupported: true,
  accountType: "Merchant",
  accountHolderName: "Sunset Bingo",
  maskedAccountNumber: "****7890",
  currency: "ETB",
  internalDescription: "Primary test account",
  active: true,
  playerDepositsEnabled: true,
  gatewayAssignmentEnabled: true,
  configurationVersion: 4,
  assignedDeviceCount: 1,
  paymentEventCount: 9,
  unmatchedPaymentEventCount: 2,
  depositClaimCount: 7,
  lastPaymentEventAt: "2026-10-03T08:00:00Z",
  createdAt: "2026-10-01T08:00:00Z",
  updatedAt: "2026-10-03T08:00:00Z",
  auditHistory: [{
    id: 1,
    action: "RECEIVING_ACCOUNT_CREATED",
    actorDisplayName: "Admin User",
    reason: "Initial setup",
    createdAt: "2026-10-01T08:00:00Z",
  }],
};

function provider(
  providerCode: string,
  displayName: string,
  ready: boolean,
  depositsAvailable: boolean,
  gatewayEnrollmentSupported: boolean,
  supportedCurrencies: string[],
): PaymentGatewayProviderCatalogEntry {
  return {
    providerCode,
    displayName,
    description: `${displayName} integration`,
    integrationStatus: ready ? "READY" : "NOT_INTEGRATED",
    administrativelyEnabled: ready,
    currency: supportedCurrencies[0] ?? "",
    supportedCurrencies,
    supportedIntegrationMethods: [],
    gatewayEnrollmentSupported,
    eventIngestionSupported: ready,
    playerDepositSupported: depositsAvailable,
    smsParsingSupported: ready,
    paymentMatchingSupported: ready,
    trustedVerificationSupported: false,
    automaticApprovalEligible: false,
    reconciliationSupported: false,
    depositsAvailable,
    withdrawalsAvailable: false,
    verificationAvailability: "UNAVAILABLE",
    operationalHealth: "UNKNOWN",
    settingsEnabled: ready,
    eligibleReceivingAccountCount: 0,
    registeredDeviceCount: 0,
    selectableForGatewayEnrollment: gatewayEnrollmentSupported,
    configurationVersion: 1,
    updatedByUserId: null,
    createdAt: "2026-10-01T08:00:00Z",
    updatedAt: "2026-10-01T08:00:00Z",
  };
}

function CurrentPath() {
  const location = useLocation();
  return <output data-testid="current-path">{location.pathname}</output>;
}

function renderPage(path: string, page: ReactNode, permissions = [
  "GATEWAY_RECEIVING_ACCOUNT_VIEW",
  "GATEWAY_RECEIVING_ACCOUNT_MANAGE",
  "GATEWAY_RECEIVING_ACCOUNT_ACTIVATE",
]) {
  sessionMock.mockReturnValue(sessionWithPermissions(permissions));
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="/payment-gateways/receiving-accounts" element={<>{page}<CurrentPath /></>} />
          <Route path="/payment-gateways/receiving-accounts/new" element={<><ReceivingAccountCreatePage /><CurrentPath /></>} />
          <Route path="/payment-gateways/receiving-accounts/:accountId" element={<><ReceivingAccountDetailsPage /><CurrentPath /></>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

afterEach(() => {
  cleanup();
  vi.resetAllMocks();
  void i18n.changeLanguage("en");
});

describe("ReceivingAccountsPage", () => {
  it("lists provider-scoped accounts with assignment and reconciliation summaries", async () => {
    vi.mocked(managedReceivingAccounts).mockResolvedValue([account]);
    renderPage("/payment-gateways/receiving-accounts", <ReceivingAccountsPage />);

    expect(await screen.findByText((_content, element) =>
      element?.tagName === "P" && element.textContent?.includes("****7890") === true,
    )).toBeInTheDocument();
    expect(screen.getByText("9 / 2")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "View details" })).toHaveAttribute(
      "href",
      "/payment-gateways/receiving-accounts/31",
    );
  });

  it("does not offer account creation to view-only staff", async () => {
    vi.mocked(managedReceivingAccounts).mockResolvedValue([account]);
    renderPage("/payment-gateways/receiving-accounts", <ReceivingAccountsPage />, [
      "GATEWAY_RECEIVING_ACCOUNT_VIEW",
    ]);

    expect(await screen.findByText((_content, element) =>
      element?.tagName === "P" && element.textContent?.includes("****7890") === true,
    )).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Add receiving account" })).not.toBeInTheDocument();
  });

  it("offers only operational providers and creates a provider-aware account", async () => {
    vi.mocked(paymentGatewayProviders).mockResolvedValue([
      provider("TELEBIRR", "Telebirr", true, true, true, ["ETB"]),
      provider("CBE_BIRR", "CBE Birr", false, false, false, []),
      provider("MPESA", "M-PESA", false, false, false, []),
    ]);
    vi.mocked(createReceivingAccount).mockResolvedValue(account);
    renderPage("/payment-gateways/receiving-accounts/new", <ReceivingAccountCreatePage />);
    const user = userEvent.setup();

    await user.click(await screen.findByRole("combobox", { name: "Payment provider" }));
    expect(screen.getByRole("option", { name: /Telebirr/ })).toBeInTheDocument();
    expect(screen.queryByRole("option", { name: /CBE Birr/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("option", { name: /M-PESA/ })).not.toBeInTheDocument();
    await user.click(screen.getByRole("option", { name: /Telebirr/ }));
    await user.click(screen.getByRole("combobox", { name: "Account type" }));
    await user.click(screen.getByRole("option", { name: "Merchant" }));
    await user.type(screen.getByRole("textbox", { name: "Account holder name" }), "Sunset Bingo");
    await user.type(screen.getByRole("textbox", { name: "Account identifier" }), "1234567890");
    await user.click(screen.getByRole("combobox", { name: "Audit reason" }));
    await user.click(screen.getByRole("option", { name: "Initial account setup" }));
    await user.click(screen.getByRole("button", { name: "Create receiving account" }));

    await waitFor(() => expect(vi.mocked(createReceivingAccount).mock.calls[0]?.[0]).toEqual(expect.objectContaining({
      paymentProviderCode: "TELEBIRR",
      accountType: "Merchant",
      accountHolderName: "Sunset Bingo",
      accountIdentifier: "1234567890",
      currency: "ETB",
      playerDepositsEnabled: true,
      gatewayAssignmentEnabled: true,
      reason: "Initial account setup",
    })));
  });

  it("allows custom account type and audit reason values when Other is selected", async () => {
    vi.mocked(paymentGatewayProviders).mockResolvedValue([
      provider("TELEBIRR", "Telebirr", true, true, true, ["ETB"]),
    ]);
    vi.mocked(createReceivingAccount).mockResolvedValue(account);
    renderPage("/payment-gateways/receiving-accounts/new", <ReceivingAccountCreatePage />);
    const user = userEvent.setup();

    await user.click(await screen.findByRole("combobox", { name: "Payment provider" }));
    await user.click(screen.getByRole("option", { name: /Telebirr/ }));
    await user.click(screen.getByRole("combobox", { name: "Account type" }));
    await user.click(screen.getByRole("option", { name: "Other (enter manually)" }));
    await user.type(screen.getByRole("textbox", { name: "Custom account type" }), "Agent");
    await user.click(screen.getByRole("combobox", { name: "Audit reason" }));
    await user.click(screen.getByRole("option", { name: "Other (enter manually)" }));
    await user.type(screen.getByRole("textbox", { name: "Custom audit reason" }), "Approved by treasury for pilot");
    await user.type(screen.getByRole("textbox", { name: "Account holder name" }), "Sunset Bingo");
    await user.type(screen.getByRole("textbox", { name: "Account identifier" }), "1234567890");
    await user.click(screen.getByRole("button", { name: "Create receiving account" }));

    await waitFor(() => expect(vi.mocked(createReceivingAccount).mock.calls[0]?.[0]).toEqual(expect.objectContaining({
      accountType: "Agent",
      reason: "Approved by treasury for pilot",
    })));
  });

  it("creates a disabled draft when the manager lacks activation permission", async () => {
    vi.mocked(paymentGatewayProviders).mockResolvedValue([
      provider("TELEBIRR", "Telebirr", true, true, true, ["ETB"]),
    ]);
    vi.mocked(createReceivingAccount).mockResolvedValue(account);
    vi.mocked(managedReceivingAccount).mockResolvedValue(account);
    vi.mocked(paymentGatewayDevices).mockResolvedValue([]);
    vi.mocked(paymentGatewayEvents).mockResolvedValue({
      content: [],
      page: 0,
      size: 25,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    });
    renderPage("/payment-gateways/receiving-accounts/new", <ReceivingAccountCreatePage />, [
      "GATEWAY_RECEIVING_ACCOUNT_MANAGE",
    ]);
    const user = userEvent.setup();

    await user.click(await screen.findByRole("combobox", { name: "Payment provider" }));
    await user.click(screen.getByRole("option", { name: /Telebirr/ }));
    await user.type(screen.getByRole("textbox", { name: "Account holder name" }), "Sunset Bingo");
    await user.type(screen.getByRole("textbox", { name: "Account identifier" }), "1234567890");
    await user.click(screen.getByRole("combobox", { name: "Audit reason" }));
    await user.click(screen.getByRole("option", { name: "Initial account setup" }));
    await user.click(screen.getByRole("button", { name: "Create receiving account" }));

    await waitFor(() => expect(vi.mocked(createReceivingAccount).mock.calls[0]?.[0]).toEqual(expect.objectContaining({
      active: false,
      playerDepositsEnabled: false,
      gatewayAssignmentEnabled: false,
    })));
  });

  it("shows assigned devices, payment activity and audit history and saves versioned changes", async () => {
    const device: PaymentGatewayDeviceResponse = {
      deviceIdentifier: "gateway-qa-1",
      displayName: "QA Gateway",
      paymentProvider: "TELEBIRR",
      receivingBankAccountId: account.id,
      assignmentVersion: 1,
      receivingSubscriptionId: null,
      singleSimAuthorized: false,
      deviceStatus: "ACTIVE",
      credentialStatus: "ACTIVE",
      healthStatus: "ONLINE",
      applicationVersion: "1.0.0",
      reportedParserVersion: "1",
      lastHeartbeatAt: "2026-10-03T08:00:00Z",
      lastSuccessfulEventDeliveryAt: null,
      pendingEventCount: 0,
      smsPermissionAvailable: true,
      paymentUploadStalled: false,
      registeredAt: "2026-10-01T08:00:00Z",
      revokedAt: null,
    };
    const event: PaymentGatewayEventResponse = {
      id: 9,
      eventIdentifier: "event-9",
      provider: "TELEBIRR",
      transactionReference: "****1234",
      payerPhoneMasked: "2519****000",
      receivingAccountId: account.id,
      receivingAccountName: account.accountHolderName,
      amount: "100.00",
      currency: "ETB",
      paymentAt: "2026-10-03T07:59:00Z",
      receivedAt: "2026-10-03T08:00:00Z",
      deviceIdentifier: "gateway-qa-1",
      matchingStatus: "UNMATCHED",
      verificationStatus: "NOT_VERIFIED",
      settlementStatus: "PENDING",
      depositId: null,
      depositOperationId: null,
      depositStatus: null,
      parserStatus: "PARSED",
      smsReceivedAt: "2026-10-03T07:59:00Z",
      parserVersion: "1",
      providerConfigurationVersion: 1,
      assignmentVersion: 1,
      matchingProcessingStatus: "COMPLETED",
      duplicateDeliveryCount: 0,
      conflictingDeliveryCount: 0,
    };
    vi.mocked(managedReceivingAccount).mockResolvedValue(account);
    vi.mocked(paymentGatewayDevices).mockResolvedValue([device]);
    vi.mocked(paymentGatewayEvents).mockResolvedValue({
      content: [event], page: 0, size: 25, totalElements: 1, totalPages: 1, first: true, last: true,
    });
    vi.mocked(updateReceivingAccount).mockResolvedValue({ ...account, internalDescription: "Updated" });
    renderPage("/payment-gateways/receiving-accounts/31", <ReceivingAccountDetailsPage />);
    const user = userEvent.setup();

    expect(await screen.findByText("QA Gateway")).toBeInTheDocument();
    expect(await screen.findByText("****1234")).toBeInTheDocument();
    expect(screen.getByText("Initial setup")).toBeInTheDocument();
    await user.click(screen.getByRole("checkbox", { name: "Enable player deposits" }));
    await user.click(screen.getByRole("combobox", { name: "Audit reason" }));
    await user.click(screen.getByRole("option", { name: "Operational change" }));
    await user.click(screen.getByRole("button", { name: "Save changes" }));

    await waitFor(() => expect(updateReceivingAccount).toHaveBeenCalledWith(31, expect.objectContaining({
      expectedConfigurationVersion: 4,
      playerDepositsEnabled: false,
      reason: "Operational change",
    })));
    expect(paymentGatewayEvents).toHaveBeenCalledWith(expect.objectContaining({
      receivingAccountId: 31,
      page: 0,
      size: 25,
    }));
  });
});
