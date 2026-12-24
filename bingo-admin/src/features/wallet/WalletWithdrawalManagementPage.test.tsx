import type { ReactNode } from "react";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WalletWithdrawalManagementPage } from "./WalletWithdrawalManagementPage";

const { useSessionMock } = vi.hoisted(() => ({
  useSessionMock: vi.fn(),
}));

vi.mock("../../api/session", () => ({
  useSession: () => useSessionMock(),
  hasPermission: (user: { effectivePermissions?: string[] } | null, permission: string) =>
    user?.effectivePermissions?.includes(permission) === true,
}));

vi.mock("./WalletWithdrawalPolicyPage", () => ({
  WalletWithdrawalPolicyPage: ({ tabs }: { tabs?: ReactNode }) => (
    <>
      {tabs}
      <div>Withdrawal policy content</div>
    </>
  ),
}));

vi.mock("./WalletWithdrawalsPage", () => ({
  WalletWithdrawalsPage: ({ tabs }: { tabs?: ReactNode }) => (
    <>
      {tabs}
      <div>Withdrawal requests content</div>
    </>
  ),
}));

function renderPage(path: string) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route
          path="/wallet/withdrawals"
          element={<WalletWithdrawalManagementPage />}
        />
        <Route
          path="/wallet/withdrawal-policy"
          element={<WalletWithdrawalManagementPage />}
        />
      </Routes>
    </MemoryRouter>,
  );
}

describe("WalletWithdrawalManagementPage", () => {
  beforeEach(() => {
    useSessionMock.mockReset();
  });

  afterEach(() => {
    cleanup();
  });

  it("switches between withdrawal requests and policy for admins", () => {
    useSessionMock.mockReturnValue({ user: { roles: ["ADMIN"], effectivePermissions: ["FINANCE_WITHDRAWAL_POLICY_MANAGE"] } });
    renderPage("/wallet/withdrawals");

    expect(screen.getByRole("tab", { name: "nav.withdrawals" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
    expect(screen.getByText("Withdrawal requests content")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("tab", { name: "nav.withdrawalPolicy" }));

    expect(screen.getByRole("tab", { name: "nav.withdrawalPolicy" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
    expect(screen.getByText("Withdrawal policy content")).toBeInTheDocument();
  });

  it("opens the policy tab through its existing URL", () => {
    useSessionMock.mockReturnValue({ user: { roles: ["ADMIN"], effectivePermissions: ["FINANCE_WITHDRAWAL_POLICY_MANAGE"] } });
    renderPage("/wallet/withdrawal-policy");

    expect(screen.getByRole("tab", { name: "nav.withdrawalPolicy" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
    expect(screen.getByText("Withdrawal policy content")).toBeInTheDocument();
  });

  it("keeps withdrawal requests available to support without exposing policy", () => {
    useSessionMock.mockReturnValue({ user: { roles: ["SUPPORT"] } });
    renderPage("/wallet/withdrawals");

    expect(
      screen.queryByRole("tab", { name: "nav.withdrawalPolicy" }),
    ).not.toBeInTheDocument();
    expect(screen.queryByText("Withdrawal policy content")).not.toBeInTheDocument();
    expect(screen.getByText("Withdrawal requests content")).toBeInTheDocument();
  });
});
