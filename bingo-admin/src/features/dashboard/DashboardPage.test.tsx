import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { PropsWithChildren } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { dashboardMetrics, dashboardGameOperations, dashboardFinancialOverview, dashboardAnalytics, dashboardFinancialTrends, dashboardSystemHealth, paymentGatewayOverview } from "../../api/admin";
import { clearSession, writeSession } from "../../api/session";
import i18n from "../../i18n";
import { formatDeviceDateTime } from "../../utils/ethiopianDateTime";
import { MemoryRouter } from "react-router-dom";
import { DashboardPage } from "./DashboardPage";

vi.mock("../../api/admin", () => ({
  dashboardMetrics: vi.fn(),
  dashboardGameOperations: vi.fn(),
  dashboardFinancialOverview: vi.fn(),
  dashboardSystemHealth: vi.fn(),
  paymentGatewayOverview: vi.fn(),
  dashboardAnalytics: vi.fn(),
  dashboardFinancialTrends: vi.fn(),
}));

const dashboardMetricsMock = vi.mocked(dashboardMetrics);
const operationsMock = vi.mocked(dashboardGameOperations);
const financeMock = vi.mocked(dashboardFinancialOverview);
const systemHealthMock = vi.mocked(dashboardSystemHealth);
const paymentGatewayMock = vi.mocked(paymentGatewayOverview);
const analyticsMock = vi.mocked(dashboardAnalytics);
const financeTrendsMock = vi.mocked(dashboardFinancialTrends);

function analyticsResponse(days: 7 | 30 | 90 = 7) {
  const daily = Array.from({ length: days }, (_, index) => ({
    date: new Date(Date.UTC(2026, 11, 16 - days + index + 1)).toISOString().slice(0, 10),
    newRegistrations: index, participatingPlayers: index + 2,
    sessionsCompleted: index % 2, ticketsSold: index * 3,
  }));
  return { generatedAt: new Date().toISOString(), businessTimezone: "Africa/Addis_Ababa", days,
    totalRegisteredPlayers: 120, activePlayerAccounts: 100, suspendedPlayerAccounts: 3,
    newRegistrationsToday: 6, participatingPlayersToday: 8, daily,
  } satisfies Awaited<ReturnType<typeof dashboardAnalytics>>;
}

function financialTrendsResponse(days: 7 | 30 | 90 = 7) {
  return { generatedAt: new Date().toISOString(), businessTimezone: "Africa/Addis_Ababa", currency: "ETB", days,
    daily: analyticsResponse(days).daily.map((day) => ({ date: day.date, verifiedDeposits: "100.00",
      completedWithdrawals: "25.00", ticketSales: "50.00", prizesPaid: "10.00" })),
  } satisfies Awaited<ReturnType<typeof dashboardFinancialTrends>>;
}

function financeResponse(overrides: Partial<Awaited<ReturnType<typeof dashboardFinancialOverview>>> = {}) {
  return {
    generatedAt: new Date().toISOString(), businessTimezone: "Africa/Addis_Ababa", currency: "ETB",
    verifiedDepositsToday: { count: 2, amount: "100.00" },
    completedWithdrawalsToday: { count: 1, amount: "25.00" },
    ticketSalesToday: { count: 10, amount: "100.00" },
    prizesPaidToday: { count: 1, amount: "30.00" },
    refundsToday: { count: 1, amount: "10.00" },
    pendingWithdrawals: { count: 3, amount: "75.00" },
    playerWalletBalance: "1234.50", transferableWalletBalance: "1200.00",
    promotionalWalletBalance: "34.50", grossGamingRevenue: "60.00",
    grossGamingRevenueBasis: "NET_TICKET_SALES_LESS_ACCRUED_PRIZE_EXPENSE",
    ...overrides,
  } satisfies Awaited<ReturnType<typeof dashboardFinancialOverview>>;
}

