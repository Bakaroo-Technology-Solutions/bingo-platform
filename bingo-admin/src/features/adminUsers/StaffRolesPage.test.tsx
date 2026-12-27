import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { type ReactNode } from "react";
import { cleanup, fireEvent, render as testingRender, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import {
  createStaffRole,
  cancelStaffRoleAccessRequest,
  decideStaffRoleAccessRequest,
  staffPermissions,
  staffRoleAccessRequests,
  staffRoles,
  type StaffPermissionResponse,
  type StaffRoleAccessRequestResponse,
  type StaffRoleResponse,
} from "../../api/admin";
import i18n from "../../i18n";
import {
  StaffRoleAccessRequestDetailsPage,
  StaffRoleAccessRequestsPage,
  StaffRolesPage,
} from "./StaffRolesPage";

function render(ui: ReactNode) {
  return testingRender(<MemoryRouter>{ui}</MemoryRouter>);
}

vi.mock("../../api/admin", () => ({
  createStaffRole: vi.fn(),
  cancelStaffRoleAccessRequest: vi.fn(),
  decideStaffRoleAccessRequest: vi.fn(),
  deactivateStaffRole: vi.fn(),
  staffPermissions: vi.fn(),
  staffRoleAccessRequests: vi.fn(),
  staffRoles: vi.fn(),
  updateStaffRole: vi.fn(),
}));

vi.mock("../../api/session", () => ({
  useSession: () => ({ user: {
    id: 99,
    effectivePermissions: [
      "ADMIN_ROLE_VIEW",
      "ADMIN_ROLE_MANAGE",
      "ADMIN_ROLE_ASSIGN",
      "ADMIN_ROLE_ASSIGN_SENSITIVE",
    ],
  } }),
  hasPermission: (user: { effectivePermissions?: string[] } | null, permission: string) =>
    user?.effectivePermissions?.includes(permission) === true,
}));

const staffRolesMock = vi.mocked(staffRoles);
const staffPermissionsMock = vi.mocked(staffPermissions);
const createStaffRoleMock = vi.mocked(createStaffRole);
const accessRequestsMock = vi.mocked(staffRoleAccessRequests);
const decideAccessRequestMock = vi.mocked(decideStaffRoleAccessRequest);
const cancelAccessRequestMock = vi.mocked(cancelStaffRoleAccessRequest);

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
  { key: "GAME_SESSION_VIEW", domain: "Game Operations", description: "View sessions", sensitive: false, delegable: true },
  { key: "GAME_SESSION_MANAGE", domain: "Game Operations", description: "Manage sessions", sensitive: false, delegable: false },
  { key: "FINANCE_DEPOSIT_APPROVE", domain: "Finance", description: "Approve deposits", sensitive: true, delegable: true },
];

const accessRequest: StaffRoleAccessRequestResponse = {
  id: 41,
  requestVersion: 0,
  targetUserId: 12,
  targetDisplayName: "Target Staff",
  targetEmail: "target@example.test",
  previousRoleKeys: [],
  expectedRoleKeys: [],
  proposedRoleKeys: ["FINANCE_APPROVER"],
  previousPermissions: [],
  proposedPermissions: ["FINANCE_DEPOSIT_APPROVE"],
  requesterUserId: 10,
  requesterDisplayName: "Request Maker",
  approverUserId: null,
  approverDisplayName: null,
  reason: "Finance coverage",
  reasonCode: null,
  reasonDetails: null,
  status: "PENDING",
  submittedAt: "2026-01-01T10:00:00Z",
  decidedAt: null,
  decisionReason: null,
  finalRoleKeys: null,
  finalPermissions: null,
  outcome: null,
  supersededByRequestId: null,
};

