import { render, screen } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, describe, expect, it, vi, beforeEach } from "vitest";
import { clearSession, readSession, writeSession } from "../api/session";
import { ProtectedRoute } from "./ProtectedRoute";

const refreshProfileMock = vi.fn();
vi.mock("../api/admin", () => ({ refreshAdminUserProfile: (...args: unknown[]) => refreshProfileMock(...args) }));

describe("ProtectedRoute", () => {
  afterEach(() => {
    clearSession();
  });

  beforeEach(() => refreshProfileMock.mockReset());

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
        roles: ["SUPPORT"],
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
        roles: ["SUPPORT"],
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

  it("denies staff without the page permission", () => {
    writeSession({
      accessToken: "support-token",
      tokenType: "Bearer",
      user: {
        id: 6,
        displayName: "Support User",
        phoneNumber: "251911000006",
        roles: ["SUPPORT"],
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

  it("denies audit logs without the audit permission", () => {
    writeSession({
      accessToken: "support-token",
      tokenType: "Bearer",
      user: {
        id: 7,
        displayName: "Support User",
        phoneNumber: "251911000007",
        roles: ["SUPPORT"],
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
        roles: ["SUPPORT"],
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
        roles: ["ADMIN"],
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
        roles: ["ADMIN"],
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
});
