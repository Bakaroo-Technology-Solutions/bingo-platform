import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WalletTransferManagementPage } from "./WalletTransferManagementPage";

const { useSessionMock } = vi.hoisted(() => ({
  useSessionMock: vi.fn(),
}));

vi.mock("../../api/session", () => ({
  useSession: () => useSessionMock(),
  hasPermission: (user: { effectivePermissions?: string[] } | null, permission: string) =>
    user?.effectivePermissions?.includes(permission) === true,
}));

vi.mock("./WalletPoliciesPage", () => ({
  WalletPoliciesPage: () => <div>Transfer policy content</div>,
}));

vi.mock("./WalletTransfersPage", () => ({
  WalletTransfersPage: () => <div>Transfer history content</div>,
}));

function renderPage(path: string) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route
          path="/wallet/transfers"
          element={<WalletTransferManagementPage />}
        />
        <Route
          path="/wallet/transfer-policy"
          element={<WalletTransferManagementPage />}
        />
      </Routes>
    </MemoryRouter>,
  );
}

describe("WalletTransferManagementPage", () => {
  beforeEach(() => {
    useSessionMock.mockReset();
  });

  afterEach(() => {
    cleanup();
  });

  it("switches between transfer history and policy for admins", () => {
    useSessionMock.mockReturnValue({
      user: {
        roles: ["ADMIN"],
        effectivePermissions: ["FINANCE_TRANSFER_VIEW", "FINANCE_TRANSFER_POLICY_MANAGE"],
      },
    });
    renderPage("/wallet/transfers");

    expect(screen.getByRole("tab", { name: "Transfer history" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
    expect(screen.getByText("Transfer history content")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("tab", { name: "Transfer policy" }));

    expect(screen.getByRole("tab", { name: "Transfer policy" })).toHaveAttribute(
      "aria-selected",
      "true",
    );
    expect(screen.getByText("Transfer policy content")).toBeInTheDocument();
  });

  it("keeps transfer history available to support without exposing policy controls", () => {
    useSessionMock.mockReturnValue({
      user: { roles: ["SUPPORT"], effectivePermissions: ["FINANCE_TRANSFER_VIEW"] },
    });
    renderPage("/wallet/transfers");

    expect(screen.queryByRole("tab", { name: "Transfer policy" })).not.toBeInTheDocument();
    expect(screen.queryByText("Transfer policy content")).not.toBeInTheDocument();
    expect(screen.getByText("Transfer history content")).toBeInTheDocument();
  });
});
