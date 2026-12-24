import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  createStaffRole,
  staffPermissions,
  staffRoles,
  type StaffPermissionResponse,
  type StaffRoleResponse,
} from "../../api/admin";
import i18n from "../../i18n";
import { StaffRolesPage } from "./StaffRolesPage";

vi.mock("../../api/admin", () => ({
  createStaffRole: vi.fn(),
  deactivateStaffRole: vi.fn(),
  staffPermissions: vi.fn(),
  staffRoles: vi.fn(),
  updateStaffRole: vi.fn(),
}));

vi.mock("../../api/session", () => ({
  useSession: () => ({ user: { effectivePermissions: ["ADMIN_ROLE_VIEW", "ADMIN_ROLE_MANAGE"] } }),
  hasPermission: (user: { effectivePermissions?: string[] } | null, permission: string) =>
    user?.effectivePermissions?.includes(permission) === true,
}));

const staffRolesMock = vi.mocked(staffRoles);
const staffPermissionsMock = vi.mocked(staffPermissions);
const createStaffRoleMock = vi.mocked(createStaffRole);

const roles: StaffRoleResponse[] = [{
  roleKey: "SYSTEM_ADMIN",
  displayName: "System Admin",
  description: "Protected role",
  systemProtected: true,
  active: true,
  version: 0,
  permissions: ["ADMIN_ROLE_VIEW"],
}, {
  roleKey: "GAME_OPERATOR",
  displayName: "Game Operator",
  description: "Can review game sessions",
  systemProtected: false,
  active: true,
  version: 0,
  permissions: ["GAME_SESSION_VIEW", "FINANCE_DEPOSIT_APPROVE"],
}];

const permissions: StaffPermissionResponse[] = [
  { key: "GAME_SESSION_VIEW", domain: "Game Operations", description: "View sessions", sensitive: false },
  { key: "FINANCE_DEPOSIT_APPROVE", domain: "Finance", description: "Approve deposits", sensitive: true },
];

describe("StaffRolesPage", () => {
  afterEach(cleanup);

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    vi.clearAllMocks();
    staffRolesMock.mockResolvedValue(roles);
    staffPermissionsMock.mockResolvedValue(permissions);
    createStaffRoleMock.mockResolvedValue({
      roleKey: "CUSTOM_NEW",
      displayName: "Game Viewer",
      description: "Can view game sessions",
      systemProtected: false,
      active: true,
      version: 0,
      permissions: ["GAME_SESSION_VIEW"],
    });
  });

  it("creates a custom role with selected permissions and an audit reason", async () => {
    const user = userEvent.setup();
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <StaffRolesPage />
      </QueryClientProvider>,
    );

    expect(await screen.findByRole("heading", { name: "Permissions assigned to this role" })).toBeInTheDocument();
    expect(screen.queryByRole("textbox", { name: "Role name" })).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Create role" }));
    await user.type(screen.getByRole("textbox", { name: "Role name" }), "Game Viewer");
    await user.type(screen.getByRole("textbox", { name: "Description" }), "Can view game sessions");
    await user.click(await screen.findByRole("checkbox", { name: /GAME_SESSION_VIEW/ }));
    expect(screen.getByRole("checkbox", { name: /FINANCE_DEPOSIT_APPROVE · Sensitive/ })).toBeDisabled();
    await user.type(screen.getByRole("textbox", { name: "Reason for change" }), "Separating game operations");
    await user.click(screen.getByRole("button", { name: "Save role" }));

    await waitFor(() => expect(createStaffRoleMock).toHaveBeenCalledWith({
      displayName: "Game Viewer",
      description: "Can view game sessions",
      permissions: ["GAME_SESSION_VIEW"],
      reason: "Separating game operations",
    }));
  });

  it("shows assigned permissions in a separate panel for the selected role", async () => {
    const user = userEvent.setup();
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <StaffRolesPage />
      </QueryClientProvider>,
    );

    expect(await screen.findByRole("heading", { name: "Permissions assigned to this role" })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Permissions assigned to this role" })).toBeInTheDocument();
    expect(screen.getByText("ADMIN_ROLE_VIEW")).toBeInTheDocument();
    expect(screen.queryByText("View sessions")).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: /Game Operator/ }));

    expect(screen.getByText("View sessions")).toBeInTheDocument();
    expect(screen.getByText("Approve deposits")).toBeInTheDocument();
    expect(screen.getByText("FINANCE_DEPOSIT_APPROVE")).toBeInTheDocument();
  });
});
