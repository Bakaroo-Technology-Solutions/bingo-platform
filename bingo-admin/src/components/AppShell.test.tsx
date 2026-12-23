import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AppShell } from "./AppShell";

const useSessionMock = vi.fn();
const clearSessionMock = vi.fn();
const navigateMock = vi.fn();

vi.mock("../api/http", () => ({
  apiBaseUrl: "https://api.test.bingo.bakaroo.com",
  isTestApiBaseUrl: (baseUrl: string) =>
    new URL(baseUrl).hostname.toLowerCase() === "api.test.bingo.bakaroo.com",
}));

vi.mock("react-router-dom", async () => {
  const actual = await vi.importActual<typeof import("react-router-dom")>("react-router-dom");
  return {
    ...actual,
    useNavigate: () => navigateMock,
  };
});

vi.mock("../api/session", () => ({
  useSession: () => useSessionMock(),
  clearSession: () => clearSessionMock(),
  consumeSessionExpired: () => false,
}));

describe("AppShell", () => {
  beforeEach(() => {
    vi.useFakeTimers();
    window.localStorage.removeItem("bingo-admin-nav-collapsed");
    clearSessionMock.mockReset();
    navigateMock.mockReset();
    useSessionMock.mockReturnValue({
      accessToken: "token",
      tokenType: "Bearer",
      expiresInSeconds: 3600,
      user: {
        id: 1,
        displayName: "Admin Tester",
        phoneNumber: "251911000001",
        roles: ["ADMIN"],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });
  });

  afterEach(() => {
    cleanup();
    vi.useRealTimers();
  });

  it("opens keyboard page search and navigates to a matching route", () => {
    render(<MemoryRouter initialEntries={["/dashboard"]}><Routes><Route element={<AppShell />}><Route path="dashboard" element={<div>Dashboard content</div>} /><Route path="sessions" element={<div>Session results</div>} /></Route></Routes></MemoryRouter>);
    fireEvent.keyDown(window, { key: "k", ctrlKey: true });
    const dialog = screen.getByRole("dialog");
    fireEvent.change(within(dialog).getByRole("textbox", { name: "Search pages" }), { target: { value: "Sessions" } });
    fireEvent.click(within(dialog).getByRole("link", { name: /Sessions/ }));
    expect(screen.getByText("Session results")).toBeInTheDocument();
  });

  it("keeps restricted pages out of Support page search", () => {
    const session = useSessionMock();
    useSessionMock.mockReturnValue({ ...session, user: { ...session.user, roles: ["SUPPORT"] } });
    render(<MemoryRouter initialEntries={["/dashboard?report=game-financial-performance&from=2026-12-01"]}><Routes><Route element={<AppShell />}><Route path="dashboard" element={<div>Dashboard content</div>} /></Route></Routes></MemoryRouter>);
    fireEvent.click(screen.getByRole("button", { name: "Search pages" }));
    const dialog = screen.getByRole("dialog");
    fireEvent.change(within(dialog).getByRole("textbox", { name: "Search pages" }), { target: { value: "Reports" } });
    expect(within(dialog).getByRole("link", { name: /Report Catalog/ })).toHaveAttribute("href", "/reports?report=game-financial-performance&from=2026-12-01");
    expect(within(dialog).queryByRole("link", { name: "Saved Reports" })).not.toBeInTheDocument();
    expect(within(dialog).queryByRole("link", { name: "Scheduled Reports" })).not.toBeInTheDocument();
  });

  it("logs out after 15 minutes of inactivity", async () => {
    const queryClient = new QueryClient();

    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/dashboard"]}>
          <Routes>
            <Route element={<AppShell />}>
              <Route path="dashboard" element={<div>Dashboard content</div>} />
            </Route>
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    window.dispatchEvent(new Event("mousemove"));

    await act(async () => {
      vi.advanceTimersByTime(14 * 60 * 1000);
    });

    expect(clearSessionMock).not.toHaveBeenCalled();

    await act(async () => {
      vi.advanceTimersByTime(60 * 1000);
    });

    expect(clearSessionMock).toHaveBeenCalledTimes(1);
    expect(navigateMock).toHaveBeenCalledWith("/login", { replace: true });
  });

  it("renders grouped navigation and the current user menu", async () => {
    vi.useRealTimers();
    const queryClient = new QueryClient();

    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/dashboard"]}>
          <Routes>
            <Route element={<AppShell />}>
              <Route path="dashboard" element={<div>Dashboard content</div>} />
            </Route>
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    expect(screen.getAllByRole("banner")[0].textContent).toContain("Sunset Bingo Admin");
    expect(screen.getByRole("status", { name: "TESTING Environment" })).toHaveTextContent("TESTING Environment");
    expect(screen.getAllByText("Admin Tester")[0]).toBeInTheDocument();
    expect(screen.queryByText("Overview")).not.toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: /admin tester/i })[0]).toBeInTheDocument();
    expect(screen.getAllByText("Operations")[0]).toBeInTheDocument();
    expect(screen.getAllByText("Reviews & Support")[0]).toBeInTheDocument();
    expect(screen.getAllByText("Player Management")[0]).toBeInTheDocument();
    expect(screen.getAllByText("Finance")[0]).toBeInTheDocument();
    expect(screen.getAllByText("Reports & Analytics")[0]).toBeInTheDocument();
    expect(screen.getAllByText("Administration")[0]).toBeInTheDocument();
    for (const group of ["Operations", "Reviews & Support", "Player Management", "Finance", "Reports & Analytics", "Administration"]) {
      const toggle = screen.getAllByRole("button", { name: new RegExp(group) })[0];
      if (toggle.getAttribute("aria-expanded") !== "true") {
        fireEvent.click(toggle);
      }
    }
    expect(screen.getAllByRole("link", { name: "Admin users" })[0]).toBeInTheDocument();
    expect(screen.getAllByRole("link", { name: "Player app settings" })[0]).toHaveAttribute(
      "href",
      "/player-app",
    );
    expect(screen.queryByRole("link", { name: "Telebirr deposit numbers" })).not.toBeInTheDocument();
    expect(screen.getAllByRole("link", { name: "Private game policy" })[0]).toHaveAttribute(
      "href",
      "/game-policy/private-games",
    );
    expect(screen.getAllByRole("link", { name: "Prize credit control" })[0]).toHaveAttribute(
      "href",
      "/finance/prize-credit-control",
    );
    expect(screen.getAllByRole("link", { name: "Game draw settings" })[0]).toHaveAttribute(
      "href",
      "/game-policy/draw",
    );
    expect(screen.getAllByRole("link", { name: "Scheduled Processes" })[0]).toHaveAttribute(
      "href",
      "/scheduled-processes",
    );
    expect(screen.getAllByRole("link", { name: "Dashboard" })[0]).toBeInTheDocument();
    expect(screen.getAllByRole("link", { name: "Sessions" })[0]).toHaveAttribute("href", "/sessions");
    expect(screen.queryByRole("link", { name: "Session tickets" })).not.toBeInTheDocument();
    expect(screen.getAllByRole("link", { name: "Rooms" })[0]).toHaveAttribute("href", "/rooms");
    expect(screen.getAllByRole("link", { name: "Player community" })[0]).toHaveAttribute("href", "/community");
    expect(screen.getAllByRole("link", { name: "Deposits" })[0]).toHaveAttribute("href", "/deposits");
    expect(screen.getAllByRole("link", { name: "Win claims" })[0]).toHaveAttribute("href", "/claims");
    expect(screen.getAllByRole("link", { name: "Support tickets" })[0]).toHaveAttribute("href", "/support/tickets");
    expect(screen.queryByRole("link", { name: "Prize entitlements" })).not.toBeInTheDocument();
    expect(screen.getAllByRole("link", { name: "Players" })[0]).toHaveAttribute("href", "/players");
    expect(screen.getAllByRole("link", { name: "Player verification" })[0]).toHaveAttribute(
      "href",
      "/player-verifications",
    );

    expect(screen.getAllByRole("link", { name: "Promotional rewards" })[0]).toHaveAttribute(
      "href",
      "/wallet/promotional-reward",
    );
    expect(screen.queryByRole("link", { name: "Promotional reward grants" })).not.toBeInTheDocument();
    expect(screen.getAllByRole("link", { name: "Wallet transfers" })[0]).toHaveAttribute(
      "href",
      "/wallet/transfers",
    );
    expect(screen.queryByRole("link", { name: "Transfer policy" })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Transfer history" })).not.toBeInTheDocument();
    expect(screen.getAllByRole("link", { name: "Audit logs" })[0]).toHaveAttribute("href", "/audit-logs");
    expect(screen.getAllByRole("link", { name: "Report Catalog" })).toHaveLength(1);
    expect(screen.getAllByRole("link", { name: "Saved Reports" })[0]).toHaveAttribute("href", "/reports/saved");
    expect(screen.getAllByRole("link", { name: "Scheduled Reports" })[0]).toHaveAttribute("href", "/reports/scheduled");
    expect(screen.getAllByRole("link", { name: "Schedule History" })[0]).toHaveAttribute("href", "/reports/history");
    expect(screen.queryByRole("link", { name: "Reports" })).not.toBeInTheDocument();
    expect(screen.getAllByText("Dashboard content")[0]).toBeInTheDocument();

    const reviewsToggle = screen.getAllByRole("button", { name: /Reviews & Support/ })[0];
    expect(reviewsToggle).toHaveAttribute("aria-expanded", "true");

    fireEvent.click(reviewsToggle);

    expect(reviewsToggle).toHaveAttribute("aria-expanded", "false");

    fireEvent.click(reviewsToggle);

    expect(reviewsToggle).toHaveAttribute("aria-expanded", "true");
  });

  it("places all gateway pages in their own section after Finance", () => {
    const queryClient = new QueryClient();

    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/dashboard"]}>
          <Routes>
            <Route element={<AppShell />}>
              <Route path="dashboard" element={<div>Dashboard content</div>} />
            </Route>
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    const navigation = within(screen.getByRole("navigation", { name: "Primary navigation" }));
    const groupButtons = navigation.getAllByRole("button")
      .filter((button) => button.getAttribute("aria-controls")?.startsWith("nav-group-"));
    const groupNames = groupButtons.map((button) => button.textContent?.replace(/[▾▸]/g, "").trim());
    expect(groupNames).toEqual([
      "Operations",
      "Reviews & Support",
      "Player Management",
      "Finance",
      "Payment Gateways",
      "Reports & Analytics",
      "Notifications",
      "Administration",
    ]);

    fireEvent.click(navigation.getByRole("button", { name: "Finance" }));
    expect(navigation.queryByRole("link", { name: "Payment Gateways" })).not.toBeInTheDocument();
    for (const [label, path] of [
      ["Promotional rewards", "/wallet/promotional-reward"],
      ["Deposit policy", "/wallet/deposit-policy"],
      ["Wallet transfers", "/wallet/transfers"],
      ["Withdrawals", "/wallet/withdrawals"],
      ["Financial ledger", "/finance/ledger"],
      ["Prize credit control", "/finance/prize-credit-control"],
    ]) {
      expect(navigation.getByRole("link", { name: label })).toHaveAttribute("href", path);
    }

    fireEvent.click(navigation.getByRole("button", { name: "Payment Gateways" }));
    for (const [label, path] of [
      ["Overview", "/payment-gateways/overview"],
      ["Gateway Devices", "/payment-gateways/devices"],
      ["Received Payments", "/payment-gateways/payments"],
      ["Unmatched Payments", "/payment-gateways/unmatched"],
      ["Verification Exceptions", "/payment-gateways/exceptions"],
      ["Reconciliation", "/payment-gateways/reconciliation"],
      ["Settings", "/payment-gateways/settings"],
    ]) {
      expect(navigation.getByRole("link", { name: label })).toHaveAttribute("href", path);
    }
  });

  it("expands and highlights a gateway child on direct access and retains its query string", () => {
    const queryClient = new QueryClient();

    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/payment-gateways/unmatched?query=bank&page=2&size=50"]}>
          <Routes>
            <Route element={<AppShell />}>
              <Route path="payment-gateways/:section" element={<div>Gateway page</div>} />
            </Route>
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    const navigation = within(screen.getByRole("navigation", { name: "Primary navigation" }));
    expect(navigation.getByRole("button", { name: "Payment Gateways" })).toHaveAttribute("aria-expanded", "true");
    expect(navigation.getByRole("link", { name: "Unmatched Payments" })).toHaveAttribute("aria-current", "page");
    expect(navigation.getByRole("link", { name: "Unmatched Payments" })).toHaveAttribute(
      "href",
      "/payment-gateways/unmatched?query=bank&page=2&size=50",
    );
    const breadcrumbs = within(screen.getByRole("navigation", { name: "Breadcrumbs" }));
    expect(breadcrumbs.getByRole("link", { name: "Payment Gateways" })).toHaveAttribute(
      "href",
      "/payment-gateways/overview?query=bank&page=2&size=50",
    );
    expect(breadcrumbs.getByText("Unmatched Payments")).toBeInTheDocument();
    expect(document.title).toBe("Unmatched Payments | Sunset Bingo Admin");
    expect(screen.getByText("Gateway page")).toBeInTheDocument();
  });

  it("includes gateway pages in global page search with their existing URLs", () => {
    const queryClient = new QueryClient();

    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/payment-gateways/payments?query=bank&page=2"]}>
          <Routes>
            <Route element={<AppShell />}>
              <Route path="payment-gateways/:section" element={<div>Gateway page</div>} />
            </Route>
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    fireEvent.click(screen.getByRole("button", { name: "Search pages" }));
    const dialog = within(screen.getByRole("dialog"));
    fireEvent.change(dialog.getByRole("textbox", { name: "Search pages" }), {
      target: { value: "Gateway Devices" },
    });
    expect(dialog.getByRole("link", { name: /Gateway Devices/ })).toHaveAttribute(
      "href",
      "/payment-gateways/devices?query=bank&page=2",
    );
  });

  it("keeps session ticket lookup nested under Sessions in the navigation", () => {
    const queryClient = new QueryClient();

    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/session-tickets?sessionId=15"]}>
          <Routes>
            <Route element={<AppShell />}>
              <Route path="session-tickets" element={<div>Session ticket results</div>} />
            </Route>
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    const primaryNavigation = within(screen.getByRole("navigation", { name: "Primary navigation" }));
    expect(primaryNavigation.getByRole("link", { name: "Sessions" })).toHaveClass("Mui-selected");
    expect(
      within(screen.getByRole("navigation", { name: "Breadcrumbs" })).getByRole("link", { name: "Sessions" }),
    ).toHaveAttribute("href", "/sessions?sessionId=15");
    expect(screen.queryByRole("link", { name: "Session tickets" })).not.toBeInTheDocument();
    expect(screen.getByText("Session ticket results")).toBeInTheDocument();
  });

  it("shows SUPPORT the admin navigation except for the explicitly restricted areas", () => {
    useSessionMock.mockReturnValue({
      accessToken: "token",
      tokenType: "Bearer",
      expiresInSeconds: 3600,
      user: {
        id: 2,
        displayName: "Support Tester",
        phoneNumber: "251911000002",
        roles: ["SUPPORT"],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });
    const queryClient = new QueryClient();

    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/dashboard"]}>
          <Routes>
            <Route element={<AppShell />}>
              <Route path="dashboard" element={<div>Dashboard content</div>} />
            </Route>
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    for (const group of ["Operations", "Reviews & Support", "Player Management", "Finance", "Reports & Analytics"]) {
      const toggle = screen.getAllByRole("button", { name: new RegExp(group) })[0];
      if (toggle.getAttribute("aria-expanded") !== "true") {
        fireEvent.click(toggle);
      }
    }

    expect(screen.getAllByRole("link", { name: "Dashboard" })[0]).toHaveAttribute("href", "/dashboard");
    expect(screen.getAllByRole("link", { name: "Sessions" })[0]).toHaveAttribute("href", "/sessions");
    expect(screen.getAllByRole("link", { name: "Deposits" })[0]).toHaveAttribute("href", "/deposits");
    expect(screen.getAllByRole("link", { name: "Players" })[0]).toHaveAttribute("href", "/players");
    expect(screen.getAllByRole("link", { name: "Transfer history" })[0]).toHaveAttribute("href", "/wallet/transfers");
    expect(screen.queryByRole("link", { name: "Audit logs" })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Rooms" })).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Win claims" })).toHaveAttribute("href", "/claims");
    expect(screen.queryByRole("link", { name: "Prize entitlements" })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Promotional rewards" })).not.toBeInTheDocument();
    expect(screen.getAllByRole("link", { name: "Promotional reward grants" })[0]).toHaveAttribute(
      "href",
      "/wallet/promotional-reward/grants",
    );
    expect(screen.queryByRole("link", { name: "Transfer policy" })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Deposit policy" })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Admin users" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Payment Gateways" })).not.toBeInTheDocument();
  });

  it("uses the parent destination, active sidebar entry, breadcrumb, and document title on a player detail link", () => {
    const queryClient = new QueryClient();

    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/players/42?status=ACTIVE"]}>
          <Routes>
            <Route element={<AppShell />}>
              <Route path="players/:playerId" element={<div>Player record</div>} />
            </Route>
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    const nav = within(screen.getByRole("navigation", { name: "Primary navigation" }));
    expect(nav.getByRole("link", { name: "Players" })).toHaveClass("Mui-selected");
    expect(
      within(screen.getByRole("navigation", { name: "Breadcrumbs" })).getByRole("link", { name: "Players" }),
    ).toHaveAttribute("href", "/players?status=ACTIVE");
    expect(screen.getByText("Player record")).toBeInTheDocument();
    expect(document.title).toBe("Player details | Sunset Bingo Admin");
  });

  it("keeps the combined transfer navigation active on the policy tab route", () => {
    const queryClient = new QueryClient();

    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/wallet/transfer-policy"]}>
          <Routes>
            <Route element={<AppShell />}>
              <Route path="wallet/transfer-policy" element={<div>Transfer policy content</div>} />
            </Route>
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    const navigation = within(
      screen.getByRole("navigation", { name: "Primary navigation" }),
    );
    const transferNavigationLink = navigation.getByRole("link", {
      name: "Wallet transfers",
    });

    expect(transferNavigationLink).toHaveAttribute(
      "aria-current",
      "page",
    );
    expect(transferNavigationLink).toHaveAttribute(
      "href",
      "/wallet/transfers",
    );
  });

  it("shows session ticket lookup to support staff", () => {
    useSessionMock.mockReturnValue({
      accessToken: "token",
      tokenType: "Bearer",
      expiresInSeconds: 3600,
      user: {
        id: 2,
        displayName: "Support Tester",
        phoneNumber: "251911000002",
        roles: ["SUPPORT"],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });
    const queryClient = new QueryClient();

    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/support/tickets"]}>
          <Routes>
            <Route element={<AppShell />}>
              <Route path="support/tickets" element={<div>Support tickets</div>} />
            </Route>
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    expect(screen.getByRole("link", { name: "Session tickets" })).toHaveAttribute("href", "/session-tickets");
    expect(screen.queryByRole("link", { name: "Sessions" })).not.toBeInTheDocument();
  });

  it("provides profile, password, and logout actions in the account menu", () => {
    const queryClient = new QueryClient();

    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/dashboard"]}>
          <Routes>
            <Route element={<AppShell />}>
              <Route path="dashboard" element={<div>Dashboard content</div>} />
            </Route>
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    const accountButton = screen.getByRole("button", { name: /admin tester/i });
    fireEvent.click(accountButton);

    expect(screen.getByRole("menuitem", { name: "Profile" })).toBeInTheDocument();
    expect(screen.getByRole("menuitem", { name: "Change password" })).toBeInTheDocument();
    expect(screen.getByRole("menuitem", { name: "Logout" })).toBeInTheDocument();

    fireEvent.click(screen.getByRole("menuitem", { name: "Profile" }));
    expect(navigateMock).toHaveBeenLastCalledWith("/profile");

    fireEvent.click(accountButton);
    fireEvent.click(screen.getByRole("menuitem", { name: "Change password" }));
    expect(navigateMock).toHaveBeenLastCalledWith("/change-password");

    fireEvent.click(accountButton);
    fireEvent.click(screen.getByRole("menuitem", { name: "Logout" }));
    expect(clearSessionMock).toHaveBeenCalledTimes(1);
    expect(navigateMock).toHaveBeenLastCalledWith("/login", { replace: true });
  });

  it("collapses navigation to labeled icons and persists the preference", () => {
    const queryClient = new QueryClient();

    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/dashboard"]}>
          <Routes>
            <Route element={<AppShell />}>
              <Route path="dashboard" element={<div>Dashboard content</div>} />
            </Route>
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    fireEvent.click(screen.getByRole("button", { name: "Collapse navigation" }));

    expect(screen.getByRole("button", { name: "Expand navigation" })).toHaveAttribute("aria-pressed", "true");
    expect(window.localStorage.getItem("bingo-admin-nav-collapsed")).toBe("true");
    expect(screen.getByRole("link", { name: "Dashboard" })).toBeInTheDocument();
  });

  it("shows allowed admin navigation and hides restricted areas for support-only users", () => {
    useSessionMock.mockReturnValue({
      accessToken: "support-token",
      tokenType: "Bearer",
      expiresInSeconds: 3600,
      user: {
        id: 2,
        displayName: "Support Tester",
        phoneNumber: "251911000002",
        roles: ["SUPPORT"],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });
    const queryClient = new QueryClient();

    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={["/support/tickets"]}>
          <Routes>
            <Route element={<AppShell />}>
              <Route path="support/tickets" element={<div>Support content</div>} />
            </Route>
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    expect(screen.getByRole("link", { name: "Support tickets" })).toHaveAttribute("aria-current", "page");
    expect(screen.getByRole("link", { name: "Dashboard" })).toHaveAttribute("href", "/dashboard");
    expect(screen.queryByRole("link", { name: "Promotional rewards" })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Transfer policy" })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Audit logs" })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: /Operations/ }));
    expect(screen.getByRole("link", { name: "Sessions" })).toHaveAttribute("href", "/sessions");
    expect(screen.queryByRole("link", { name: "Rooms" })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: /Finance/ }));
    expect(screen.getByRole("link", { name: "Transfer history" })).toHaveAttribute("href", "/wallet/transfers");
    fireEvent.click(screen.getByRole("button", { name: /Player Management/ }));
    expect(screen.getByRole("link", { name: "Player verification" })).toHaveAttribute("href", "/player-verifications");
    expect(screen.getByText("Support content")).toBeInTheDocument();
  });

  it("highlights report subroutes and preserves report filters in catalog breadcrumbs", () => {
    render(
      <MemoryRouter initialEntries={["/reports/saved?report=support-ticket-activity&from=2026-11-01"]}>
        <Routes>
          <Route element={<AppShell />}>
            <Route path="reports/saved" element={<div>Saved reports view</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByRole("link", { name: "Saved Reports" })).toHaveAttribute("aria-current", "page");
    expect(screen.getByRole("button", { name: /Reports & Analytics/ })).toHaveAttribute("aria-expanded", "true");
    expect(screen.getByText("Saved reports view")).toBeInTheDocument();
    expect(within(screen.getByRole("navigation", { name: "Breadcrumbs" })).getByRole("link", { name: "Report Catalog" }))
      .toHaveAttribute("href", "/reports?report=support-ticket-activity&from=2026-11-01");
  });
});