function systemHealthResponse(overrides: Partial<Awaited<ReturnType<typeof dashboardSystemHealth>>> = {}) {
  return {
    generatedAt: new Date().toISOString(),
    indicators: [
      { id: "BACKEND_API", category: "HEALTHY", state: "UP", count: null, lastObservedAt: new Date().toISOString(), href: null },
      { id: "DATABASE", category: "HEALTHY", state: "UP", count: null, lastObservedAt: new Date().toISOString(), href: null },
      { id: "GAME_DRAW_SCHEDULER", category: "UNKNOWN", state: "WAITING_FOR_FIRST_RUN", count: null, lastObservedAt: null, href: "/sessions" },
      { id: "OVERDUE_SESSIONS", category: "HEALTHY", state: null, count: 0, lastObservedAt: new Date().toISOString(), href: "/sessions?status=OPEN" },
      { id: "STALLED_LIVE_SESSIONS", category: "HEALTHY", state: null, count: 0, lastObservedAt: new Date().toISOString(), href: "/sessions" },
      { id: "FAILED_SCHEDULED_OPERATIONS", category: "HEALTHY", state: null, count: 0, lastObservedAt: new Date().toISOString(), href: "/reports/scheduled" },
      { id: "OVERDUE_WIN_CLAIMS", category: "WARNING", state: null, count: 2, lastObservedAt: new Date().toISOString(), href: "/claims" },
      { id: "DELAYED_PRIZE_SETTLEMENTS", category: "HEALTHY", state: null, count: 0, lastObservedAt: new Date().toISOString(), href: "/reports?report=prize-credit-activity" },
      { id: "FINANCIAL_RECONCILIATION", category: "CRITICAL", state: null, count: 1, lastObservedAt: new Date().toISOString(), href: "/finance/ledger?tab=journal-integrity&currency=ALL" },
      { id: "WALLET_LEDGER_RECONCILIATION", category: "WARNING", state: null, count: 2, lastObservedAt: new Date().toISOString(), href: "/finance/ledger?tab=wallet-reconciliation&currency=ALL" },
      { id: "SOURCE_JOURNAL_COMPLETENESS", category: "UNKNOWN", state: "CHECK_ON_DEMAND", count: null, lastObservedAt: null, href: "/finance/ledger?source-check=run" },
      { id: "SCHEDULED_PROCESS_FAILURES", category: "HEALTHY", state: "HEALTHY", count: 0, lastObservedAt: new Date().toISOString(), href: "/scheduled-processes" },
      { id: "NOTIFICATION_BACKLOG", category: "WARNING", state: "QUEUED", count: 3, lastObservedAt: new Date().toISOString(), href: "/notifications" },
      { id: "FAILED_NOTIFICATIONS", category: "HEALTHY", state: "NONE", count: 0, lastObservedAt: new Date().toISOString(), href: "/notifications" },
    ],
    ...overrides,
  } satisfies Awaited<ReturnType<typeof dashboardSystemHealth>>;
}

function operationsResponse(overrides: Partial<Awaited<ReturnType<typeof dashboardGameOperations>>> = {}) {
  return {
    generatedAt: new Date().toISOString(), businessTimezone: "Africa/Addis_Ababa",
    activeSessions: 2, upcomingSessions: 3, sessionsAwaitingSettlement: 1, sessionsWithOpenTicketSales: 1,
    sessionsCompletedToday: 4, sessionsCancelledToday: 1, ticketsSoldToday: 45,
    liveSessions: [], upcomingSessionList: [], ...overrides,
  } satisfies Awaited<ReturnType<typeof dashboardGameOperations>>;
}

function paymentGatewayResponse(overrides: Partial<Awaited<ReturnType<typeof paymentGatewayOverview>>> = {}) {
  return {
    generatedAt: new Date().toISOString(),
    businessTimezone: "Africa/Addis_Ababa",
    registeredDevices: 3,
    activeDevices: 2,
    pendingDevices: 1,
    onlineDevices: 1,
    offlineDevices: 1,
    staleDevices: 0,
    suspendedDevices: 0,
    revokedDevices: 0,
    paymentsReceivedToday: 7,
    paymentsMatchedToday: 3,
    paymentsVerifiedToday: 2,
    automaticallyApprovedAndPostedDepositsToday: 1,
    matchedPayments: 10,
    verifiedPayments: 8,
    automaticallyApprovedDeposits: 5,
    pendingVerification: 2,
    processingDeposits: 3,
    unmatchedPayments: 4,
    duplicatePaymentDeliveries: 0,
    conflictingPaymentDeliveries: 0,
    verificationExceptions: 1,
    processingBacklog: 3,
    scheduledProcessingRetries: 1,
    dueProcessingBacklog: 2,
    overdueProcessingBacklog: 1,
    failedProcessingEvents: 1,
    parserFailuresLastHour: 0,
    smsPermissionUnavailableDevices: 0,
    smsPermissionUnknownDevices: 1,
    deliveryStalledDevices: 0,
    lastDeviceHeartbeatAt: new Date().toISOString(),
    lastSuccessfulEventDeliveryAt: null,
    lastAcceptedPaymentEventReceivedAt: new Date().toISOString(),
    overallStatus: "CRITICAL",
    overallState: "OFFLINE",
    healthIndicators: [
      { id: "PAYMENT_GATEWAY_CONNECTIVITY", category: "CRITICAL", state: "OFFLINE", count: 1,
        lastObservedAt: new Date().toISOString(), href: "/payment-gateways/devices?healthStatus=OFFLINE" },
      { id: "PAYMENT_GATEWAY_VERIFICATION", category: "UNKNOWN", state: "NO_SERVICE_TELEMETRY", count: null,
        lastObservedAt: null, href: "/payment-gateways/exceptions" },
    ],
    openOperationalAlerts: [
      { alertType: "HEARTBEAT_MISSING", count: 1, firstSeenAt: new Date().toISOString(), lastSeenAt: new Date().toISOString() },
    ],
    ...overrides,
  } satisfies Awaited<ReturnType<typeof paymentGatewayOverview>>;
}

