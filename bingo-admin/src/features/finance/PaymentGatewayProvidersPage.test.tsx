import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import i18n from "../../i18n";
import { PaymentGatewayProvidersPage } from "./PaymentGatewayProvidersPage";

const { providersMock, providerMock } = vi.hoisted(() => ({
  providersMock: vi.fn(),
  providerMock: vi.fn(),
}));

vi.mock("../../api/admin", () => ({
  paymentGatewayProviders: providersMock,
  paymentGatewayProvider: providerMock,
}));

const providers = [
  {
    providerCode: "TELEBIRR",
    displayName: "Telebirr",
    description: "Integrated provider",
    integrationStatus: "READY",
    administrativelyEnabled: true,
    currency: "ETB",
    supportedCurrencies: ["ETB"],
    supportedIntegrationMethods: ["SMS_GATEWAY"],
    gatewayEnrollmentSupported: true,
    eventIngestionSupported: true,
    playerDepositSupported: true,
    smsParsingSupported: true,
    paymentMatchingSupported: true,
    trustedVerificationSupported: false,
    automaticApprovalEligible: false,
    reconciliationSupported: true,
    depositsAvailable: true,
    withdrawalsAvailable: false,
    verificationAvailability: "MANUAL_REVIEW_ONLY",
    operationalHealth: "NO_DEVICES",
    settingsEnabled: true,
    eligibleReceivingAccountCount: 1,
    registeredDeviceCount: 0,
    selectableForGatewayEnrollment: true,
    configurationVersion: 3,
    updatedByUserId: null,
    createdAt: "2026-04-15T00:00:00Z",
    updatedAt: "2026-04-15T00:00:00Z",
  },
  ...[
    ["CBE_BIRR", "CBE Birr"],
    ["M_PESA", "M-PESA"],
  ].map(([providerCode, displayName]) => ({
    providerCode,
    displayName,
    description: "Registered, not integrated",
    integrationStatus: "NOT_INTEGRATED",
    administrativelyEnabled: false,
    currency: "",
    supportedCurrencies: [],
    supportedIntegrationMethods: [],
    gatewayEnrollmentSupported: false,
    eventIngestionSupported: false,
    playerDepositSupported: false,
    smsParsingSupported: false,
    paymentMatchingSupported: false,
    trustedVerificationSupported: false,
    automaticApprovalEligible: false,
    reconciliationSupported: false,
    depositsAvailable: false,
    withdrawalsAvailable: false,
    verificationAvailability: "UNAVAILABLE",
    operationalHealth: "NOT_INTEGRATED",
    settingsEnabled: false,
    eligibleReceivingAccountCount: 0,
    registeredDeviceCount: 0,
    selectableForGatewayEnrollment: false,
    configurationVersion: 1,
    updatedByUserId: null,
    createdAt: "2026-04-15T00:00:00Z",
    updatedAt: "2026-04-15T00:00:00Z",
  })),
];

function renderPage(path = "/payment-gateways/providers") {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="/payment-gateways/providers" element={<PaymentGatewayProvidersPage />} />
          <Route path="/payment-gateways/providers/:providerCode" element={<PaymentGatewayProvidersPage />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe("PaymentGatewayProvidersPage", () => {
  afterEach(cleanup);

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    providersMock.mockReset().mockResolvedValue(providers);
    providerMock.mockReset().mockImplementation(async (code: string) =>
      providers.find((item) => item.providerCode === code));
  });

  it("lists registered providers and labels unintegrated providers as disabled", async () => {
    renderPage();

    expect(await screen.findByText("Telebirr")).toBeTruthy();
    expect(screen.getByText("CBE Birr")).toBeTruthy();
    expect(screen.getByText("M-PESA")).toBeTruthy();
    const cbeRow = screen.getByText("CBE Birr").closest("tr");
    expect(cbeRow).not.toBeNull();
    expect(within(cbeRow!).getByText("NOT_INTEGRATED")).toBeTruthy();
    expect(within(cbeRow!).getByText("Disabled")).toBeTruthy();
    expect(within(cbeRow!).getByText("None configured")).toBeTruthy();
  });

  it("shows unintegrated provider details without operational actions", async () => {
    const user = userEvent.setup();
    renderPage("/payment-gateways/providers/CBE_BIRR");

    expect(await screen.findByRole("heading", { name: "CBE Birr" })).toBeTruthy();
    expect(screen.getByText(/registered for visibility only/i)).toBeTruthy();
    expect(screen.getByText(/Verification availability\s*:\s*UNAVAILABLE/)).toBeTruthy();
    expect(screen.queryByRole("link", { name: /manage.*gateway settings/i })).toBeNull();
    await user.click(screen.getByRole("link", { name: "Back to payment providers" }));
    expect(await screen.findByRole("heading", { name: "Payment Providers" })).toBeTruthy();
  });
});
