import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { PaymentGatewayManagementPage } from "./PaymentGatewayManagementPage";
import i18n from "../../i18n";

const { eventsMock, devicesMock, overviewMock, dailyReportMock, runDailyReportMock, providerSettingsMock, providerSettingsUpdateMock, providersMock, depositControlMock, healthSettingsMock, healthSettingsUpdateMock, operationalAlertsMock, scheduledProcessesMock } = vi.hoisted(() => ({
  eventsMock: vi.fn(),
  devicesMock: vi.fn(),
  overviewMock: vi.fn(),
  dailyReportMock: vi.fn(),
  runDailyReportMock: vi.fn(),
  providerSettingsMock: vi.fn(),
  providerSettingsUpdateMock: vi.fn(),
  providersMock: vi.fn(),
  depositControlMock: vi.fn(),
  healthSettingsMock: vi.fn(),
  healthSettingsUpdateMock: vi.fn(),
  operationalAlertsMock: vi.fn(),
  scheduledProcessesMock: vi.fn(),
}));

const sessionState = vi.hoisted(() => ({
  user: {
    effectivePermissions: [
      "GATEWAY_PAYMENT_VIEW",
      "GATEWAY_PROVIDER_VIEW",
      "GATEWAY_PROVIDER_MANAGE",
      "GATEWAY_DEVICE_VIEW",
      "GATEWAY_DEVICE_ENROLL",
      "GATEWAY_DEVICE_MANAGE",
      "GATEWAY_EXCEPTION_REVIEW",
      "GATEWAY_RECONCILIATION_VIEW",
      "GATEWAY_RECONCILIATION_MANAGE",
      "GATEWAY_RECEIVING_ACCOUNT_VIEW",
      "FINANCE_DEPOSIT_VIEW",
      "FINANCE_DEPOSIT_POLICY_MANAGE",
      "ADMIN_SCHEDULER_MANAGE",
    ],
  },
}));

vi.mock("../../api/admin", () => ({
  createPaymentGatewayInvitation: vi.fn(),
  depositAutomationControl: depositControlMock,
  depositReceivingAccounts: vi.fn(),
  deposits: vi.fn(),
  paymentGatewayDeviceAudit: vi.fn(),
  paymentGatewayDevices: devicesMock,
  paymentGatewayEvents: eventsMock,
  paymentGatewayExceptions: vi.fn(),
  paymentGatewayOperationalAlerts: operationalAlertsMock,
  paymentGatewayOverview: overviewMock,
  paymentGatewayDailyReconciliation: dailyReportMock,
  runPaymentGatewayDailyReconciliation: runDailyReportMock,
  paymentGatewayProviderSettings: providerSettingsMock,
  paymentGatewayProviders: providersMock,
  paymentGatewayHealthSettings: healthSettingsMock,
  scheduledProcesses: scheduledProcessesMock,
  updatePaymentGatewayHealthSettings: healthSettingsUpdateMock,
  resolvePaymentGatewayException: vi.fn(),
  retryPaymentGatewayMatching: vi.fn(),
  updateDepositAutomationControl: vi.fn(),
  updatePaymentGatewayDevice: vi.fn(),
  updatePaymentGatewayAssignment: vi.fn(),
  updatePaymentGatewayProviderSettings: providerSettingsUpdateMock,
}));

