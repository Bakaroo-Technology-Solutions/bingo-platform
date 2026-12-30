import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { replySupportTicket, supportAssignees, supportTicketDetail } from "../../api/admin";
import { SupportTicketDetailPage } from "./SupportTicketDetailPage";

vi.mock("../../api/admin", () => ({
  assignSupportTicket: vi.fn(), noteSupportTicket: vi.fn(), replySupportTicket: vi.fn(),
  supportAssignees: vi.fn(), supportTicketDetail: vi.fn(), updateSupportTicketStatus: vi.fn(),
}));
vi.mock("../../api/session", () => ({
  useSession: () => ({
    user: {
      effectivePermissions: ["SUPPORT_TICKET_VIEW", "SUPPORT_TICKET_RESPOND"],
    },
  }),
  hasPermission: (user: { effectivePermissions?: string[] } | null, permission: string) =>
    user?.effectivePermissions?.includes(permission) === true,
}));

const ticket = {
  id: 12, ticketNumber: "SUP-12", requesterUserId: 7, requesterDisplayName: "Player",
  subject: "Help", description: "Need help", category: "GENERAL", priority: "NORMAL",
  status: "OPEN", linkedEntityType: null, linkedEntityId: null, linkedEntityReference: null,
  assignedToUserId: null, resolutionSummary: null, createdAt: "2026-12-01T00:00:00Z",
  updatedAt: "2026-12-01T00:00:00Z", messages: [], internalNotes: [],
};

describe("SupportTicketDetailPage retry keys", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(supportTicketDetail).mockResolvedValue(ticket);
    vi.mocked(supportAssignees).mockResolvedValue([]);
  });

  it("reuses the reply key after a lost response and unchanged retry", async () => {
    vi.mocked(replySupportTicket)
      .mockRejectedValueOnce(new Error("Network response lost"))
      .mockResolvedValue(ticket);
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(<QueryClientProvider client={client}><MemoryRouter initialEntries={["/support/tickets/12"]}>
      <Routes><Route path="/support/tickets/:ticketId" element={<SupportTicketDetailPage />} /></Routes>
    </MemoryRouter></QueryClientProvider>);

    fireEvent.change(await screen.findByRole("textbox", { name: "Reply body" }), { target: { value: "We are checking this." } });
    fireEvent.click(screen.getByRole("button", { name: "Send public reply" }));
    await waitFor(() => expect(replySupportTicket).toHaveBeenCalledTimes(1));
    await screen.findByRole("alert");
    const firstKey = vi.mocked(replySupportTicket).mock.calls[0][2];
    fireEvent.click(screen.getByRole("button", { name: "Send public reply" }));
    await waitFor(() => expect(replySupportTicket).toHaveBeenCalledTimes(2));

    expect(replySupportTicket).toHaveBeenNthCalledWith(1, 12, { body: "We are checking this." }, expect.any(String));
    expect(replySupportTicket).toHaveBeenNthCalledWith(2, 12, { body: "We are checking this." }, firstKey);
  });
});
