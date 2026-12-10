import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  approvePrizeSettlementResume,
  changePrizeSettlementPolicy,
  prizeSettlementPolicy,
  searchAuditLogs,
} from "../../api/admin";
import { PrizeSettlementPolicyPage } from "./PrizeSettlementPolicyPage";
import i18n from "../../i18n";

vi.mock("../../api/admin", () => ({
  approvePrizeSettlementResume: vi.fn(),
  changePrizeSettlementPolicy: vi.fn(),
  prizeSettlementPolicy: vi.fn(),
  searchAuditLogs: vi.fn(),
}));
vi.mock("../../api/session", () => ({ useSession: () => ({ user: { roles: ["ADMIN"] } }) }));

const policyMock = vi.mocked(prizeSettlementPolicy);
const changeMock = vi.mocked(changePrizeSettlementPolicy);
const approveMock = vi.mocked(approvePrizeSettlementResume);
const historyMock = vi.mocked(searchAuditLogs);
const policy = {
  adminEnabled: false, settlementEnabled: false, productionApprovalRequired: true,
  resumePending: true, reason: "Pause requested", changedByUserId: 10, changedAt: "2026-12-01T00:00:00Z",
  resumeRequestId: "request-1", resumeRequestedByUserId: 10, resumeReason: "Ready after review",
  resumeRequestedAt: "2026-12-02T00:00:00Z", canPause: true, canResume: false, canRequestResume: false,
  canApproveResume: true,
};

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}><PrizeSettlementPolicyPage /></QueryClientProvider>);
}

