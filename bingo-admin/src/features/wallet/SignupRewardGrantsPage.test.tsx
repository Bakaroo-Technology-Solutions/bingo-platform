import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  awardPromotionalReward,
  promotionalRewardCampaigns,
  promotionalRewardGrants,
} from "../../api/admin";
import { SignupRewardGrantsPage } from "./SignupRewardGrantsPage";

vi.mock("../../api/admin", () => ({
  awardPromotionalReward: vi.fn(),
  promotionalRewardCampaigns: vi.fn(),
  promotionalRewardGrants: vi.fn(),
}));

const awardPromotionalRewardMock = vi.mocked(awardPromotionalReward);
const promotionalRewardCampaignsMock = vi.mocked(promotionalRewardCampaigns);
const promotionalRewardGrantsMock = vi.mocked(promotionalRewardGrants);
const { useSessionMock } = vi.hoisted(() => ({
  useSessionMock: vi.fn(),
}));

vi.mock("../../api/session", () => ({
  useSession: () => useSessionMock(),
  hasPermission: (user: { effectivePermissions?: string[] } | null, permission: string) =>
    user?.effectivePermissions?.includes(permission) === true,
}));

function createPage<T>(content: T[], totalElements = content.length) {
  return {
    content,
    page: 0,
    size: 20,
    totalElements,
    totalPages: Math.ceil(totalElements / 20),
    first: true,
    last: totalElements <= 20,
  };
}

function createWrapper() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return function Wrapper({ children }: { children: React.ReactNode }) {
    return (
      <QueryClientProvider client={queryClient}>
        <MemoryRouter>{children}</MemoryRouter>
      </QueryClientProvider>
    );
  };
}