describe("StaffRolesPage", () => {
  afterEach(cleanup);

  beforeEach(async () => {
    await i18n.changeLanguage("en");
    window.sessionStorage.clear();
    vi.clearAllMocks();
    staffRolesMock.mockResolvedValue(roles);
    staffPermissionsMock.mockResolvedValue(permissions);
    accessRequestsMock.mockResolvedValue([]);
    createStaffRoleMock.mockResolvedValue({
      roleKey: "CUSTOM_NEW",
      displayName: "Game Viewer",
      description: "Can view game sessions",
      systemProtected: false,
      active: true,
      version: 0,
      permissions: ["GAME_SESSION_VIEW"],
    });
    decideAccessRequestMock.mockResolvedValue({ ...accessRequest, status: "APPROVED" });
  });

  it("creates a custom role with selected permissions and an audit reason", async () => {
    const user = userEvent.setup();
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <StaffRolesPage />
      </QueryClientProvider>,
    );

    expect(await screen.findByRole("heading", { name: "Staff roles" })).toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: "Sensitive access requests" })).not.toBeInTheDocument();
    expect(accessRequestsMock).not.toHaveBeenCalled();
    expect(screen.queryByRole("textbox", { name: "Role name" })).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Create role" }));
    await user.type(screen.getByRole("textbox", { name: "Role name" }), "Game Viewer");
    await user.type(screen.getByRole("textbox", { name: "Description" }), "Can view game sessions");
    await user.click(await screen.findByRole("checkbox", { name: /GAME_SESSION_VIEW/ }));
    expect(screen.getByRole("checkbox", { name: /GAME_SESSION_MANAGE/ })).toBeDisabled();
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

  it("counts the eight available system roles without exposing retired ledger roles", async () => {
    const systemRoleKeys = [
      "SYSTEM_ADMIN",
      "GAME_OPERATOR",
      "CUSTOMER_SUPPORT",
      "FINANCE_OFFICER",
      "FINANCE_MANAGER",
      "PAYMENT_GATEWAY_OPERATOR",
      "COMMUNICATIONS_MANAGER",
      "AUDITOR",
    ];
    staffRolesMock.mockResolvedValue([
      ...systemRoleKeys.map((roleKey) => ({
        roleKey,
        displayName: roleKey,
        description: "",
        systemProtected: true,
        active: true,
        version: 0,
        permissions: [],
      })),
      {
        roleKey: "LEDGER_BACKFILL_PREPARER",
        displayName: "Ledger Backfill Preparer",
        description: "Retired",
        systemProtected: false,
        active: false,
        version: 0,
        permissions: [],
      },
    ]);
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <StaffRolesPage />
      </QueryClientProvider>,
    );

    expect(await screen.findByText("8 roles")).toBeInTheDocument();
    for (const roleKey of systemRoleKeys) {
      expect(screen.getAllByText(roleKey).length).toBeGreaterThan(0);
    }
    expect(screen.queryByText("LEDGER_BACKFILL_PREPARER")).not.toBeInTheDocument();
    expect(screen.queryByText("Archived roles")).not.toBeInTheDocument();
  });

  it("requires a matching dropdown reason and submits an independent approval decision", async () => {
    accessRequestsMock.mockResolvedValue([accessRequest]);
    const user = userEvent.setup();
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <StaffRoleAccessRequestsPage />
      </QueryClientProvider>,
    );

    expect(await screen.findByRole("heading", { name: "Role access requests" })).toBeInTheDocument();
    expect(await screen.findByText("Target Staff · target@example.test")).toBeInTheDocument();
    expect(screen.getByText("Current roles")).toBeInTheDocument();
    expect(screen.getByText("Requested roles")).toBeInTheDocument();
    expect(screen.queryByText(/FINANCE_APPROVER/)).not.toBeInTheDocument();
    const approveButton = screen.getByRole("button", { name: "Approve" });
    const rejectButton = screen.getByRole("button", { name: "Reject" });
    expect(approveButton).toBeDisabled();
    await user.click(screen.getByRole("combobox", { name: "Decision reason" }));
    await user.click(screen.getByRole("option", { name: "Approval: Business need verified" }));
    expect(rejectButton).toBeDisabled();
    await user.click(approveButton);

    await waitFor(() => expect(decideAccessRequestMock).toHaveBeenCalledWith(41, "approve", {
      expectedRequestVersion: 0,
      reason: "Approval: Business need verified",
    }));
  });

  it("requires details when Other is selected as the decision reason", async () => {
    accessRequestsMock.mockResolvedValue([accessRequest]);
    const user = userEvent.setup();
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <StaffRoleAccessRequestsPage />
      </QueryClientProvider>,
    );

    await screen.findByText("Target Staff · target@example.test");
    await user.click(screen.getByRole("combobox", { name: "Decision reason" }));
    await user.click(screen.getByRole("option", { name: "Other" }));
    const approveButton = screen.getByRole("button", { name: "Approve" });
    expect(approveButton).toBeDisabled();

    await user.type(screen.getByRole("textbox", { name: "Additional details" }), "Verified with department lead");
    await user.click(approveButton);

    await waitFor(() => expect(decideAccessRequestMock).toHaveBeenCalledWith(41, "approve", {
      expectedRequestVersion: 0,
      reason: "Other: Verified with department lead",
    }));
  });

  it("cancels a pending request with a selected reason and request version", async () => {
    accessRequestsMock.mockResolvedValue([accessRequest]);
    cancelAccessRequestMock.mockResolvedValue({ ...accessRequest, status: "CANCELLED" });
    const user = userEvent.setup();
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <StaffRoleAccessRequestsPage />
      </QueryClientProvider>,
    );

    expect(await screen.findByText("Target Staff · target@example.test")).toBeInTheDocument();
    await user.click(screen.getByRole("combobox", { name: "Reason for cancellation" }));
    await user.click(screen.getByRole("option", { name: "Submitted in error" }));
    await user.click(screen.getByRole("button", { name: "Cancel request" }));

    await waitFor(() => expect(cancelAccessRequestMock).toHaveBeenCalledWith(41, {
      expectedRequestVersion: 0,
      reason: "Submitted in error",
    }));
  });

  it("requires details when Other is selected as the cancellation reason", async () => {
    accessRequestsMock.mockResolvedValue([accessRequest]);
    cancelAccessRequestMock.mockResolvedValue({ ...accessRequest, status: "CANCELLED" });
    const user = userEvent.setup();
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <StaffRoleAccessRequestsPage />
      </QueryClientProvider>,
    );

    await screen.findByText("Target Staff · target@example.test");
    await user.click(screen.getByRole("combobox", { name: "Reason for cancellation" }));
    await user.click(screen.getByRole("option", { name: "Other" }));
    const cancelButton = screen.getByRole("button", { name: "Cancel request" });
    expect(cancelButton).toBeDisabled();

    await user.type(
      screen.getByRole("textbox", { name: "Additional details" }),
      "Duplicate assignment",
    );
    await user.click(cancelButton);

    await waitFor(() => expect(cancelAccessRequestMock).toHaveBeenCalledWith(41, {
      expectedRequestVersion: 0,
      reason: "Other: Duplicate assignment",
    }));
  });

  it("separates pending requests from retained stale request history", async () => {
    accessRequestsMock.mockResolvedValue([
      accessRequest,
      {
        ...accessRequest,
        id: 42,
        targetDisplayName: "Former Staff",
        targetEmail: "former@example.test",
        status: "STALE",
        outcome: "SUPERSEDED",
      },
    ]);
    const user = userEvent.setup();
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <StaffRoleAccessRequestsPage />
      </QueryClientProvider>,
    );

    expect(await screen.findByText("Target Staff · target@example.test")).toBeInTheDocument();
    expect(screen.queryByText("Former Staff · former@example.test")).not.toBeInTheDocument();
    await user.click(screen.getByRole("tab", { name: /^History/ }));

    expect(await screen.findByRole("table", { name: "Staff role access request history" })).toBeInTheDocument();
    expect(screen.getByText("Former Staff")).toBeInTheDocument();
    expect(screen.queryByText("Target Staff")).not.toBeInTheDocument();
  });

  it("searches and filters history, then links to the dedicated details route", async () => {
    accessRequestsMock.mockResolvedValue([
      {
        ...accessRequest,
        id: 42,
        targetDisplayName: "Former Staff",
        targetEmail: "former@example.test",
        status: "REJECTED",
        submittedAt: "2026-04-01T12:00:00Z",
        decidedAt: "2026-04-02T12:00:00Z",
        approverDisplayName: "Review Admin",
        reason: "Quarterly access review",
        decisionReason: "Insufficient business justification",
      },
      {
        ...accessRequest,
        id: 43,
        targetDisplayName: "Current Staff",
        targetEmail: "current@example.test",
        status: "APPROVED",
        submittedAt: "2026-04-03T12:00:00Z",
        decisionReason: "Business need verified",
      },
    ]);
    const user = userEvent.setup();
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <StaffRoleAccessRequestsPage />
      </QueryClientProvider>,
    );

    await screen.findByText("No sensitive access requests have been submitted.");
    await user.click(screen.getByRole("tab", { name: /^History/ }));
    await screen.findByRole("table", { name: "Staff role access request history" });

    await user.click(screen.getByRole("combobox", { name: "Status" }));
    await user.click(screen.getByRole("option", { name: "Rejected" }));
    expect(screen.getByText("Former Staff")).toBeInTheDocument();
    expect(screen.queryByText("Current Staff")).not.toBeInTheDocument();

    fireEvent.change(screen.getByLabelText("From date"), { target: { value: "2026-04-02" } });
    expect(screen.getByText("No history requests match your filters.")).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText("From date"), { target: { value: "2026-04-01" } });
    fireEvent.change(screen.getByLabelText("To date"), { target: { value: "2026-04-01" } });
    await user.type(screen.getByLabelText("Search history"), "Former Staff");

    expect(screen.getByRole("link", { name: "View details" }))
      .toHaveAttribute("href", "/staff-role-access-requests/42");
  });

  it("paginates history newest first", async () => {
    accessRequestsMock.mockResolvedValue(
      Array.from({ length: 11 }, (_, index) => ({
        ...accessRequest,
        id: index + 100,
        targetDisplayName: `History ${index + 1}`,
        targetEmail: `history${index + 1}@example.test`,
        status: "REJECTED",
        submittedAt: `2026-04-${String(index + 1).padStart(2, "0")}T12:00:00Z`,
      })),
    );
    const user = userEvent.setup();
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <StaffRoleAccessRequestsPage />
      </QueryClientProvider>,
    );

    await screen.findByText("No sensitive access requests have been submitted.");
    await user.click(screen.getByRole("tab", { name: /^History/ }));
    await screen.findByRole("table", { name: "Staff role access request history" });
    expect(screen.getByText("History 11")).toBeInTheDocument();
    expect(screen.queryByText("History 1", { exact: true })).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Go to next page" }));
    expect(screen.getByText("History 1", { exact: true })).toBeInTheDocument();
    expect(screen.queryByText("History 11", { exact: true })).not.toBeInTheDocument();
  });

  it("links superseded history entries to their replacement details", async () => {
    const replacementRequest: StaffRoleAccessRequestResponse = {
      ...accessRequest,
      id: 43,
      requesterDisplayName: "Replacement Requester",
      submittedAt: "2026-01-02T10:00:00Z",
    };
    const supersededRequest: StaffRoleAccessRequestResponse = {
      ...accessRequest,
      id: 42,
      status: "STALE",
      decisionReason: "Superseded by a newer role assignment request",
      supersededByRequestId: replacementRequest.id,
    };
    accessRequestsMock.mockResolvedValue([replacementRequest, supersededRequest]);
    const user = userEvent.setup();
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <StaffRoleAccessRequestsPage />
      </QueryClientProvider>,
    );

    await screen.findByText("Target Staff · target@example.test");
    await user.click(screen.getByRole("tab", { name: /^History/ }));

    expect(await screen.findByText("Superseded")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "View details" }))
      .toHaveAttribute("href", "/staff-role-access-requests/42");
  });

  it("shows a request on its details page and follows its replacement", async () => {
    const replacementRequest: StaffRoleAccessRequestResponse = {
      ...accessRequest,
      id: 43,
      targetDisplayName: "Replacement Target",
      requesterDisplayName: "Replacement Requester",
      status: "REJECTED",
      submittedAt: "2026-01-02T10:00:00Z",
    };
    const supersededRequest: StaffRoleAccessRequestResponse = {
      ...accessRequest,
      id: 42,
      status: "STALE",
      decisionReason: "Superseded by a newer role assignment request",
      supersededByRequestId: replacementRequest.id,
    };
    accessRequestsMock.mockResolvedValue([supersededRequest, replacementRequest]);
    const user = userEvent.setup();
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    testingRender(
      <QueryClientProvider client={client}>
        <MemoryRouter initialEntries={["/staff-role-access-requests/42"]}>
          <Routes>
            <Route
              path="/staff-role-access-requests/:requestId"
              element={<StaffRoleAccessRequestDetailsPage />}
            />
            <Route path="/staff-role-access-requests" element={<div>History list page</div>} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    expect(await screen.findByRole("heading", { name: "Request details" })).toBeInTheDocument();
    expect(await screen.findByText(/replaced by a newer role assignment request from Replacement Requester/))
      .toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "View permission details" }));
    expect(screen.getByText("FINANCE_DEPOSIT_APPROVE")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "View newer request" }));

    expect(await screen.findByText("Replacement Target")).toBeInTheDocument();
    await user.click(screen.getByRole("link", { name: "Back to history" }));
    expect(await screen.findByText("History list page")).toBeInTheDocument();
  });

});
