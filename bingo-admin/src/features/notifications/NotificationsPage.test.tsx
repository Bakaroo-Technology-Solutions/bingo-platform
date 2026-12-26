import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { failedNotificationDeliveries, notificationEventDefaults, notificationOverview, notificationRules } from "../../api/notifications";
import i18n from "../../i18n";
import { NotificationsPage } from "./NotificationsPage";

vi.mock("../../api/notifications", () => ({
  createNotificationTemplateVersion: vi.fn(),
  notificationDetail: vi.fn(),
  notificationEventDefaults: vi.fn(),
  notificationOverview: vi.fn(), notificationHistory: vi.fn(), notificationRules: vi.fn(),
  notificationTemplates: vi.fn(), failedNotificationDeliveries: vi.fn(),
  retryNotificationDelivery: vi.fn(), setNotificationTemplateActive: vi.fn(), updateNotificationEventDefault: vi.fn(),
  updateNotificationRule: vi.fn(),
}));
vi.mock("../../api/session", () => ({
  useSession: () => ({
    user: {
      effectivePermissions: [
        "NOTIFICATION_VIEW",
        "NOTIFICATION_TEMPLATE_MANAGE",
        "NOTIFICATION_RULE_MANAGE",
        "NOTIFICATION_RETRY",
        "ADMIN_PLAYER_APP_MANAGE",
      ],
    },
  }),
  hasPermission: (user: { effectivePermissions?: string[] } | null, permission: string) =>
    user?.effectivePermissions?.includes(permission) === true,
}));

function renderPage(path = "/notifications") {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}><MemoryRouter initialEntries={[path]}><Routes><Route path="/notifications/*" element={<NotificationsPage />} /></Routes></MemoryRouter></QueryClientProvider>);
}

describe("NotificationsPage", () => {
  beforeEach(async () => {
    await i18n.changeLanguage("en");
    vi.mocked(notificationOverview).mockResolvedValue({
      totals: { createdToday: 14, providerAcceptedToday: 9, pending: 2, failed: 1, expired: 0, unread: 6, activeRules: 18, sentTotal: 9, terminalTotal: 10 },
      byCategory: [{ name: "GAME", value: 7 }], byChannel: [{ name: "IN_APP", value: 9 }],
      globalDeliveryEnabled: true,
      health: { scheduler: "UNKNOWN", pushProvider: "UNKNOWN" },
      deliverySemantics: { providerAccepted: "SENT means provider accepted the request.", readStatus: "Player read status is separate." },
    });
    vi.mocked(notificationEventDefaults).mockResolvedValue([]);
  });
  afterEach(() => { cleanup(); vi.resetAllMocks(); });

  it("shows backend metrics and discloses provider acceptance semantics", async () => {
    renderPage();
    expect(await screen.findByText("14")).toBeTruthy();
    expect(screen.getByText("SENT means provider accepted the request. Player read status is separate.")).toBeTruthy();
    expect(screen.getByText(/Push provider: UNKNOWN/)).toBeTruthy();
  });

  it("shows an explicit empty service error state instead of operational estimates", async () => {
    vi.mocked(notificationOverview).mockRejectedValue(new Error("offline"));
    renderPage();
    expect(await screen.findByText("Something went wrong. Please try again.")).toBeTruthy();
  });

  it("shows durable in-app categories as always enabled in admin rules", async () => {
    vi.mocked(notificationRules).mockResolvedValue([
      { category: "TICKET", channel: "IN_APP", enabled: false, updatedAt: "" },
      { category: "GAME", channel: "IN_APP", enabled: true, updatedAt: "" },
    ]);
    renderPage("/notifications/rules");
    const ticketControl = await screen.findByLabelText("TICKET IN_APP");
    const ticketRule = ticketControl.querySelector("input[type=checkbox]");
    expect(ticketRule).not.toBeNull();
    expect(ticketRule).toBeChecked();
    expect(ticketRule).toBeDisabled();
    const optionalControl = screen.getByLabelText("GAME IN_APP");
    expect(optionalControl.querySelector("input[type=checkbox]")).toBeEnabled();
  });

  it("labels exhausted delivery retries as permanently failed", async () => {
    vi.mocked(failedNotificationDeliveries).mockResolvedValue({
      content: [{ deliveryId: 42, notificationId: 9, playerName: "Player", channel: "PUSH", status: "FAILED",
        errorCode: "FCM_NO_VALID_DEVICE", attempts: 1, providerFailures: 1, deferrals: 2 }],
      page: 0, size: 25, totalElements: 1, totalPages: 1,
    });
    renderPage("/notifications/failed");
    expect(await screen.findByText("Permanently failed")).toBeTruthy();
    expect(screen.getByText("FCM_NO_VALID_DEVICE")).toBeTruthy();
  });

  it("requires an administrative reason before confirming a retry", async () => {
    vi.mocked(failedNotificationDeliveries).mockResolvedValue({ content: [{ deliveryId: 42, notificationId: 9,
      playerName: "Player", channel: "PUSH", status: "FAILED", errorCode: "PROVIDER_ERROR", attempts: 6 }],
      page: 0, size: 25, totalElements: 1, totalPages: 1 });
    renderPage("/notifications/failed");
    fireEvent.click(await screen.findByRole("button", { name: "Retry" }, { timeout: 5000 }));
    const retryDialog = await screen.findByRole("dialog");
    const queue=within(retryDialog).getByRole("button",{name:"Queue retry"});
    expect(queue).toBeDisabled();
    fireEvent.change(within(retryDialog).getByRole("textbox", { name: /Administrative retry reason/ }),{target:{value:"Provider recovered; approved by operations"}});
    expect(queue).toBeEnabled();
  });
});
