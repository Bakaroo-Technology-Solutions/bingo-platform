import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { approvePrizeSettlementResume, changePrizeSettlementPolicy, prizeSettlementPolicy } from "../../api/admin";
import { PrizeSettlementPolicyPage } from "./PrizeSettlementPolicyPage";
import i18n from "../../i18n";

vi.mock("../../api/admin", () => ({
  approvePrizeSettlementResume: vi.fn(), changePrizeSettlementPolicy: vi.fn(), prizeSettlementPolicy: vi.fn(),
}));
vi.mock("../../api/session", () => ({ useSession: () => ({ user: { roles: ["ADMIN"] } }) }));

const policyMock = vi.mocked(prizeSettlementPolicy);
const changeMock = vi.mocked(changePrizeSettlementPolicy);
const approveMock = vi.mocked(approvePrizeSettlementResume);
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
    approveMock.mockResolvedValue({ ...policy, adminEnabled: true, settlementEnabled: true, resumePending: false, canApproveResume: false });
    changeMock.mockResolvedValue(policy);
  });

  it("shows pending approval and offers it to an independent Admin", async () => {
    renderPage();
    expect(await screen.findByText(/Resume approval pending from Admin 10/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Approve resume" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Pause settlement" })).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText(/Approval reason \(required\)/), { target: { value: "Independent check" } });
    fireEvent.click(screen.getByRole("button", { name: "Approve resume" }));
    await waitFor(() => expect(approveMock).toHaveBeenCalledWith("request-1", "Independent check", expect.any(String)));
  });

  it("allows Admin resume through the persisted policy without a deployment gate", async () => {
    policyMock.mockResolvedValue({ ...policy, productionApprovalRequired: false, resumePending: false,
      canApproveResume: false, canResume: true, canRequestResume: false });
    renderPage();
    expect(await screen.findByText("Paused by Admin policy: Pause requested")).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText(/Resume reason \(required\)/), { target: { value: "Approved by Admin" } });
    fireEvent.click(screen.getByRole("button", { name: "Resume settlement" }));
    await waitFor(() => expect(changeMock).toHaveBeenCalledWith("resume", "Approved by Admin", expect.any(String)));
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
    await i18n.changeLanguage("am");
    approveMock.mockRejectedValue({ response: { status: 409, data: { code: "PRIZE_SETTLEMENT_SELF_APPROVAL" } } });
    renderPage();
    await screen.findByRole("button", { name: "ክፍያው እንዲቀጥል አጽድቅ" });
    fireEvent.change(screen.getByLabelText(/የማጽደቅ ምክንያት/), { target: { value: "Independent check" } });
    fireEvent.click(screen.getByRole("button", { name: "ክፍያው እንዲቀጥል አጽድቅ" }));
    expect(await screen.findByText(/ሌላ አስተዳዳሪ ማጽደቅ አለበት/)).toBeInTheDocument();
  });
});
