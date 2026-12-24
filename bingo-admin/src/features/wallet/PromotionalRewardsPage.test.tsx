import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { PromotionalRewardsPage } from "./PromotionalRewardsPage";

const { useSessionMock } = vi.hoisted(() => ({
  useSessionMock: vi.fn(),
}));

vi.mock("../../api/session", () => ({
  useSession: () => useSessionMock(),
  hasPermission: (user: { effectivePermissions?: string[] } | null, permission: string) =>
    user?.effectivePermissions?.includes(permission) === true,
}));

vi.mock("./SignupRewardGrantsPage", () => ({
  SignupRewardGrantsPage: () => <div>Grant history content</div>,
}));

vi.mock("./WalletPoliciesPage", () => ({
  WalletPoliciesPage: () => <div>Campaigns content</div>,
}));

function renderPage(path: string) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route
          path="/wallet/promotional-reward"
          element={<PromotionalRewardsPage />}
        />
        <Route
          path="/wallet/promotional-reward/grants"
          element={<PromotionalRewardsPage />}
        />
      </Routes>
    </MemoryRouter>,
  );
}

describe("PromotionalRewardsPage", () => {
  beforeEach(() => {
    useSessionMock.mockReset();
  });

  afterEach(() => {
    cleanup();
  });

  it("switches between campaign management and grant history for admins", () => {
    useSessionMock.mockReturnValue({
      user: {
        roles: ["ADMIN"],
        effectivePermissions: ["REWARD_CAMPAIGN_MANAGE", "REWARD_GRANT_VIEW"],
      },
    });
    renderPage("/wallet/promotional-reward");

    expect(screen.getByRole("tab", { name: "Campaigns" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
    expect(screen.getByText("Campaigns content")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("tab", { name: "Grant history" }));

    expect(screen.getByRole("tab", { name: "Grant history" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
    expect(screen.getByText("Grant history content")).toBeInTheDocument();
  });

  it("keeps the grant view available without exposing campaign management to support", () => {
    useSessionMock.mockReturnValue({
      user: {
        roles: ["SUPPORT"],
        effectivePermissions: ["REWARD_GRANT_VIEW"],
      },
    });
    renderPage("/wallet/promotional-reward/grants");

    expect(screen.queryByRole("tab", { name: "Campaigns" })).not.toBeInTheDocument();
    expect(screen.queryByText("Campaigns content")).not.toBeInTheDocument();
    expect(screen.getByText("Grant history content")).toBeInTheDocument();
  });
});