describe("SignupRewardGrantsPage", () => {
  afterEach(() => {
    cleanup();
    window.sessionStorage.removeItem("admin-list-search:signup-reward-grants");
    window.sessionStorage.removeItem("signup-reward-grants:page");
    window.sessionStorage.removeItem("signup-reward-grants:size");
  });

  beforeEach(() => {
    useSessionMock.mockReturnValue({
      user: {
        effectivePermissions: ["REWARD_CAMPAIGN_MANAGE", "REWARD_GRANT_VIEW"],
      },
    });
    awardPromotionalRewardMock.mockReset();
    promotionalRewardCampaignsMock.mockReset().mockResolvedValue(
      createPage([
        {
          id: 8,
          name: "Manual welcome",
          triggerType: "MANUAL",
          activeNow: true,
          enabled: true,
          rewardAmount: "15.00",
          currency: "ETB",
          effectiveFrom: "2026-01-01T00:00:00Z",
          effectiveUntil: null,
          changedByUserId: 1,
          reason: null,
          createdAt: "2026-01-01T00:00:00Z",
          updatedAt: "2026-01-01T00:00:00Z",
        },
        {
          id: 9,
          name: "Inactive manual",
          triggerType: "MANUAL",
          activeNow: false,
          enabled: true,
          rewardAmount: "10.00",
          currency: "ETB",
          effectiveFrom: "2026-01-01T00:00:00Z",
          effectiveUntil: null,
          changedByUserId: 1,
          reason: null,
          createdAt: "2026-01-01T00:00:00Z",
          updatedAt: "2026-01-01T00:00:00Z",
        },
        {
          id: 10,
          name: "Automatic signup",
          triggerType: "SIGNUP",
          activeNow: true,
          enabled: true,
          rewardAmount: "5.00",
          currency: "ETB",
          effectiveFrom: "2026-01-01T00:00:00Z",
          effectiveUntil: null,
          changedByUserId: 1,
          reason: null,
          createdAt: "2026-01-01T00:00:00Z",
          updatedAt: "2026-01-01T00:00:00Z",
        },
      ]),
    );
    promotionalRewardGrantsMock.mockReset().mockResolvedValue(createPage([]));
  });

  it("awards an active manual campaign and searches grant history", async () => {
    const user = userEvent.setup();
    promotionalRewardGrantsMock.mockResolvedValue(
      createPage(
        [
          {
            id: 1,
            playerId: 6,
            playerDisplayName: "Player Six",
            playerPhoneNumber: "+251911000006",
            policyId: 8,
            operationId: "grant-op-1",
            rewardAmount: "15.00",
            currency: "ETB",
            awardedAt: "2026-01-01T12:00:00Z",
            campaignName: "Manual welcome",
            triggerType: "MANUAL",
            awardedByUserId: 1,
          },
        ],
        25,
      ),
    );
    awardPromotionalRewardMock.mockResolvedValue({
      id: 2,
      playerId: 6,
      playerDisplayName: "Player Six",
      playerPhoneNumber: "+251911000006",
      policyId: 8,
      operationId: "grant-op-2",
      rewardAmount: "15.00",
      currency: "ETB",
      awardedAt: "2026-01-02T12:00:00Z",
      campaignName: "Manual welcome",
      triggerType: "MANUAL",
      awardedByUserId: 1,
    });

    render(<SignupRewardGrantsPage />, { wrapper: createWrapper() });

    expect(await screen.findByText("Player Six")).toBeInTheDocument();
    const campaignSelect = screen.getByRole("combobox", {
      name: "Manual campaign",
    });
    await user.click(campaignSelect);
    expect(
      await screen.findByRole("option", { name: /Manual welcome/ }),
    ).toBeInTheDocument();
    expect(screen.queryByRole("option", { name: /Inactive manual/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("option", { name: /Automatic signup/ })).not.toBeInTheDocument();
    await user.click(screen.getByRole("option", { name: /Manual welcome/ }));

    const playerId = screen.getByRole("spinbutton", { name: "Player ID" });
    await user.type(playerId, "6");
    await user.click(screen.getByRole("button", { name: "Award bonus" }));
    await waitFor(() =>
      expect(awardPromotionalRewardMock).toHaveBeenCalledWith(8, 6),
    );
    expect(
      await screen.findByText("Promotional balance awarded successfully."),
    ).toBeInTheDocument();
    expect(playerId).toHaveValue(null);

    await user.type(
      screen.getByRole("textbox", {
        name: "Search player, phone, campaign, reward, or currency",
      }),
      "Player",
    );
    await waitFor(() =>
      expect(promotionalRewardGrantsMock).toHaveBeenLastCalledWith(
        0,
        20,
        "Player",
      ),
    );
    await user.click(screen.getByRole("button", { name: "Go to next page" }));
    await waitFor(() =>
      expect(promotionalRewardGrantsMock).toHaveBeenLastCalledWith(
        1,
        20,
        "Player",
      ),
    );
    await user.click(screen.getByRole("combobox", { name: "Rows per page:" }));
    await user.click(await screen.findByRole("option", { name: "50" }));
    await waitFor(() =>
      expect(promotionalRewardGrantsMock).toHaveBeenLastCalledWith(
        0,
        50,
        "Player",
      ),
    );
  });

  it("does not load campaigns or show awarding controls with grant-view permission only", async () => {
    useSessionMock.mockReturnValue({
      user: { effectivePermissions: ["REWARD_GRANT_VIEW"] },
    });

    render(<SignupRewardGrantsPage />, { wrapper: createWrapper() });

    await waitFor(() => expect(promotionalRewardGrantsMock).toHaveBeenCalled());
    expect(promotionalRewardCampaignsMock).not.toHaveBeenCalled();
    expect(screen.queryByText("Award promotional reward")).not.toBeInTheDocument();
  });

  it("shows a grants load error and retries the request", async () => {
    const user = userEvent.setup();
    promotionalRewardGrantsMock
      .mockRejectedValueOnce(new Error("Service unavailable"))
      .mockResolvedValue(createPage([]));

    render(<SignupRewardGrantsPage />, { wrapper: createWrapper() });

    expect(
      await screen.findByText("Unable to load signup reward grants"),
    ).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Retry" }));
    expect(
      await screen.findByText("No promotional reward grants yet."),
    ).toBeInTheDocument();
  });

  it("shows failures when awarding a campaign reward", async () => {
    const user = userEvent.setup();
    awardPromotionalRewardMock.mockRejectedValue(new Error("Award failed"));
    render(<SignupRewardGrantsPage />, { wrapper: createWrapper() });

    await screen.findByText("No promotional reward grants yet.");
    await user.click(
      screen.getByRole("combobox", { name: "Manual campaign" }),
    );
    await user.click(await screen.findByRole("option", { name: /Manual welcome/ }));
    await user.type(
      screen.getByRole("spinbutton", { name: "Player ID" }),
      "6",
    );
    await user.click(screen.getByRole("button", { name: "Award bonus" }));

    expect(
      await screen.findByText("Something went wrong. Please try again."),
    ).toBeInTheDocument();
  });

  it("reports and retries a refresh failure", async () => {
    const user = userEvent.setup();
    promotionalRewardGrantsMock
      .mockResolvedValueOnce(createPage([]))
      .mockRejectedValueOnce(new Error("Refresh failed"))
      .mockResolvedValue(createPage([]));

    render(<SignupRewardGrantsPage />, { wrapper: createWrapper() });

    await screen.findByText("No promotional reward grants yet.");
    await user.click(screen.getByTestId("list-refresh-button"));
    const alert = await screen.findByRole("alert");
    await user.click(within(alert).getByRole("button", { name: "Retry" }));
    await waitFor(() =>
      expect(promotionalRewardGrantsMock).toHaveBeenLastCalledWith(
        0,
        20,
        undefined,
      ),
    );
  });
});