vi.mock("../../api/session", () => ({
  hasPermission: (user: { effectivePermissions?: string[] } | null | undefined, permission: string) =>
    user?.effectivePermissions?.includes(permission) === true,
  useSession: () => sessionState,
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
    devicesMock.mockReset().mockResolvedValue([]);
    overviewMock.mockReset().mockResolvedValue({});
    dailyReportMock.mockReset().mockResolvedValue({
      reportId: 12,
      businessDate: "2026-04-15",
      businessTimezone: "Africa/Addis_Ababa",
      periodStartUtc: "2026-04-14T21:00:00Z",
      periodEndUtc: "2026-04-15T21:00:00Z",
      status: "DISCREPANCIES",
      providerEvidenceCount: 4,
      gatewayEventCount: 4,
      matchedDepositCount: 3,
      verifiedDepositCount: 2,
      walletCreditCount: 2,
      ledgerEntryCount: 2,
      openExceptionCount: 1,
      providerAmount: 100,
      gatewayAmount: 100,
      verifiedAmount: 75,
      walletCreditAmount: 75,
      ledgerAmount: 75,
      generatedAt: "2026-04-16T04:00:00Z",
      categories: [],
      findings: [{ code: "MISSING_PROVIDER_COVERAGE", recordCount: 1, amount: 25 }],
    });
    runDailyReportMock.mockReset().mockResolvedValue(undefined);
    operationalAlertsMock.mockReset().mockResolvedValue([]);
    scheduledProcessesMock.mockReset().mockResolvedValue({ processes: [{
      id: "payment-gateway-daily-reconciliation", enabled: true, adminControllable: false,
      status: "WAITING", intervalMillis: 86400000, nextExpectedAt: null, startedAt: null,
      completedAt: null, lastSucceededAt: "2026-04-15T12:30:00Z", lastFailedAt: null,
      lastFailure: null, durationMillis: null, recordsProcessed: 0, backlog: 0,
      consecutiveFailures: 0, updatedByUserId: null, configurationUpdatedAt: null,
      configurationReason: null, automaticClaimSweep: null,
    }] });
    providerSettingsMock.mockReset().mockResolvedValue({
      providerName: "TELEBIRR",
      enabled: true,
      authorizedSmsSenderIdentifiers: ["127"],
      currency: "ETB",
      providerTimezone: "Africa/Addis_Ababa",
      supportedParserVersion: "telebirr-incoming-template-v3",
      configurationVersion: 1,
      supportedParserVersions: ["telebirr-incoming-template-v1", "telebirr-incoming-template-v2", "telebirr-incoming-template-v3"],
      deprecatedParserVersions: ["telebirr-incoming-template-v1", "telebirr-incoming-template-v2"],
      supportedVerificationModes: ["MANUAL", "SMS_ASSISTED"],
      automaticVerifiedAvailable: false,
      updatedByUserId: null,
      updatedAt: "2026-04-15T12:30:00Z",
    });
    providersMock.mockReset().mockResolvedValue([{
      providerCode: "TELEBIRR",
      displayName: "Telebirr",
      currency: "ETB",
      gatewayEnrollmentSupported: true,
      eventIngestionSupported: true,
      playerDepositSupported: true,
      settingsEnabled: true,
      eligibleReceivingAccountCount: 1,
      selectableForGatewayEnrollment: true,
    }]);
    providerSettingsUpdateMock.mockReset().mockResolvedValue({});
    healthSettingsMock.mockReset().mockResolvedValue({ staleAfterMinutes: 45, offlineAfterMinutes: 120,
      extendedOfflineAfterMinutes: 360, uploadStalledAfterMinutes: 120, configurationVersion: 1,
      updatedByUserId: null, updatedAt: "2026-04-15T12:30:00Z", automaticMatchingEnabled: true,
      matchingRetryBaseSeconds: 5, matchingMaxAttempts: 8, processingBacklogThreshold: 50,
      processingBacklogAgeSeconds: 300, queuedEventAlertThreshold: 100, heartbeatIntervalMinutes: 15 });
    healthSettingsUpdateMock.mockReset().mockResolvedValue({});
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

  it("applies the device filter from a details-page payment link", async () => {
    renderPage("/payment-gateways/payments?deviceIdentifier=gateway%2Fqa-01");

    await screen.findByText("No payment events match these filters.");
    expect(eventsMock).toHaveBeenLastCalledWith(expect.objectContaining({
      deviceIdentifier: "gateway/qa-01",
    }));
    expect(screen.getByText("Showing payment events for device gateway/qa-01.")).toBeInTheDocument();
  });

  it("filters payment activity by receiving account from a details-page link", async () => {
    const user = userEvent.setup();
    renderPage("/payment-gateways/payments?receivingAccountId=31");

    await screen.findByText("No payment events match these filters.");
    expect(eventsMock).toHaveBeenLastCalledWith(expect.objectContaining({
      receivingAccountId: 31,
    }));
    expect(screen.getByText("Receiving account #31")).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Clear" }));
    await waitFor(() => {
      expect(eventsMock).toHaveBeenLastCalledWith(expect.objectContaining({
        receivingAccountId: undefined,
      }));
    });
  });

  it("applies processing and duplicate-delivery drill-down filters", async () => {
    renderPage("/payment-gateways/payments?processingState=OVERDUE&duplicateOnly=true&conflictingOnly=true");

    await screen.findByText("No payment events match these filters.");
    expect(eventsMock).toHaveBeenLastCalledWith(expect.objectContaining({
      processingState: "OVERDUE",
      duplicateOnly: true,
      conflictingOnly: true,
    }));
    expect(screen.getByRole("checkbox", { name: "Equivalent duplicate deliveries" })).toBeChecked();
    expect(screen.getByRole("checkbox", { name: "Conflicting deliveries" })).toBeChecked();
  });

  it("opens the operational-alert drill-down and links alerts to their devices", async () => {
    operationalAlertsMock.mockResolvedValue([{
      id: 8,
      alertType: "EXTENDED_OFFLINE",
      deviceIdentifier: "gateway-qa-8",
      status: "OPEN",
      firstSeenAt: "2026-04-15T12:00:00Z",
      lastSeenAt: "2026-04-15T12:30:00Z",
      occurrenceCount: 3,
      resolvedAt: null,
    }]);
    renderPage("/payment-gateways/exceptions?view=alerts");

    expect(await screen.findByRole("heading", { level: 1, name: "Gateway Operational Alerts" })).toBeInTheDocument();
    expect(await screen.findByText("EXTENDED_OFFLINE")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "gateway-qa-8" }))
      .toHaveAttribute("href", "/payment-gateways/devices/gateway-qa-8");
  });

  it("renders daily financial reconciliation findings without treating them as approval", async () => {
    const user = userEvent.setup();
    renderPage("/payment-gateways/reconciliation?view=daily-report");

    expect(await screen.findByText("Financial discrepancies were detected. This report does not authorize or change a deposit credit.")).toBeInTheDocument();
    expect(screen.getByText("MISSING_PROVIDER_COVERAGE")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Run daily reconciliation" }));
    await waitFor(() => expect(runDailyReportMock).toHaveBeenCalledWith(undefined));
  });

  it("shows a drill-down metric for deposits awaiting processing", async () => {
    overviewMock.mockResolvedValue({
      processingDeposits: 3,
      generatedAt: "2026-04-15T12:30:00Z",
      healthIndicators: [],
      openOperationalAlerts: [],
    });
    renderPage("/payment-gateways/overview");

    expect(await screen.findByText("Processing deposits")).toBeInTheDocument();
    expect(screen.getByText("3")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Processing deposits/ }))
      .toHaveAttribute("href", "/deposits?status=PENDING");
  });

  it("renders a contextual heading for every existing gateway route without horizontal tabs", () => {
    const routes = [
      ["/payment-gateways/overview", "Overview"],
      ["/payment-gateways/devices", "Gateway Devices"],
      ["/payment-gateways/payments", "Received Payments"],
      ["/payment-gateways/unmatched", "Unmatched Payments"],
      ["/payment-gateways/exceptions", "Verification Exceptions"],
      ["/payment-gateways/reconciliation", "Reconciliation"],
      ["/payment-gateways/settings", "Settings"],
    ] as const;

    for (const [path, title] of routes) {
      const { unmount } = renderPage(path);
      expect(screen.getByRole("heading", { level: 1, name: title })).toBeInTheDocument();
      expect(screen.queryByRole("tab")).not.toBeInTheDocument();
      unmount();
    }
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
    await user.click(screen.getByRole("button", { name: "Confirm" }));

    await waitFor(() => {
      expect(providerSettingsUpdateMock).toHaveBeenCalledWith({
        enabled: true,
        authorizedSmsSenderIdentifiers: ["127", "123"],
        currency: "ETB",
        providerTimezone: "Africa/Addis_Ababa",
        supportedParserVersion: "telebirr-incoming-template-v3",
        reason: "Owner confirmed secondary shortcode",
      expectedConfigurationVersion: 1,
      });
    });
  });

  it("shows parser compatibility and keeps timezone aligned with the Flutter parser", async () => {
    renderPage("/payment-gateways/settings");

    await screen.findByText(/Compatible gateway parsers/);
    expect(screen.getByLabelText("Provider timezone")).toBeDisabled();
    expect(screen.getByText(/Deprecated parsers remain accepted for queued event recovery/)).toBeInTheDocument();
  });

  it("keeps the fallback parser selectable for a staged device rollout", async () => {
    const user = userEvent.setup();
    renderPage("/payment-gateways/settings");

    await screen.findByText(/Compatible gateway parsers/);
    await user.click(screen.getByLabelText("Default parser for devices without a reported parser version"));
    await user.click(screen.getByRole("option", { name: "telebirr-incoming-template-v2" }));
    await user.type(screen.getByLabelText("Configuration change reason (required)"), "Keep old devices compatible");
    await user.click(screen.getByRole("button", { name: "Save provider settings" }));
    await user.click(screen.getByRole("button", { name: "Confirm" }));

    await waitFor(() => expect(providerSettingsUpdateMock).toHaveBeenCalledWith(expect.objectContaining({
      supportedParserVersion: "telebirr-incoming-template-v2",
    })));
  });

  it("shows effective matching settings and confirms runtime policy changes", async () => {
    const user = userEvent.setup();
    renderPage("/payment-gateways/settings");

    expect(await screen.findByText(/AUTOMATIC_VERIFIED/)).toBeInTheDocument();
    const matching = screen.getByLabelText("Enable automatic deposit matching (no automatic wallet credit)");
    await user.click(matching);
    await user.type(screen.getByLabelText("Health policy change reason (required)"), "Pause matching during review");
    await user.click(screen.getByRole("button", { name: "Save health policy" }));
    await user.click(screen.getByRole("button", { name: "Confirm" }));
    await waitFor(() => expect(healthSettingsUpdateMock).toHaveBeenCalledWith(expect.objectContaining({
      automaticMatchingEnabled: false,
      expectedConfigurationVersion: 1,
      matchingRetryBaseSeconds: 5,
      matchingMaxAttempts: 8,
      processingBacklogThreshold: 50,
      processingBacklogAgeSeconds: 300,
      queuedEventAlertThreshold: 100,
      reason: "Pause matching during review",
    })));
  });

  it("shows sanitized unsupported reversal alerts in exception review", async () => {
    operationalAlertsMock.mockResolvedValue([{
      id: 9,
      alertType: "UNSUPPORTED_REVERSAL_MESSAGES",
      deviceIdentifier: "gateway-qa-01",
      status: "OPEN",
      firstSeenAt: "2026-12-21T12:00:00Z",
      lastSeenAt: "2026-12-21T12:00:00Z",
      occurrenceCount: 2,
      resolvedAt: null,
    }]);
    renderPage("/payment-gateways/exceptions");

    expect(await screen.findByText(/Unsupported suspected reversal SMS detected/)).toBeInTheDocument();
    expect(screen.getByText(/gateway-qa-01/)).toBeInTheDocument();
  });
});
