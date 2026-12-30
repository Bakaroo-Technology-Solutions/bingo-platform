import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, describe, expect, it, vi, beforeEach } from "vitest";
import { queryClient } from "../api/queryClient";
import { clearSession, readSession, requestPermissionRefresh, writeSession } from "../api/session";
import { ApiError } from "../api/types";
import { ProtectedRoute } from "./ProtectedRoute";

const refreshProfileMock = vi.fn();
const logoutAdminSessionMock = vi.fn();
vi.mock("../api/admin", () => ({
  refreshAdminUserProfile: (...args: unknown[]) => refreshProfileMock(...args),
  logoutAdminSession: (...args: unknown[]) => logoutAdminSessionMock(...args),
}));

describe("ProtectedRoute", () => {
  afterEach(() => {
    cleanup();
    clearSession({ broadcast: false });
  });

  beforeEach(() => {
    refreshProfileMock.mockReset();
    logoutAdminSessionMock.mockReset().mockResolvedValue(undefined);
  });

  it("redirects anonymous users to login", () => {
    render(
      <MemoryRouter initialEntries={["/dashboard"]}>
        <Routes>
          <Route path="/login" element={<div>login</div>} />
          <Route element={<ProtectedRoute />}>
            <Route path="/dashboard" element={<div>dashboard</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText("login")).toBeInTheDocument();
  });

  it("renders an access denied state for authenticated player identities", () => {
    writeSession({
      accessToken: "token",
      tokenType: "Bearer",
      user: {
        id: 2,
        displayName: "Player",
        phoneNumber: "251911000002",
        roles: ["PLAYER"],
        identityType: "PLAYER",
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });

    render(
      <MemoryRouter initialEntries={["/dashboard"]}>
        <Routes>
          <Route element={<ProtectedRoute />}>
            <Route path="/dashboard" element={<div>dashboard</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText("Access denied")).toBeInTheDocument();
  });

  it("allows staff with the required permission on shared admin pages", () => {
    writeSession({
      accessToken: "support-token",
      tokenType: "Bearer",
      user: {
        id: 5,
        displayName: "Support User",
        phoneNumber: "251911000005",
        roles: [],
        identityType: "STAFF",
        effectivePermissions: ["FINANCE_DEPOSIT_VIEW"],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });

    render(
      <MemoryRouter initialEntries={["/deposits"]}>
        <Routes>
          <Route element={<ProtectedRoute requiredPermission="FINANCE_DEPOSIT_VIEW" />}>
            <Route path="/deposits" element={<div>deposits page</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText("deposits page")).toBeInTheDocument();
  });

  it("allows staff with grant-view permission to open reward grant history", () => {
    writeSession({
      accessToken: "support-token",
      tokenType: "Bearer",
      user: {
        id: 8,
        displayName: "Support User",
        phoneNumber: "251911000008",
        roles: [],
        identityType: "STAFF",
        effectivePermissions: ["REWARD_GRANT_VIEW"],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });

    render(
      <MemoryRouter initialEntries={["/wallet/promotional-reward-grants"]}>
        <Routes>
          <Route element={<ProtectedRoute requiredPermission="REWARD_GRANT_VIEW" />}>
            <Route path="/wallet/promotional-reward-grants" element={<div>promotional reward grants page</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText("promotional reward grants page")).toBeInTheDocument();
  });

  it("allows staff with role-assignment permission to open access requests", () => {
    writeSession({
      accessToken: "role-assign-token",
      tokenType: "Bearer",
      user: {
        id: 18,
        displayName: "Role Assign Staff",
        phoneNumber: null,
        roles: [],
        identityType: "STAFF",
        effectivePermissions: ["ADMIN_ROLE_ASSIGN"],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });

    render(
      <MemoryRouter initialEntries={["/staff-role-access-requests"]}>
        <Routes>
          <Route element={<ProtectedRoute requiredPermission="ADMIN_ROLE_ASSIGN" />}>
            <Route path="/staff-role-access-requests" element={<div>role access requests page</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText("role access requests page")).toBeInTheDocument();
  });

  it("denies role access requests to staff without role-assignment permission", () => {
    writeSession({
      accessToken: "role-view-token",
      tokenType: "Bearer",
      user: {
        id: 19,
        displayName: "Role Viewer",
        phoneNumber: null,
        roles: [],
        identityType: "STAFF",
        effectivePermissions: ["ADMIN_ROLE_VIEW"],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });

    render(
      <MemoryRouter initialEntries={["/staff-role-access-requests"]}>
        <Routes>
          <Route element={<ProtectedRoute requiredPermission="ADMIN_ROLE_ASSIGN" />}>
            <Route path="/staff-role-access-requests" element={<div>role access requests page</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText("Access denied")).toBeInTheDocument();
    expect(screen.queryByText("role access requests page")).not.toBeInTheDocument();
  });

  it("denies staff without the page permission", () => {
    writeSession({
      accessToken: "support-token",
      tokenType: "Bearer",
      user: {
        id: 6,
        displayName: "Support User",
        phoneNumber: "251911000006",
        roles: [],
        identityType: "STAFF",
        effectivePermissions: ["SUPPORT_TICKET_VIEW"],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });

    render(
      <MemoryRouter initialEntries={["/rooms"]}>
        <Routes>
          <Route element={<ProtectedRoute requiredPermission="GAME_ROOM_MANAGE" />}>
            <Route path="/rooms" element={<div>rooms page</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText("Access denied")).toBeInTheDocument();
    expect(screen.queryByText("rooms page")).not.toBeInTheDocument();
  });

  it("offers a sign-out path from a direct-route access denial", async () => {
    writeSession({
      accessToken: "limited-staff-token",
      tokenType: "Bearer",
      user: {
        id: 21,
        displayName: "Limited Staff",
        phoneNumber: null,
        roles: [],
        identityType: "STAFF",
        effectivePermissions: ["SUPPORT_TICKET_VIEW"],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });

    const user = userEvent.setup();
    render(
      <MemoryRouter initialEntries={["/rooms"]}>
        <Routes>
          <Route path="/login" element={<div>login page</div>} />
          <Route element={<ProtectedRoute requiredPermission="GAME_ROOM_MANAGE" />}>
            <Route path="/rooms" element={<div>rooms page</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    await user.click(screen.getByRole("button", { name: "Sign out" }));

    expect(await screen.findByText("login page")).toBeInTheDocument();
    expect(logoutAdminSessionMock).toHaveBeenCalledWith("limited-staff-token");
  });

  it("denies audit logs without the audit permission", () => {
    writeSession({
      accessToken: "support-token",
      tokenType: "Bearer",
      user: {
        id: 7,
        displayName: "Support User",
        phoneNumber: "251911000007",
        roles: [],
        identityType: "STAFF",
        effectivePermissions: ["SUPPORT_TICKET_VIEW"],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });

    render(
      <MemoryRouter initialEntries={["/audit-logs"]}>
        <Routes>
          <Route element={<ProtectedRoute requiredPermission="ADMIN_AUDIT_VIEW" />}>
            <Route path="/audit-logs" element={<div>audit logs page</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText("Access denied")).toBeInTheDocument();
    expect(screen.queryByText("audit logs page")).not.toBeInTheDocument();
  });

  it("denies Payment Gateway routes without a gateway permission", () => {
    writeSession({
      accessToken: "support-token",
      tokenType: "Bearer",
      user: {
        id: 8,
        displayName: "Support User",
        phoneNumber: "251911000008",
        roles: [],
        identityType: "STAFF",
        effectivePermissions: ["SUPPORT_TICKET_VIEW"],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });

    render(
      <MemoryRouter initialEntries={["/payment-gateways/settings"]}>
        <Routes>
          <Route element={<ProtectedRoute requiredPermission="GATEWAY_PROVIDER_VIEW" />}>
            <Route path="/payment-gateways/settings" element={<div>gateway settings page</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText("Access denied")).toBeInTheDocument();
    expect(screen.queryByText("gateway settings page")).not.toBeInTheDocument();
  });

  it("requires temporary-password users to change their password before opening other pages", () => {
    writeSession({
      accessToken: "temporary-token",
      tokenType: "Bearer",
      user: {
        id: 3,
        displayName: "Temporary Admin",
        phoneNumber: "251911000003",
        roles: [],
        identityType: "STAFF",
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
        mustChangePassword: true,
      },
    });

    render(
      <MemoryRouter initialEntries={["/dashboard"]}>
        <Routes>
          <Route element={<ProtectedRoute />}>
            <Route path="/dashboard" element={<div>dashboard</div>} />
            <Route path="/change-password" element={<div>change password</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(screen.getByText("change password")).toBeInTheDocument();
  });

  it("denies protected routes after the server removes a cached admin role", async () => {
    refreshProfileMock.mockResolvedValue({
      id: 4,
      displayName: "Former Admin",
      phoneNumber: "251911000004",
      roles: ["PLAYER"],
      identityType: "PLAYER",
      status: "ACTIVE",
      createdAt: "2026-01-01T00:00:00.000Z",
      updatedAt: "2026-01-01T00:00:00.000Z",
    });
    writeSession({
      accessToken: "stale-role-token",
      tokenType: "Bearer",
      user: {
        id: 4,
        displayName: "Former Admin",
        phoneNumber: "251911000004",
        roles: [],
        identityType: "STAFF",
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });

    render(
      <MemoryRouter initialEntries={["/deposits"]}>
        <Routes>
          <Route element={<ProtectedRoute refreshSession />}>
            <Route path="/deposits" element={<div>admin dashboard</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(await screen.findByText("Access denied")).toBeInTheDocument();
    expect(screen.queryByText("admin dashboard")).not.toBeInTheDocument();
    expect(readSession()?.user.roles).toEqual(["PLAYER"]);
    expect(refreshProfileMock).toHaveBeenCalledTimes(1);
  });

  it("returns to login when the server rejects the saved session during verification", async () => {
    refreshProfileMock.mockRejectedValue(new ApiError("Forbidden", { status: 403 }));
    writeSession({
      accessToken: "stale-token",
      tokenType: "Bearer",
      user: {
        id: 7,
        displayName: "Stale Admin",
        phoneNumber: "251911000007",
        roles: [],
        identityType: "STAFF",
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });

    render(
      <MemoryRouter initialEntries={["/dashboard"]}>
        <Routes>
          <Route path="/login" element={<div>login</div>} />
          <Route element={<ProtectedRoute refreshSession />}>
            <Route path="/dashboard" element={<div>dashboard</div>} />
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(await screen.findByText("login")).toBeInTheDocument();
    expect(readSession()).toBeNull();
    expect(screen.queryByText("Unable to verify access")).not.toBeInTheDocument();
  });

  it("refreshes revoked permissions and removes cached sensitive data", async () => {
    const currentProfile = {
      id: 12,
      displayName: "Finance Staff",
      phoneNumber: "251911000012",
      roles: [],
      identityType: "STAFF" as const,
      effectivePermissions: ["FINANCE_LEDGER_VIEW"],
      status: "ACTIVE",
      createdAt: "2026-01-01T00:00:00.000Z",
      updatedAt: "2026-01-01T00:00:00.000Z",
    };
    refreshProfileMock
      .mockResolvedValue({ ...currentProfile, effectivePermissions: [] })
      .mockResolvedValueOnce(currentProfile);
    writeSession({
      accessToken: "finance-token",
      tokenType: "Bearer",
      user: currentProfile,
    });
    queryClient.setQueryData(["sensitive-ledger"], { entries: ["private"] });

    render(
      <MemoryRouter initialEntries={["/ledger"]}>
        <Routes>
          <Route element={<ProtectedRoute refreshSession />}>
            <Route element={<ProtectedRoute requiredPermission="FINANCE_LEDGER_VIEW" />}>
              <Route path="/ledger" element={<div>ledger content</div>} />
            </Route>
          </Route>
        </Routes>
      </MemoryRouter>,
    );

    expect(await screen.findByText("ledger content")).toBeInTheDocument();
    requestPermissionRefresh();

    expect(await screen.findByText("Access denied")).toBeInTheDocument();
    await waitFor(() => expect(refreshProfileMock).toHaveBeenCalledTimes(2));
    expect(queryClient.getQueryData(["sensitive-ledger"])).toBeUndefined();
  });
});
