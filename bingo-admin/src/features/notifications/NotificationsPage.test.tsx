import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { notificationOverview } from "../../api/notifications";
import { NotificationsPage } from "./NotificationsPage";

vi.mock("../../api/notifications", () => ({
  notificationOverview: vi.fn(), notificationHistory: vi.fn(), notificationRules: vi.fn(),
  notificationTemplates: vi.fn(), failedNotificationDeliveries: vi.fn(),
  retryNotificationDelivery: vi.fn(), setNotificationTemplateActive: vi.fn(), updateNotificationRule: vi.fn(),
}));

function renderPage(path = "/notifications") {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}><MemoryRouter initialEntries={[path]}><Routes><Route path="/notifications/*" element={<NotificationsPage />} /></Routes></MemoryRouter></QueryClientProvider>);
}

describe("NotificationsPage", () => {
  beforeEach(() => vi.mocked(notificationOverview).mockResolvedValue({
    totals: { createdToday: 14, providerAcceptedToday: 9, pending: 2, failed: 1, expired: 0, unread: 6, activeRules: 18, sentTotal: 9, terminalTotal: 10 },
    byCategory: [{ name: "GAME", value: 7 }], byChannel: [{ name: "IN_APP", value: 9 }],
    health: { scheduler: "UNKNOWN", pushProvider: "UNKNOWN" },
    deliverySemantics: { providerAccepted: "SENT means provider accepted the request.", readStatus: "Player read status is separate." },
  }));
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
});