describe("PrizeSettlementPolicyPage", () => {
  afterEach(async () => { cleanup(); await i18n.changeLanguage("en"); });
  beforeEach(() => {
    vi.clearAllMocks();
    policyMock.mockResolvedValue(policy);
    historyMock.mockResolvedValue({
      content: [],
      page: 0,
      size: 10,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    });
    approveMock.mockResolvedValue({ ...policy, adminEnabled: true, settlementEnabled: true, resumePending: false, canApproveResume: false });
    changeMock.mockResolvedValue(policy);
  });

  it("shows pending approval and offers it to an independent Admin", async () => {
    const user = userEvent.setup();
    renderPage();
    expect(await screen.findByText(/Resume approval pending from Admin 10/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Approve resume" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Cancel pending resume" })).toBeInTheDocument();
    const approvalReason = "Independent Admin verified available funds and transfer capacity.";
    await user.click(screen.getByRole("combobox", { name: "Approval reason (required)" }));
    await user.click(await screen.findByRole("option", { name: approvalReason }));
    await user.click(screen.getByRole("button", { name: "Approve resume" }));
    await waitFor(() => expect(approveMock).toHaveBeenCalledWith("request-1", approvalReason, expect.any(String)));
  });

  it("shows a clear policy overview with separate controls and approval", async () => {
    renderPage();

    expect(await screen.findByText("Settlement overview")).toBeInTheDocument();
    expect(screen.getByText("Settlement controls")).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Prize settlement paused" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Approve resume" })).toBeInTheDocument();
  });

  it("requests enabled payout status with the selected reason", async () => {
    const user = userEvent.setup();
    policyMock.mockResolvedValue({ ...policy, productionApprovalRequired: false, resumePending: false,
      resumeRequestId: null, canApproveResume: false, canPause: false, canResume: false, canRequestResume: true });
    renderPage();
    expect(await screen.findByLabelText("Payout status")).toBeInTheDocument();
    await user.click(screen.getByRole("combobox", { name: "Payout status" }));
    await user.click(screen.getByRole("option", { name: "Enabled" }));
    const reason = "Sufficient funds are confirmed and prize transfers can be made.";
    await user.click(screen.getByRole("combobox", { name: "Reason (required)" }));
    await user.click(screen.getByRole("option", { name: reason }));
    await user.click(screen.getByRole("button", { name: "Request resume" }));
    await waitFor(() => expect(changeMock).toHaveBeenCalledWith("resume", reason, expect.any(String)));
  });

  it("requires details for an Other disabled-status reason", async () => {
    const user = userEvent.setup();
    policyMock.mockResolvedValue({
      ...policy,
      adminEnabled: true,
      settlementEnabled: true,
      resumePending: false,
      canApproveResume: false,
      canPause: true,
      canResume: false,
      canRequestResume: false,
    });
    renderPage();
    await screen.findByLabelText("Payout status");
    await user.click(screen.getByRole("combobox", { name: "Payout status" }));
    await user.click(screen.getByRole("option", { name: "Disabled" }));
    await user.click(screen.getByRole("combobox", { name: "Reason (required)" }));
    await user.click(screen.getByRole("option", { name: "Other (describe below)" }));
    expect(screen.getByRole("combobox", { name: "Reason (required)" }))
      .toHaveTextContent("Other (describe below)");
    const pauseButton = screen.getByRole("button", { name: "Pause settlement" });
    expect(pauseButton).toBeDisabled();
    await user.type(
      screen.getByLabelText(/Describe the reason \(required\)/),
      "Replenishment is delayed until tomorrow",
    );
    await user.click(pauseButton);
    await waitFor(() => expect(changeMock).toHaveBeenCalledWith(
      "pause",
      "Other: Replenishment is delayed until tomorrow",
      expect.any(String),
    ));
  });

  it("shows filtered payout audit history with action, actor, and reason", async () => {
    const user = userEvent.setup();
    historyMock.mockResolvedValue({
      content: [{
        id: 21,
        actorUserId: 10,
        actorDisplayName: "Finance Admin",
        action: "PAUSE_PRIZE_SETTLEMENT",
        targetType: "PRIZE_SETTLEMENT_POLICY",
        targetId: 1,
        reason: "Insufficient funds; prize payouts cannot be made now.",
        operationId: "payout-policy-pause-21",
        createdAt: "2026-12-01T10:15:00Z",
      }],
      page: 0,
      size: 10,
      totalElements: 1,
      totalPages: 1,
      first: true,
      last: true,
    });
    renderPage();
    expect(await screen.findByText("Prize settlement paused")).toBeInTheDocument();
    expect(historyMock).not.toHaveBeenCalled();

    await user.click(screen.getByRole("tab", { name: "History" }));

    expect(await screen.findByText("Payouts disabled")).toBeInTheDocument();
    expect(screen.getByText("Finance Admin · #10")).toBeInTheDocument();
    expect(screen.getByText("Insufficient funds; prize payouts cannot be made now.")).toBeInTheDocument();
    expect(historyMock).toHaveBeenCalledWith(0, 10, {
      targetType: "PRIZE_SETTLEMENT_POLICY",
      targetId: 1,
    });
  });

  it("localizes policy status, alerts, fields, and actions in Amharic", async () => {
    await i18n.changeLanguage("am");
    renderPage();
    expect(await screen.findByText(/ከአስተዳዳሪ 10 የቀጣይ ማጽደቅ/)).toBeInTheDocument();
    expect(screen.getByText("የሽልማት ክፍያ ታግዷል")).toBeInTheDocument();
    expect(screen.getByLabelText(/የማጽደቅ ምክንያት \(ያስፈልጋል\)/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "ክፍያው እንዲቀጥል አጽድቅ" })).toBeInTheDocument();
  });

  it("localizes a backend self-approval conflict through the policy action handler", async () => {
    const user = userEvent.setup();
    await i18n.changeLanguage("am");
    approveMock.mockRejectedValue({ response: { status: 409, data: { code: "PRIZE_SETTLEMENT_SELF_APPROVAL" } } });
    renderPage();
    await screen.findByRole("button", { name: "ክፍያው እንዲቀጥል አጽድቅ" });
    await user.click(screen.getByRole("combobox", { name: "የማጽደቅ ምክንያት (ያስፈልጋል)" }));
    await user.click(screen.getByRole("option", { name: "ሌላ አስተዳዳሪ የክፍያ አደጋዎችን ገምግሞ መቀጠሉን አጽድቋል።" }));
    await user.click(screen.getByRole("button", { name: "ክፍያው እንዲቀጥል አጽድቅ" }));
    expect(await screen.findByText(/ሌላ አስተዳዳሪ ማጽደቅ አለበት/)).toBeInTheDocument();
  });

  it("retries a history load error and advances the history page", async () => {
    const user = userEvent.setup();
    historyMock
      .mockRejectedValueOnce(new Error("Audit history unavailable"))
      .mockResolvedValue({
        content: [{
          id: 21,
          actorUserId: 10,
          actorDisplayName: "Finance Admin",
          action: "PAUSE_PRIZE_SETTLEMENT",
          targetType: "PRIZE_SETTLEMENT_POLICY",
          targetId: 1,
          reason: "Settlement paused",
          operationId: "payout-policy-pause-21",
          createdAt: "2026-12-01T10:15:00Z",
        }],
        page: 0,
        size: 10,
        totalElements: 25,
        totalPages: 3,
        first: true,
        last: false,
      });
    renderPage();

    await user.click(await screen.findByRole("tab", { name: "History" }));
    const alert = await screen.findByRole("alert");
    await user.click(within(alert).getByRole("button", { name: "Retry" }));
    await screen.findByText("Finance Admin · #10");
    await user.click(screen.getByRole("button", { name: "Go to next page" }));
    await waitFor(() =>
      expect(historyMock).toHaveBeenLastCalledWith(1, 10, {
        targetType: "PRIZE_SETTLEMENT_POLICY",
        targetId: 1,
      }),
    );
    await user.click(screen.getByRole("combobox", { name: "Rows per page:" }));
    await user.click(await screen.findByRole("option", { name: "20" }));
    await waitFor(() =>
      expect(historyMock).toHaveBeenLastCalledWith(0, 20, {
        targetType: "PRIZE_SETTLEMENT_POLICY",
        targetId: 1,
      }),
    );
  });
});