function metricsResponse(overrides: Partial<Awaited<ReturnType<typeof dashboardMetrics>>> = {}) {
  return {
    generatedAt: new Date().toISOString(),
    businessTimezone: "Africa/Addis_Ababa",
    activePlayers: 18,
    openDepositReviews: 2,
    pendingDepositReviews: 2,
    depositsAwaitingConfirmation: 1,
    openWinClaims: 1,
    activeSessions: 2,
    playerWalletBalanceTotal: "1234.50",
    pendingWithdrawals: 5,
    withdrawalsAwaitingConfirmation: 2,
    supportTicketsNeedingResponse: 2,
    ...overrides,
  } satisfies Awaited<ReturnType<typeof dashboardMetrics>>;
}

function createWrapper({ children }: PropsWithChildren) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return (
    <QueryClientProvider client={queryClient}>
      <MemoryRouter>{children}</MemoryRouter>
    </QueryClientProvider>
  );
}

describe("DashboardPage", () => {
  afterEach(() => {
    cleanup();
    clearSession();
  });

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    writeSession({
      accessToken: "admin-token",
      tokenType: "Bearer",
      user: {
        id: 1,
        displayName: "Admin",
        phoneNumber: "251911000001",
        roles: [],
        identityType: "STAFF",
        effectivePermissions: [
          "DASHBOARD_VIEW",
          "DASHBOARD_SYSTEM_HEALTH_VIEW",
          "FINANCE_LEDGER_VIEW",
          "FINANCE_DEPOSIT_VIEW",
          "FINANCE_WITHDRAWAL_VIEW",
          "GAME_CLAIM_REVIEW",
          "SUPPORT_TICKET_VIEW",
          "GATEWAY_PAYMENT_VIEW",
          "GATEWAY_DEVICE_VIEW",
          "GATEWAY_DEVICE_ENROLL",
          "GATEWAY_EXCEPTION_REVIEW",
          "GATEWAY_RECONCILIATION_VIEW",
          "GAME_SESSION_CREATE",
          "GAME_SESSION_VIEW",
        ],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });
    dashboardMetricsMock.mockReset().mockResolvedValue(metricsResponse());
    operationsMock.mockReset().mockResolvedValue(operationsResponse());
    financeMock.mockReset().mockResolvedValue(financeResponse());
    systemHealthMock.mockReset().mockResolvedValue(systemHealthResponse());
    paymentGatewayMock.mockReset().mockResolvedValue(paymentGatewayResponse());
    analyticsMock.mockReset().mockImplementation(async (days) => analyticsResponse(days));
    financeTrendsMock.mockReset().mockImplementation(async (days) => financialTrendsResponse(days));
  });

  it("groups operational metrics and links review queues to their destinations", async () => {
    render(<DashboardPage />, { wrapper: createWrapper });

    expect(await screen.findByRole("heading", { name: "Needs attention" })).toBeInTheDocument();
    expect(screen.queryByText("A clear view of today’s operations.")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Pending deposit reviews/ })).toHaveAttribute(
      "href",
      "/deposits?status=PENDING",
    );
    expect(screen.getByRole("link", { name: /Deposits awaiting confirmation/ })).toHaveAttribute(
      "href",
      "/deposits?status=COMPLETION_PENDING",
    );
    expect(screen.getByRole("link", { name: /Active sessions/ })).toHaveAttribute(
      "href",
      "/sessions",
    );
    expect(screen.getByRole("link", { name: /Open win claims/ })).toHaveAttribute(
      "href",
      "/claims?status=PENDING_REVIEW",
    );
    expect(screen.getByRole("link", { name: /Support tickets needing response/ })).toHaveAttribute(
      "href",
      "/support/tickets?status=OPEN",
    );
    expect(screen.getByRole("link", { name: /Pending withdrawals/ })).toHaveAttribute(
      "href",
      "/wallet/withdrawals?status=PENDING",
    );
    expect(screen.getByRole("link", { name: /Withdrawals awaiting confirmation/ })).toHaveAttribute(
      "href",
      "/wallet/withdrawals?status=COMPLETION_PENDING",
    );
    expect(screen.getByRole("link", { name: /Pending withdrawals/ })).toHaveTextContent("5");
    expect(
      screen.getByRole("link", { name: /Support tickets needing response/ }),
    ).toHaveTextContent("2");
    expect(screen.getByText("ETB 1,234.50")).toBeInTheDocument();
    const operationsOverview = screen.getByRole("region", { name: "Operations overview" });
    expect(within(operationsOverview).getAllByRole("link")).toHaveLength(3);
    expect(within(operationsOverview).getByRole("link", { name: /Active players/ }))
      .toHaveAttribute("href", "/players?status=ACTIVE");
    expect(within(operationsOverview).getByRole("link", { name: /Player wallet total/ }))
      .toHaveAttribute("href", "/finance/ledger");
    expect(screen.getByRole("region", { name: "Financial overview" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Gaming result today/ })).toHaveTextContent("ETB 60.00");
    expect(screen.getByRole("link", { name: /Sessions awaiting settlement/ }))
      .toHaveAttribute("href", "/sessions?status=CLOSED");
    expect(screen.getByText("Business timezone: Africa/Addis_Ababa")).toBeInTheDocument();
    const systemHealth = await screen.findByRole("region", { name: "System health and operational alerts" });
    expect(within(systemHealth).getByRole("link", { name: /Overdue win claims: Warning/ }))
      .toHaveAttribute("href", "/claims");
    expect(within(systemHealth).getByRole("link", { name: /Unbalanced or line-less journals: Critical/ }))
      .toHaveTextContent("1");
    expect(within(systemHealth).getByRole("link", { name: /Wallet-to-ledger discrepancies: Warning/ }))
      .toHaveAttribute("href", "/finance/ledger?tab=wallet-reconciliation&currency=ALL");
    expect(within(systemHealth).getByRole("link", { name: /Historical journal source completeness: Unknown/ }))
      .toHaveAttribute("href", "/finance/ledger?source-check=run");
    expect(within(systemHealth).getByRole("link", { name: /Failed notifications: Healthy/ }))
      .toHaveAttribute("href", "/notifications");
    expect(within(systemHealth).getByText("Waiting for first execution")).toBeInTheDocument();
    expect(within(systemHealth).getByRole("link", { name: /Payment gateway connectivity: Critical/ }))
      .toHaveAttribute("href", "/payment-gateways/devices?healthStatus=OFFLINE");
    expect(within(systemHealth).getByRole("link", { name: /Payment verification service: Unknown/ }))
      .toHaveTextContent("No service telemetry");
    const gatewaySummary = await screen.findByRole("region", { name: "Payment gateways" });
    expect(within(gatewaySummary).getByRole("link", { name: "View payment gateways" }))
      .toHaveAttribute("href", "/payment-gateways/overview");
    expect(within(gatewaySummary).getByRole("link", { name: /Payments received today: 7/ }))
      .toHaveAttribute("href", "/payment-gateways/payments");
    expect(within(gatewaySummary).getByRole("link", { name: /Automatically approved and posted deposits today: 1/ }))
      .toHaveAttribute("href", "/payment-gateways/payments");
    expect(within(gatewaySummary).getByText(/Last accepted payment event received/)).toBeInTheDocument();
    expect(within(gatewaySummary).queryByText(/Last successful gateway synchronization/)).not.toBeInTheDocument();
    const attention = screen.getByRole("region", { name: "Needs attention" });
    expect(within(attention).getByRole("link", { name: /Offline active gateway devices/ }))
      .toHaveAttribute("href", "/payment-gateways/devices?healthStatus=OFFLINE");
    expect(within(attention).getByRole("link", { name: /Open payment verification exceptions/ }))
      .toHaveAttribute("href", "/payment-gateways/exceptions");
    expect(screen.getByText("No active sessions right now.")).toBeInTheDocument();
    expect(within(operationsOverview).getByRole("link", { name: /Active sessions/ })).toHaveTextContent("2");
    expect(screen.getByRole("link", { name: /Tickets sold today/ })).toHaveTextContent("45");
    expect(screen.getByText("No upcoming sessions scheduled.")).toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Needs attention" }).querySelectorAll("a").length).toBeGreaterThan(6);
    expect(screen.queryByRole("heading", { name: "Recent activity" })).not.toBeInTheDocument();
    expect(await screen.findByRole("heading", { name: "Player overview" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Active player accounts/ })).toHaveTextContent("100");
    expect(screen.getByRole("link", { name: /Suspended player accounts/ })).toHaveTextContent("3");
    expect(screen.queryByRole("link", { name: /View audit logs/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("region", { name: "Recent trends" })).not.toBeInTheDocument();
  });

  it("shows loading and empty states without presenting missing list data as zero counts", async () => {
    let resolveOperations: (operations: Awaited<ReturnType<typeof dashboardGameOperations>>) => void = () => undefined;
    operationsMock.mockImplementation(
      () => new Promise((resolve) => {
        resolveOperations = resolve;
      }),
    );

    render(<DashboardPage />, { wrapper: createWrapper });

    expect(await screen.findByText("Loading game operations")).toBeInTheDocument();
    expect(screen.queryByText("Loading recent activity")).not.toBeInTheDocument();

    resolveOperations(operationsResponse());

    expect(await screen.findByText("No active sessions right now.")).toBeInTheDocument();
  });

  it("keeps zero queues neutral and unavailable values distinct from zero", async () => {
    dashboardMetricsMock.mockResolvedValue(metricsResponse({
      openDepositReviews: 0,
      pendingDepositReviews: 0,
      pendingWithdrawals: Number.NaN,
    }));
    render(<DashboardPage />, { wrapper: createWrapper });

    const deposits = await screen.findByRole("link", { name: /Pending deposit reviews/ });
    expect(deposits).toHaveTextContent("0");
    expect(screen.getByRole("link", { name: /Pending withdrawals/ })).toHaveTextContent("Unavailable");
  });

  it("does not expose financial queues or wallet balances to support users", async () => {
    writeSession({
      accessToken: "support-token",
      tokenType: "Bearer",
      user: {
        id: 2,
        displayName: "Support",
        phoneNumber: "251911000002",
        roles: [],
        identityType: "STAFF",
        effectivePermissions: [
          "DASHBOARD_VIEW",
          "GAME_SESSION_VIEW",
          "GAME_TICKET_VIEW",
          "PLAYER_VIEW",
          "SUPPORT_TICKET_VIEW",
          "REWARD_GRANT_VIEW",
        ],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });
    render(<DashboardPage />, { wrapper: createWrapper });

    expect(await screen.findByRole("region", { name: "Needs attention" })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Pending deposit reviews/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Pending withdrawals/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Player wallet total/ })).not.toBeInTheDocument();
  });

  it("shows live session details and links to the session", async () => {
    operationsMock.mockResolvedValue(operationsResponse({ liveSessions: [{
      id: 101, roomName: "Main room", sessionName: "Evening game",
      state: "DRAWING", scheduledStartAt: "2026-12-16T18:00:00Z", startedAt: "2026-12-16T18:00:00Z",
      ticketPrice: "10.00", currency: "ETB", sessionCapacity: 100,
      ticketCount: 24, drawCount: 8, ticketSalesStatus: "CLOSED",
    }] }));
    render(<DashboardPage />, { wrapper: createWrapper });

    expect(await screen.findByRole("link", { name: "Evening game" })).toHaveAttribute("href", "/sessions/101");
    expect(screen.getByText("Main room")).toBeInTheDocument();
    expect(screen.getByText("Tickets sold: 24")).toBeInTheDocument();
    expect(screen.getByText("Numbers drawn: 8")).toBeInTheDocument();
    expect(screen.getByText("Capacity: 100")).toBeInTheDocument();
    expect(screen.getAllByRole("link", { name: "View sessions" })[0]).toHaveAttribute("href", "/sessions");
  });

  it("shows upcoming lifecycle state, sales status and time remaining", async () => {
    operationsMock.mockResolvedValue(operationsResponse({ upcomingSessionList: [{
      id: 102, roomName: "Second room", sessionName: "Tomorrow game",
      state: "OPEN", scheduledStartAt: new Date(Date.now() + 3_600_000).toISOString(), startedAt: null,
      ticketPrice: "15.00", currency: "ETB", sessionCapacity: 40,
      ticketCount: 12, drawCount: 0, ticketSalesStatus: "OPEN",
    }] }));
    render(<DashboardPage />, { wrapper: createWrapper });

    expect(await screen.findByRole("link", { name: "Tomorrow game" })).toHaveAttribute("href", "/sessions/102");
    expect(screen.getByText("Ticket sales: Open")).toBeInTheDocument();
    expect(screen.getByText(/remaining/)).toBeInTheDocument();
    expect(screen.getByText("Tickets sold: 12")).toBeInTheDocument();
  });

  it("formats distant upcoming starts as days instead of oversized hour totals", async () => {
    operationsMock.mockResolvedValue(operationsResponse({ upcomingSessionList: [{
      id: 103, roomName: "Far room", sessionName: "Later game",
      state: "OPEN", scheduledStartAt: new Date(Date.now() + 100 * 24 * 60 * 60_000).toISOString(),
      startedAt: null, ticketPrice: "15.00", currency: "ETB", sessionCapacity: 40,
      ticketCount: 12, drawCount: 0, ticketSalesStatus: "OPEN",
    }] }));
    render(<DashboardPage />, { wrapper: createWrapper });

    expect(await screen.findByText(/\d+d \d+h remaining/)).toBeInTheDocument();
  });

  it("keeps game operation errors distinct from zero and supports retry", async () => {
    operationsMock.mockRejectedValueOnce(new Error("Service unavailable"))
      .mockResolvedValueOnce(operationsResponse());
    render(<DashboardPage />, { wrapper: createWrapper });

    expect(await screen.findByText(/Unable to load game operations/)).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Tickets sold today/ })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Retry" }));
    expect(await screen.findByRole("link", { name: /Tickets sold today/ })).toHaveTextContent("45");
  });

  it("labels stale game operation data", async () => {
    operationsMock.mockResolvedValue(operationsResponse({ generatedAt: "2020-01-01T00:00:00Z" }));
    render(<DashboardPage />, { wrapper: createWrapper });

    expect(await screen.findByRole("link", { name: /Tickets sold today/ })).toBeInTheDocument();
    expect(screen.getByText("Dashboard data may be out of date.")).toBeInTheDocument();
  });

  it("keeps completed, pending, promotional, and revenue amounts distinct", async () => {
    render(<DashboardPage />, { wrapper: createWrapper });

    const finance = await screen.findByRole("region", { name: "Financial overview" });
    expect(within(finance).getByRole("link", { name: /Verified deposits today/ })).toHaveTextContent("ETB 100.00");
    expect(within(finance).getByRole("link", { name: /Verified deposits today/ })).toHaveTextContent("Transactions: 2");
    expect(within(finance).getByRole("link", { name: /Completed withdrawals today/ }))
      .toHaveAttribute("href", "/wallet/withdrawals?status=COMPLETED");
    expect(within(finance).getByRole("link", { name: /Pending withdrawal amount/ })).toHaveTextContent("ETB 75.00");
    expect(within(finance).getByRole("link", { name: /Total player wallet balance/ })).toHaveTextContent("ETB 34.50 promotional balance");
    expect(within(finance).getByRole("link", { name: /Prizes paid today/ })).toHaveTextContent("excludes unpaid prizes");
  });

  it("shows financial failure without zero metrics and retries", async () => {
    financeMock.mockRejectedValueOnce(new Error("Ledger unavailable"))
      .mockResolvedValueOnce(financeResponse());
    render(<DashboardPage />, { wrapper: createWrapper });

    expect(await screen.findByText(/Unable to load financial overview/)).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Gaming result today/ })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Retry" }));
    expect(await screen.findByRole("link", { name: /Gaming result today/ })).toHaveTextContent("ETB 60.00");
  });

  it("shows system-health errors, retries, and does not turn unknown evidence into zero", async () => {
    systemHealthMock.mockRejectedValueOnce(new Error("Health unavailable"))
      .mockResolvedValueOnce(systemHealthResponse());
    render(<DashboardPage />, { wrapper: createWrapper });

    const health = await screen.findByRole("region", { name: "System health and operational alerts" });
    expect(within(health).getByText(/Unable to load system health/)).toBeInTheDocument();
    await userEvent.click(within(health).getByRole("button", { name: "Retry" }));
    expect(await within(health).findByRole("link", { name: /Notification backlog: Warning/ }))
      .toHaveTextContent("3");
    expect(within(health).getByRole("link", { name: /Unbalanced or line-less journals: Critical/ }))
      .toHaveTextContent("1");
    expect(within(health).getByText("Waiting for first execution")).toBeInTheDocument();
  });

  it("keeps the rest of the dashboard available when gateway overview fails and supports retry", async () => {
    paymentGatewayMock.mockRejectedValueOnce(new Error("Gateway API unavailable"))
      .mockResolvedValueOnce(paymentGatewayResponse({ offlineDevices: 0, overallStatus: "HEALTHY", overallState: "OPERATIONAL" }));
    render(<DashboardPage />, { wrapper: createWrapper });

    const gatewaySummary = await screen.findByRole("region", { name: "Payment gateways" });
    expect(within(gatewaySummary).getByText(/Unable to load payment gateway summary/)).toBeInTheDocument();
    expect(await screen.findByRole("region", { name: "Needs attention" })).toBeInTheDocument();
    expect(await screen.findByRole("link", { name: /Active sessions/ })).toBeInTheDocument();
    await userEvent.click(within(gatewaySummary).getByRole("button", { name: "Retry" }));
    expect(await within(gatewaySummary).findByRole("link", { name: /Payments received today: 7/ }))
      .toBeInTheDocument();
  });

  it("preserves the last gateway snapshot after a failed dashboard refresh", async () => {
    paymentGatewayMock.mockResolvedValueOnce(paymentGatewayResponse())
      .mockRejectedValueOnce(new Error("Temporary gateway outage"));
    render(<DashboardPage />, { wrapper: createWrapper });

    const gatewaySummary = await screen.findByRole("region", { name: "Payment gateways" });
    expect(await within(gatewaySummary).findByRole("link", { name: /Payments received today: 7/ }))
      .toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Refresh dashboard" }));

    expect(await within(gatewaySummary).findByText(/Showing the last available gateway data/))
      .toBeInTheDocument();
    expect(within(gatewaySummary).getByRole("link", { name: /Payments received today: 7/ }))
      .toBeInTheDocument();
  });

  it("does not report an enabled gateway without active devices as healthy", async () => {
    paymentGatewayMock.mockResolvedValue(paymentGatewayResponse({
      registeredDevices: 0,
      activeDevices: 0,
      onlineDevices: 0,
      offlineDevices: 0,
      overallStatus: "WARNING",
      overallState: "NO_ACTIVE_DEVICES",
      healthIndicators: [{
        id: "PAYMENT_GATEWAY_CONNECTIVITY",
        category: "WARNING",
        state: "NO_ACTIVE_DEVICES",
        count: 0,
        lastObservedAt: new Date().toISOString(),
        href: "/payment-gateways/devices",
      }],
    }));
    render(<DashboardPage />, { wrapper: createWrapper });

    const gatewaySummary = await screen.findByRole("region", { name: "Payment gateways" });
    expect(within(gatewaySummary).getByText("Warning")).toBeInTheDocument();
    expect(within(gatewaySummary).getByText("No active devices")).toBeInTheDocument();
    expect(within(gatewaySummary).queryByText("Healthy")).not.toBeInTheDocument();
  });

  it("qualifies stale gateway metrics and removes stale healthy health indicators", async () => {
    paymentGatewayMock.mockResolvedValue(paymentGatewayResponse({
      generatedAt: new Date(Date.now() - 10 * 60_000).toISOString(),
      overallStatus: "HEALTHY",
      overallState: "OPERATIONAL",
      healthIndicators: [{
        id: "PAYMENT_GATEWAY_CONNECTIVITY",
        category: "HEALTHY",
        state: "ONLINE",
        count: 2,
        lastObservedAt: new Date(Date.now() - 10 * 60_000).toISOString(),
        href: "/payment-gateways/devices?healthStatus=ONLINE",
      }, {
        id: "PAYMENT_GATEWAY_RECONCILIATION",
        category: "WARNING",
        state: "DISCREPANCIES_FOUND",
        count: 1,
        lastObservedAt: new Date().toISOString(),
        href: "/payment-gateways/reconciliation?view=daily-report",
      }],
    }));
    render(<DashboardPage />, { wrapper: createWrapper });

    const summary = await screen.findByRole("region", { name: "Payment gateways" });
    expect(within(summary).getByText("Payment gateway data may be out of date."))
      .toBeInTheDocument();
    expect(within(summary).getByText("UNKNOWN")).toBeInTheDocument();
    expect(within(summary).getByText("STALE")).toBeInTheDocument();

    const systemHealth = await screen.findByRole("region", { name: "System health and operational alerts" });
    expect(within(systemHealth).getByText(/Gateway health observations and counts below may be stale or unrefreshed/))
      .toBeInTheDocument();
    expect(within(systemHealth).getByRole("link", { name: /Payment gateway connectivity: Unknown/ }))
      .toHaveAttribute("href", "/payment-gateways/devices?healthStatus=ONLINE");

    const attention = screen.getByRole("region", { name: "Needs attention" });
    expect(within(attention).getByText(/Gateway attention counts below are from an uncertain snapshot/))
      .toBeInTheDocument();
    expect(within(attention).getByRole("link", { name: /Overdue gateway processing backlog/ }))
      .toHaveAttribute("href", "/payment-gateways/payments?processingState=OVERDUE");
    expect(within(attention).getByRole("link", { name: /Gateway reconciliation requires review/ }))
      .toHaveAttribute("href", "/payment-gateways/reconciliation?view=daily-report");
    expect(within(attention).getByRole("link", { name: /Open gateway operational alerts/ }))
      .toHaveAttribute("href", "/payment-gateways/exceptions?view=alerts");
  });

  it("warns when the financial snapshot is stale", async () => {
    financeMock.mockResolvedValue(financeResponse({ generatedAt: "2020-01-01T00:00:00Z" }));
    render(<DashboardPage />, { wrapper: createWrapper });

    expect(await screen.findByText("Financial data may be out of date.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Gaming result today/ })).toHaveTextContent("ETB 60.00");
  });

  it("keeps an unavailable financial trend distinct from zero sales", async () => {
    financeTrendsMock.mockRejectedValue(new Error("Ledger unavailable"));
    render(<DashboardPage />, { wrapper: createWrapper });

    expect(await screen.findByText(/Unable to load financial trends/)).toBeInTheDocument();
    expect(screen.getByText("Daily ticket sales: Unavailable")).toBeInTheDocument();
    expect(screen.queryByRole("img", { name: /Daily ticket sales.*ETB/ })).not.toBeInTheDocument();
  });

  it("hides financial and win-claim shortcuts from SUPPORT", async () => {
    writeSession({
      accessToken: "support-token",
      tokenType: "Bearer",
      user: {
        id: 2,
        displayName: "Support",
        phoneNumber: "251911000002",
        roles: [],
        identityType: "STAFF",
        effectivePermissions: [
          "DASHBOARD_VIEW",
          "GAME_SESSION_VIEW",
          "GAME_TICKET_VIEW",
          "PLAYER_VIEW",
          "SUPPORT_TICKET_VIEW",
          "REWARD_GRANT_VIEW",
        ],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });

    render(<DashboardPage />, { wrapper: createWrapper });

    expect(await screen.findByRole("link", { name: /Support tickets needing response/ })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Pending deposit reviews/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Deposits awaiting confirmation/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Open win claims/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Pending withdrawals/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Withdrawals awaiting confirmation/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Player wallet total/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("region", { name: "Financial overview" })).not.toBeInTheDocument();
    expect(financeMock).not.toHaveBeenCalled();
    expect(financeTrendsMock).not.toHaveBeenCalled();
    expect(systemHealthMock).not.toHaveBeenCalled();
    expect(paymentGatewayMock).not.toHaveBeenCalled();
    expect(screen.queryByRole("heading", { name: "Financial activity" })).not.toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: "Recent activity" })).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Suspended player accounts/ })).toHaveTextContent("3");
  });

  it("reports unavailable trends instead of rendering an empty chart as zero", async () => {
    analyticsMock.mockRejectedValue(new Error("Analytics unavailable"));
    render(<DashboardPage />, { wrapper: createWrapper });

    expect(await screen.findByText("Daily trends are unavailable.")).toBeInTheDocument();
    expect(screen.queryByRole("img", { name: /Sessions completed/ })).not.toBeInTheDocument();
  });

  it("keeps the dashboard available with a retry action when metrics fail", async () => {
    dashboardMetricsMock
      .mockRejectedValueOnce(new Error("Service unavailable"))
      .mockResolvedValueOnce(metricsResponse());

    render(<DashboardPage />, { wrapper: createWrapper });

    const retry = await screen.findByRole("button", { name: "Retry" });
    await userEvent.click(retry);

    await waitFor(() => expect(dashboardMetricsMock).toHaveBeenCalledTimes(2));
    expect(await screen.findByRole("heading", { name: "Needs attention" })).toBeInTheDocument();
  });

  it("labels a stale metrics snapshot instead of presenting it as current", async () => {
    dashboardMetricsMock.mockResolvedValue(metricsResponse({ generatedAt: "2020-01-01T00:00:00.000Z" }));

    render(<DashboardPage />, { wrapper: createWrapper });

    expect(await screen.findByText("Dashboard data may be out of date.")).toBeInTheDocument();
    expect(screen.getByText(/Last successful refresh/)).toBeInTheDocument();
  });

  it("formats dashboard data timestamps in the device timezone", async () => {
    const generatedAt = "2026-12-16T18:00:00.000Z";
    const localTime = formatDeviceDateTime(generatedAt);
    dashboardMetricsMock.mockResolvedValue(metricsResponse({
      generatedAt,
      businessTimezone: "Asia/Tokyo",
    }));
    financeMock.mockResolvedValue(financeResponse({
      generatedAt,
      businessTimezone: "Asia/Tokyo",
    }));
    render(<DashboardPage />, { wrapper: createWrapper });

    const refreshTime = await screen.findByText(/Last successful refresh/);
    expect(refreshTime).toHaveTextContent(localTime);
    expect(screen.getByText(`Financial data as of ${localTime} · Asia/Tokyo business day`))
      .toBeInTheDocument();
  });

  it("refreshes all dashboard sources from the header action", async () => {
    const user = userEvent.setup();
    render(<DashboardPage />, { wrapper: createWrapper });

    await user.click(await screen.findByRole("button", { name: "Refresh dashboard" }));

    await waitFor(() => {
      expect(dashboardMetricsMock).toHaveBeenCalledTimes(2);
      expect(operationsMock).toHaveBeenCalledTimes(2);
      expect(financeMock).toHaveBeenCalledTimes(2);
      expect(analyticsMock).toHaveBeenCalledTimes(2);
      expect(financeTrendsMock).toHaveBeenCalledTimes(2);
      expect(systemHealthMock).toHaveBeenCalledTimes(2);
      expect(paymentGatewayMock).toHaveBeenCalledTimes(2);
    });
  });

  it("localizes the refresh action in Amharic", async () => {
    await i18n.changeLanguage("am");
    render(<DashboardPage />, { wrapper: createWrapper });

    expect(await screen.findByRole("button", { name: "ዳሽቦርዱን አድስ" })).toBeInTheDocument();
    expect(await screen.findByRole("heading", { name: "የክዋኔዎች አጠቃላይ እይታ" })).toBeInTheDocument();
    expect(await screen.findByRole("heading", { name: "የስርዓት ጤናና የክዋኔ ማንቂያዎች" })).toBeInTheDocument();
    const gatewaySummary = await screen.findByRole("region", { name: "የክፍያ ጌትዌዮች" });
    expect(within(gatewaySummary).getByRole("link", { name: "የክፍያ ጌትዌዮችን ይመልከቱ" }))
      .toHaveAttribute("href", "/payment-gateways/overview");
    expect(within(gatewaySummary).getByText(/ዛሬ የተቀበሉ ክፍያዎች/)).toBeInTheDocument();
  });

  it("switches the trend range and preserves missing values in chart labels", async () => {
    analyticsMock.mockImplementation(async (days) => {
      const result = analyticsResponse(days);
      result.daily[0].participatingPlayers = null as unknown as number;
      return result;
    });
    const user = userEvent.setup();
    render(<DashboardPage />, { wrapper: createWrapper });
    expect(await screen.findByRole("heading", { name: "Player growth" })).toBeInTheDocument();
    expect(screen.getAllByRole("img", { name: /Participating players Unavailable/ }).length).toBeGreaterThan(0);
    await user.click(screen.getByRole("button", { name: "Last 30 days" }));
    await waitFor(() => expect(analyticsMock).toHaveBeenCalledWith(30));
    await waitFor(() => expect(financeTrendsMock).toHaveBeenCalledWith(30));
    await user.click(screen.getByRole("button", { name: "Last 90 days" }));
    await waitFor(() => expect(analyticsMock).toHaveBeenCalledWith(90));
  });
});
