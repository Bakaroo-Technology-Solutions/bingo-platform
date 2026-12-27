import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  act,
  cleanup,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { AdminUsersPage } from "./AdminUsersPage";
import { AdminUserReviewPage } from "./AdminUserReviewPage";
import i18n from "../../i18n";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { clearSession, writeSession } from "../../api/session";

const adminUsersMock = vi.fn();
const adminUserDetailMock = vi.fn();
const resendAdminUserActivationMock = vi.fn();
const resetAdminUserPasswordMock = vi.fn();
const createAdminUserMock = vi.fn();
const updateAdminUserMock = vi.fn();
const staffRolesMock = vi.fn();
const staffPermissionsMock = vi.fn();
const staffRoleAssignmentReasonsMock = vi.fn();
const assignAdminUserStaffRolesMock = vi.fn();

vi.mock("../../api/admin", () => ({
  adminUsers: (...args: unknown[]) => adminUsersMock(...args),
  adminUserDetail: (...args: unknown[]) => adminUserDetailMock(...args),
  resendAdminUserActivation: (...args: unknown[]) =>
    resendAdminUserActivationMock(...args),
  resetAdminUserPassword: (...args: unknown[]) =>
    resetAdminUserPasswordMock(...args),
  createAdminUser: (...args: unknown[]) => createAdminUserMock(...args),
  updateAdminUser: (...args: unknown[]) => updateAdminUserMock(...args),
  staffRoles: (...args: unknown[]) => staffRolesMock(...args),
  staffPermissions: (...args: unknown[]) => staffPermissionsMock(...args),
  staffRoleAssignmentReasons: (...args: unknown[]) => staffRoleAssignmentReasonsMock(...args),
  assignAdminUserStaffRoles: (...args: unknown[]) =>
    assignAdminUserStaffRolesMock(...args),
}));

function createWrapper(initialEntry = "/admin-users") {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: {
        retry: false,
      },
    },
  });

  return function Wrapper({ children }: { children: React.ReactNode }) {
    return (
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[initialEntry]}>
          <Routes>
            <Route path="/admin-users" element={children} />
            <Route path="/admin-users/new" element={children} />
            <Route
              path="/admin-users/:userId"
              element={<AdminUserReviewPage />}
            />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>
    );
  };
}

describe("AdminUsersPage", () => {
  afterEach(() => {
    cleanup();
    clearSession();
  });

  beforeEach(async () => {
    vi.clearAllMocks();
    staffRolesMock.mockResolvedValue([]);
    staffPermissionsMock.mockResolvedValue([]);
    staffRoleAssignmentReasonsMock.mockResolvedValue([
      {
        code: "NEW_STAFF_ONBOARDING",
        labelEn: "New staff onboarding",
        labelAm: "ለአዲስ ሠራተኛ ሥራ ማስጀመር",
      },
      {
        code: "OTHER",
        labelEn: "Other",
        labelAm: "ሌላ",
      },
    ]);
    await i18n.changeLanguage("en");
    writeSession({
      accessToken: "admin-users-test-token",
      tokenType: "Bearer",
      user: {
        id: 1000,
        displayName: "System Admin",
        email: "admin@example.invalid",
        phoneNumber: null,
        roles: [],
        identityType: "STAFF" as const,
        effectivePermissions: [
          "ADMIN_USER_VIEW",
          "ADMIN_USER_CREATE",
          "ADMIN_USER_STATUS_MANAGE",
          "ADMIN_ROLE_ASSIGN",
        ],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });
  });

  it("does not fetch or expose staff account data without view permission", async () => {
    writeSession({
      accessToken: "staff-viewer-token",
      tokenType: "Bearer",
      user: {
        id: 2,
        displayName: "Staff Viewer",
        email: null,
        phoneNumber: null,
        roles: [],
        identityType: "STAFF",
        effectivePermissions: [],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });

    render(<AdminUsersPage />, { wrapper: createWrapper() });

    await waitFor(() => expect(adminUsersMock).not.toHaveBeenCalled());
    expect(screen.queryByRole("button", { name: "Create admin user" })).not.toBeInTheDocument();
    expect(screen.queryByText("Alice Admin")).not.toBeInTheDocument();
  });

  it("renders admin users and creates a new one", async () => {
    adminUsersMock.mockResolvedValue({
      content: [
        {
          id: 1,
          displayName: "Alice Admin",
          email: "alice@bingo.local",
          phoneNumber: "251911000001",
          roles: [],
          identityType: "STAFF" as const,
          staffRoles: ["SYSTEM_ADMIN"],
          effectivePermissions: [],
          securityTokenVersion: 0,
          status: "ACTIVE",
          createdAt: "2026-01-01T00:00:00.000Z",
          updatedAt: "2026-01-02T00:00:00.000Z",
          createdByDisplayName: "Platform Owner",
          updatedByDisplayName: "Operations Admin",
        },
      ],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
      first: true,
      last: true,
    });
    createAdminUserMock.mockResolvedValue({});

    const user = userEvent.setup();
    render(<AdminUsersPage />, { wrapper: createWrapper() });

    expect(await screen.findByText("Alice Admin")).toBeInTheDocument();
    expect(
      screen.queryByRole("heading", { name: "Admin users" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByText("This page manages ADMIN and SUPPORT accounts only."),
    ).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Alice Admin" })).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Create admin user" }));
    expect(
      await screen.findByRole("heading", { name: "Create admin user" }),
    ).toBeInTheDocument();
    expect(screen.queryByLabelText("Status")).not.toBeInTheDocument();
    await user.type(
      screen.getByRole("textbox", { name: /display name/i }),
      "New Admin",
    );
    await user.type(
      screen.getByRole("textbox", { name: /email/i }),
      "new@bingo.local",
    );
    await user.type(
      screen.getByRole("textbox", { name: /phone number/i }),
      "0925636541",
    );
    await user.click(screen.getByRole("button", { name: "Create admin user" }));

    await waitFor(() => {
      expect(createAdminUserMock).toHaveBeenCalledWith({
        displayName: "New Admin",
        email: "new@bingo.local",
        phoneNumber: "0925636541",
        status: "PENDING",
      });
    });
  }, 20000);

  it("explains that the activation link follows initial role provisioning in English and Amharic", async () => {
    adminUsersMock.mockResolvedValue({
      content: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    });

    const user = userEvent.setup();
    render(<AdminUsersPage />, { wrapper: createWrapper() });
    await user.click(
      await screen.findByRole("button", { name: "Create admin user" }),
    );

    expect(
      await screen.findByRole("heading", { name: "Account information" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("complementary", { name: "Staff onboarding" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("heading", { name: "Assign staff roles" }),
    ).toBeInTheDocument();
    const englishMessage =
      "The account stays pending until its initial staff roles are assigned and any required independent approvals are complete. Then an activation link will be emailed to the user.";
    expect(await screen.findByText(englishMessage)).toBeInTheDocument();

    await act(async () => {
      await i18n.changeLanguage("am");
    });
    expect(
      screen.getByRole("heading", { name: "የመለያ መረጃ" }),
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        "የመጀመሪያ የሰራተኛ ሚናዎች እስኪመደቡና የሚያስፈልጉ ገለልተኛ ማጽደቆች እስኪጠናቀቁ ድረስ መለያው በመጠባበቅ ላይ ይቆያል። ከዚያ የማግበሪያ ማገናኛ ለተጠቃሚው በኢሜይል ይላካል።",
      ),
    ).toBeInTheDocument();
    await act(async () => {
      await i18n.changeLanguage("ti");
    });
    expect(
      screen.getByRole("heading", { name: "ሓበሬታ ሕሳብ" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("heading", { name: "ተራታት ሰራሕተኛ መድብ" }),
    ).toBeInTheDocument();
  });

  it("rejects empty and invalid create-form values without calling a mutation", async () => {
    adminUsersMock.mockResolvedValue({
      content: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    });

    const user = userEvent.setup();
    render(<AdminUsersPage />, { wrapper: createWrapper() });
    await user.click(
      await screen.findByRole("button", { name: "Create admin user" }),
    );
    await screen.findByRole("heading", { name: "Create admin user" });
    const submit = screen.getByRole("button", { name: "Create admin user" });

    await user.click(submit);
    await screen.findByText("Enter a display name.");

    await user.type(
      screen.getByRole("textbox", { name: /display name/i }),
      "New Admin",
    );
    await user.type(
      screen.getByRole("textbox", { name: /^email$/i }),
      "not-an-email",
    );
    await user.type(
      screen.getByRole("textbox", { name: /phone number/i }),
      "123456789",
    );
    await user.click(submit);
    await screen.findByText("Enter a valid email address.");

    await user.clear(screen.getByRole("textbox", { name: /^email$/i }));
    await user.type(
      screen.getByRole("textbox", { name: /^email$/i }),
      "new@bingo.local",
    );
    await user.click(submit);
    expect(screen.getByText("Enter exactly 10 digits.")).toBeInTheDocument();
    await act(async () => {
      await i18n.changeLanguage("am");
    });
    expect(screen.getByText("በትክክል 10 አሃዞች ያስገቡ።")).toBeInTheDocument();
    expect(createAdminUserMock).not.toHaveBeenCalled();
    expect(updateAdminUserMock).not.toHaveBeenCalled();
  });

  it("edits name, phone, and status in place on the review page", async () => {
    const adminUser = {
      id: 1,
      displayName: "Alice Admin",
      email: "alice@bingo.local",
      phoneNumber: "251911000001",
      roles: [],
      status: "ACTIVE",
      createdAt: "2026-01-01T00:00:00.000Z",
      updatedAt: "2026-01-02T00:00:00.000Z",
      createdByDisplayName: "Platform Owner",
      updatedByDisplayName: "Operations Admin",
      passwordResetEmailStatus: "FAILED" as const,
      passwordResetEmailStatusUpdatedAt: "2026-01-03T00:00:00.000Z",
    };
    const updatedUser = {
      ...adminUser,
      displayName: "Alice Admin Updated",
      phoneNumber: "251911000002",
      status: "SUSPENDED",
      updatedAt: "2026-01-04T00:00:00.000Z",
    };
    adminUsersMock.mockResolvedValue({
      content: [adminUser],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
      first: true,
      last: true,
    });
    adminUserDetailMock.mockResolvedValue(adminUser);
    updateAdminUserMock.mockResolvedValue(updatedUser);

    const user = userEvent.setup();
    render(<AdminUsersPage />, { wrapper: createWrapper() });

    expect(await screen.findByText("Alice Admin")).toBeInTheDocument();
    await user.click(await screen.findByRole("link", { name: "Alice Admin" }));
    expect(
      await screen.findByRole("heading", { name: "Review admin user" }),
    ).toBeInTheDocument();
    expect(adminUserDetailMock).toHaveBeenCalledWith(1);
    expect(screen.queryByRole("button", { name: "Edit" })).not.toBeInTheDocument();
    const accountDetails = screen.getByRole("region", {
      name: "Account details",
    });
    const accountInformation = screen.getByRole("region", {
      name: "Account information",
    });
    expect(within(accountInformation).getByText("Platform Owner")).toBeInTheDocument();
    expect(within(accountInformation).getByText("Operations Admin")).toBeInTheDocument();
    expect(
      within(accountInformation).getByText(
        formatEthiopianDateTime("2026-01-01T00:00:00.000Z"),
      ),
    ).toBeInTheDocument();
    expect(
      within(accountInformation).getByText(
        formatEthiopianDateTime("2026-01-02T00:00:00.000Z"),
      ),
    ).toBeInTheDocument();
    const accountActivity = screen.getByRole("region", {
      name: "Account activity",
    });
    expect(within(accountActivity).getByText("Password reset email status")).toBeInTheDocument();
    expect(within(accountActivity).getByText("Failed to send")).toBeInTheDocument();
    expect(
      within(accountActivity).getByText("Password reset email status date"),
    ).toBeInTheDocument();
    expect(
      within(accountActivity).getByText(
        formatEthiopianDateTime("2026-01-03T00:00:00.000Z"),
      ),
    ).toBeInTheDocument();
    expect(
      within(accountActivity).queryByText(/Activation email status:/),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Save changes" }),
    ).not.toBeInTheDocument();

    await user.click(within(accountDetails).getByRole("button", { name: "Edit details" }));
    const nameField = within(accountDetails).getByRole("textbox", {
      name: "Display name",
    });
    const phoneField = within(accountDetails).getByRole("textbox", {
      name: "Phone number (optional)",
    });
    const statusField = within(accountDetails).getByRole("combobox", {
      name: "Status",
    });
    expect(
      within(accountDetails).getByText("Status", { selector: "label" }),
    ).toHaveAttribute("data-shrink", "true");
    await user.clear(nameField);
    await user.type(nameField, "Discarded Name");
    await user.clear(phoneField);
    await user.type(phoneField, "0911000003");
    await user.click(statusField);
    const activeStatusOptions = screen.getByRole("listbox");
    expect(within(activeStatusOptions).getAllByRole("option")).toHaveLength(1);
    expect(
      within(activeStatusOptions).getByRole("option", { name: "Suspended" }),
    ).toBeInTheDocument();
    await user.click(await screen.findByRole("option", { name: "Suspended" }));
    await user.click(screen.getByRole("button", { name: "Cancel" }));
    expect(within(accountDetails).getByText("Alice Admin")).toBeInTheDocument();
    expect(within(accountDetails).getByText("0911000001")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Save changes" }),
    ).not.toBeInTheDocument();

    await user.click(within(accountDetails).getByRole("button", { name: "Edit details" }));
    const updatedNameField = within(accountDetails).getByRole("textbox", {
      name: "Display name",
    });
    const updatedPhoneField = within(accountDetails).getByRole("textbox", {
      name: "Phone number (optional)",
    });
    const updatedStatusField = within(accountDetails).getByRole("combobox", {
      name: "Status",
    });
    await user.clear(updatedNameField);
    await user.type(updatedNameField, "Alice Admin Updated");
    await user.clear(updatedPhoneField);
    await user.type(updatedPhoneField, "0911000002");
    await user.click(updatedStatusField);
    expect(within(screen.getByRole("listbox")).getAllByRole("option")).toHaveLength(1);
    await user.click(await screen.findByRole("option", { name: "Suspended" }));
    await user.click(screen.getByRole("button", { name: "Save changes" }));

    await waitFor(() => {
      expect(updateAdminUserMock).toHaveBeenCalledWith(1, {
        displayName: "Alice Admin Updated",
        email: "alice@bingo.local",
        phoneNumber: "0911000002",
        status: "SUSPENDED",
      });
    });
    expect(await screen.findByText("Admin user updated.")).toBeInTheDocument();
  });

  it("only offers Active as a transition from Suspended", async () => {
    const suspendedUser = {
      id: 9,
      displayName: "Suspended Admin",
      email: "suspended@bingo.local",
      phoneNumber: null,
      roles: [],
      status: "SUSPENDED",
      createdAt: "2026-01-01T00:00:00.000Z",
      updatedAt: "2026-01-02T00:00:00.000Z",
    };
    adminUserDetailMock.mockResolvedValue(suspendedUser);
    updateAdminUserMock.mockResolvedValue({
      ...suspendedUser,
      status: "ACTIVE",
    });
    const user = userEvent.setup();

    render(<AdminUsersPage />, {
      wrapper: createWrapper("/admin-users/9"),
    });
    await user.click(await screen.findByRole("button", { name: "Edit details" }));
    const statusField = await screen.findByRole("combobox", { name: "Status" });
    expect(statusField).toHaveTextContent("Suspended");
    await user.click(statusField);

    const availableOptions = within(screen.getByRole("listbox")).getAllByRole(
      "option",
    );
    expect(availableOptions).toHaveLength(1);
    expect(availableOptions[0]).toHaveTextContent("Active");
    await user.click(availableOptions[0]);
    await user.click(screen.getByRole("button", { name: "Save changes" }));

    await waitFor(() => {
      expect(updateAdminUserMock).toHaveBeenCalledWith(
        9,
        expect.objectContaining({ status: "ACTIVE" }),
      );
    });
  });

  it("loads the editable details directly without router state", async () => {
    adminUserDetailMock.mockResolvedValue({
      id: 8,
      displayName: "Direct Admin",
      email: "direct@bingo.local",
      phoneNumber: null,
      roles: [],
      status: "ACTIVE",
      createdAt: "2026-01-01T00:00:00.000Z",
      updatedAt: "2026-01-02T00:00:00.000Z",
      lastLoginAt: "2026-01-03T00:00:00.000Z",
    });

    render(<AdminUsersPage />, {
      wrapper: createWrapper("/admin-users/8"),
    });

    const user = userEvent.setup();
    expect(await screen.findByRole("heading", { name: "Review admin user" })).toBeInTheDocument();
    await user.click(await screen.findByRole("button", { name: "Edit details" }));
    expect(await screen.findByRole("textbox", { name: "Display name" })).toHaveValue("Direct Admin");
    expect(adminUserDetailMock).toHaveBeenCalledWith(8);
    const accountInformation = screen.getByRole("region", {
      name: "Account information",
    });
    expect(within(accountInformation).getByText("Last login")).toBeInTheDocument();
    expect(
      within(accountInformation).getByText(
        formatEthiopianDateTime("2026-01-03T00:00:00.000Z"),
      ),
    ).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Edit" })).not.toBeInTheDocument();
  });

  it("shows activation email activity on the review page for pending accounts", async () => {
    const pendingAdmin = {
      id: 2,
      displayName: "Pending Admin",
      email: "pending@bingo.local",
      phoneNumber: null,
      roles: [],
      identityType: "STAFF" as const,
      onboardingState: "READY_FOR_ACTIVATION" as const,
      status: "PENDING",
      createdAt: "2026-01-01T00:00:00.000Z",
      updatedAt: "2026-01-02T00:00:00.000Z",
      activationEmailStatus: "SENT" as const,
      activationEmailStatusUpdatedAt: "2026-01-02T00:00:00.000Z",
      activationEmailSentAt: "2026-01-02T00:00:00.000Z",
    };
    adminUsersMock.mockResolvedValue({
      content: [pendingAdmin],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
      first: true,
      last: true,
    });
    adminUserDetailMock.mockResolvedValue(pendingAdmin);

    const user = userEvent.setup();
    render(<AdminUsersPage />, { wrapper: createWrapper() });
    await user.click(await screen.findByRole("link", { name: "Pending Admin" }));

    expect(await screen.findByText(/Ready for activation/)).toBeInTheDocument();
    const accountActivity = await screen.findByRole("region", {
      name: "Account activity",
    });
    expect(within(accountActivity).getByText("Activation email status")).toBeInTheDocument();
    expect(within(accountActivity).getByText("Sent successfully")).toBeInTheDocument();
    expect(
      within(accountActivity).getByText("Activation email last sent"),
    ).toBeInTheDocument();
    expect(
      within(accountActivity).queryByText(/Password reset email status:/),
    ).not.toBeInTheDocument();

    resendAdminUserActivationMock.mockResolvedValue(undefined);
    await user.click(
      screen.getByRole("button", {
        name: "Resend activation email",
      }),
    );
    expect(
      await screen.findByRole("dialog", { name: "Resend activation email?" }),
    ).toBeInTheDocument();
    await user.click(
      screen.getByRole("button", { name: "Send activation email" }),
    );
    await waitFor(() => {
      expect(resendAdminUserActivationMock).toHaveBeenCalledWith(2);
    });
    expect(await screen.findByText("Activation email queued.")).toBeInTheDocument();
  });

  it("sends a password reset link from the active account details page", async () => {
    adminUserDetailMock.mockResolvedValue({
      id: 5,
      displayName: "Active Admin",
      email: "active@bingo.local",
      phoneNumber: null,
      roles: [],
      status: "ACTIVE",
      createdAt: "2026-01-01T00:00:00.000Z",
      updatedAt: "2026-01-02T00:00:00.000Z",
      passwordResetEmailStatus: "NOT_REQUESTED",
    });
    resetAdminUserPasswordMock.mockResolvedValue(undefined);
    const user = userEvent.setup();

    render(<AdminUsersPage />, {
      wrapper: createWrapper("/admin-users/5"),
    });
    await user.click(
      await screen.findByRole("button", { name: "Reset password" }),
    );
    expect(
      await screen.findByRole("dialog", { name: "Send password reset link?" }),
    ).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Send reset link" }));

    await waitFor(() => {
      expect(resetAdminUserPasswordMock).toHaveBeenCalledWith(5);
    });
    expect(
      await screen.findByText(
        "Password reset email queued. The user must reset their password before signing in.",
      ),
    ).toBeInTheDocument();
  });

  it("keeps unsaved create values when editing continues and returns to the list after discard", async () => {
    adminUsersMock.mockResolvedValue({
      content: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    });
    const user = userEvent.setup();
    render(<AdminUsersPage />, { wrapper: createWrapper() });
    await user.click(
      await screen.findByRole("button", { name: "Create admin user" }),
    );
    const nameField = screen.getByRole("textbox", { name: /display name/i });
    await user.type(nameField, "Draft account");
    await user.click(screen.getAllByRole("button", { name: "Cancel" })[0]);
    const discardDialog = screen.getByRole("dialog", {
      name: "Discard unsaved changes?",
    });
    await user.click(
      within(discardDialog).getByRole("button", { name: "Keep editing" }),
    );
    expect(
      await screen.findByRole("textbox", { name: /display name/i }),
    ).toHaveValue("Draft account");
    await user.click(screen.getAllByRole("button", { name: "Cancel" })[0]);
    await user.click(
      within(
        screen.getByRole("dialog", { name: "Discard unsaved changes?" }),
      ).getByRole("button", { name: "Discard" }),
    );
    expect(
      await screen.findByText("No admin users match the current filters."),
    ).toBeInTheDocument();
  });

  it("shows current staff roles without revoking them", async () => {
    adminUsersMock.mockResolvedValue({
      content: [
        {
          id: 17,
          displayName: "Support QA",
          email: "support@example.invalid",
          phoneNumber: "251911000017",
          staffRoles: [
            "SYSTEM_ADMIN",
            "CUSTOMER_SUPPORT",
            "LEDGER_BACKFILL_PREPARER",
            "LEDGER_BACKFILL_APPROVER",
            "LEDGER_BACKFILL_EXECUTOR",
          ],
          status: "ACTIVE",
          createdAt: "2026-01-01T00:00:00.000Z",
          updatedAt: "2026-01-01T00:00:00.000Z",
        },
      ],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
      first: true,
      last: true,
    });

    render(<AdminUsersPage />, { wrapper: createWrapper() });

    expect(await screen.findByText("Support QA")).toBeInTheDocument();
    expect(screen.getByText("System Administrator")).toBeInTheDocument();
    expect(screen.getByText("Customer Support")).toBeInTheDocument();
    expect(screen.queryByText("LEDGER_BACKFILL_PREPARER")).not.toBeInTheDocument();
    expect(screen.queryByText("LEDGER_BACKFILL_APPROVER")).not.toBeInTheDocument();
    expect(screen.queryByText("LEDGER_BACKFILL_EXECUTOR")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Support QA" })).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: /revoke finance/i }),
    ).not.toBeInTheDocument();
  });

  it("allows immediate role revocation but blocks grants outside delegation scope", async () => {
    const target = {
      id: 25,
      displayName: "Finance Staff",
      email: "finance@example.invalid",
      phoneNumber: "251911000025",
      identityType: "STAFF" as const,
      staffRoles: ["FINANCE_MANAGER", "LEDGER_BACKFILL_PREPARER"],
      effectivePermissions: ["FINANCE_DEPOSIT_CONFIRM"],
      securityTokenVersion: 4,
      status: "ACTIVE",
      createdAt: "2026-01-01T00:00:00.000Z",
      updatedAt: "2026-01-01T00:00:00.000Z",
    };
    adminUserDetailMock.mockResolvedValue(target);
    staffRolesMock.mockResolvedValue([
      {
        roleKey: "SYSTEM_ADMIN",
        displayName: "System Administrator",
        description: "Full staff administration",
        systemProtected: true,
        active: true,
        version: 1,
        permissions: ["ADMIN_ROLE_MANAGE", "ADMIN_ROLE_ASSIGN", "ADMIN_ROLE_VIEW"],
      },
      {
        roleKey: "FINANCE_MANAGER",
        displayName: "Finance Manager",
        description: "Approve finance operations",
        systemProtected: false,
        active: true,
        version: 1,
        permissions: ["FINANCE_DEPOSIT_CONFIRM"],
      },
      {
        roleKey: "LEDGER_BACKFILL_PREPARER",
        displayName: "Ledger Backfill Preparer",
        description: "Retired",
        systemProtected: false,
        active: false,
        version: 1,
        permissions: ["FINANCE_LEDGER_BACKFILL_PREPARE"],
      },
    ]);
    staffPermissionsMock.mockResolvedValue([
      { key: "ADMIN_ROLE_MANAGE", domain: "Administration", description: "Manage roles", sensitive: true, delegable: false },
      { key: "ADMIN_ROLE_ASSIGN", domain: "Administration", description: "Assign roles", sensitive: true, delegable: true },
      { key: "ADMIN_ROLE_VIEW", domain: "Administration", description: "View roles", sensitive: false, delegable: false },
      { key: "FINANCE_DEPOSIT_CONFIRM", domain: "Finance", description: "Confirm deposits", sensitive: true, delegable: false },
    ]);
    assignAdminUserStaffRolesMock.mockResolvedValue({
      userId: 25,
      staffRoles: [],
      effectivePermissions: [],
      securityTokenVersion: 5,
      accessRequestId: null,
      accessRequestStatus: null,
    });

    writeSession({
      accessToken: "test-token",
      tokenType: "Bearer",
      user: {
        id: 10,
        displayName: "Role Manager",
        email: "manager@example.invalid",
        phoneNumber: null,
        roles: [],
        identityType: "STAFF",
        effectivePermissions: ["ADMIN_ROLE_ASSIGN"],
        status: "ACTIVE",
        createdAt: "2026-01-01T00:00:00.000Z",
        updatedAt: "2026-01-01T00:00:00.000Z",
      },
    });

    const user = userEvent.setup();
    render(<AdminUsersPage />, { wrapper: createWrapper("/admin-users/25") });
    await user.click(await screen.findByRole("button", { name: "Manage roles" }));
    expect(screen.getAllByText("Effective permissions are inherited from all assigned active staff roles."))
      .not.toHaveLength(0);
    expect(screen.queryByText("Direct ledger permissions")).not.toBeInTheDocument();
    const systemAdminCheckbox = await screen.findByRole("checkbox", { name: /System Administrator/ });
    const financeCheckbox = screen.getByRole("checkbox", { name: /Finance Manager/ });
    expect(systemAdminCheckbox).toBeDisabled();
    expect(financeCheckbox).toBeChecked();
    expect(financeCheckbox).toBeEnabled();
    expect(screen.queryByRole("checkbox", { name: /Ledger Backfill Preparer/ })).not.toBeInTheDocument();
    expect(screen.queryByText("LEDGER_BACKFILL_PREPARER")).not.toBeInTheDocument();

    await user.click(financeCheckbox);
    await user.click(screen.getByRole("combobox", { name: "Reason for role assignment" }));
    await user.click(screen.getByRole("option", { name: "New staff onboarding" }));
    await user.click(screen.getByRole("button", { name: "Save staff roles" }));
    expect(screen.getByRole("heading", { name: "Replace pending role request?" })).toBeInTheDocument();
    expect(assignAdminUserStaffRolesMock).not.toHaveBeenCalled();
    await user.click(screen.getByRole("button", { name: "Go back" }));
    expect(assignAdminUserStaffRolesMock).not.toHaveBeenCalled();
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    await user.click(screen.getByRole("button", { name: "Save staff roles" }));
    await user.click(screen.getByRole("button", { name: "Continue" }));

    await waitFor(() => expect(assignAdminUserStaffRolesMock).toHaveBeenCalledWith(25, {
      roleKeys: [],
      expectedSecurityTokenVersion: 4,
      reasonCode: "NEW_STAFF_ONBOARDING",
      reasonDetails: null,
    }));
  });

  it("allows a delegated manager to provision roles while a staff account is pending", async () => {
    const target = {
      id: 26,
      displayName: "Pending Support",
      email: "pending-support@example.invalid",
      phoneNumber: null,
      identityType: "STAFF" as const,
      staffRoles: [],
      effectivePermissions: [],
      securityTokenVersion: 1,
      status: "PENDING",
      createdAt: "2026-01-01T00:00:00.000Z",
      updatedAt: "2026-01-01T00:00:00.000Z",
    };
    adminUserDetailMock.mockResolvedValue(target);
    staffRolesMock.mockResolvedValue([{
      roleKey: "CUSTOMER_SUPPORT",
      displayName: "Customer Support",
      description: "Handle support tickets",
      systemProtected: false,
      active: true,
      version: 1,
      permissions: ["SUPPORT_TICKET_VIEW"],
    }]);
    staffPermissionsMock.mockResolvedValue([{
      key: "SUPPORT_TICKET_VIEW",
      domain: "Support",
      description: "View support tickets",
      sensitive: false,
      delegable: true,
    }]);
    assignAdminUserStaffRolesMock.mockResolvedValue({
      userId: 26,
      staffRoles: ["CUSTOMER_SUPPORT"],
      effectivePermissions: ["SUPPORT_TICKET_VIEW"],
      securityTokenVersion: 2,
      accessRequestId: null,
      accessRequestStatus: null,
    });

    const user = userEvent.setup();
    render(<AdminUsersPage />, { wrapper: createWrapper("/admin-users/26") });
    expect(await screen.findByText("Assign an initial staff role before this user activates their account."))
      .toBeInTheDocument();
    await user.click(await screen.findByRole("button", { name: "Manage roles" }));
    await user.click(await screen.findByRole("checkbox", { name: /Customer Support/ }));
    const saveRolesButton = screen.getByRole("button", { name: "Save staff roles" });
    expect(saveRolesButton).toBeDisabled();
    expect(screen.getByText("Select a reason to enable saving."))
      .toBeInTheDocument();
    await user.click(screen.getByRole("combobox", { name: "Reason for role assignment" }));
    await user.click(screen.getByRole("option", { name: "New staff onboarding" }));
    expect(saveRolesButton).toBeEnabled();
    await user.click(saveRolesButton);
    await user.click(screen.getByRole("button", { name: "Continue" }));

    await waitFor(() => expect(assignAdminUserStaffRolesMock).toHaveBeenCalledWith(26, {
      roleKeys: ["CUSTOMER_SUPPORT"],
      expectedSecurityTokenVersion: 1,
      reasonCode: "NEW_STAFF_ONBOARDING",
      reasonDetails: null,
    }));
  });

  it("requires additional details for Other and uses the server-provided Amharic labels", async () => {
    const target = {
      id: 27,
      displayName: "Other Reason Staff",
      email: "other-reason@example.invalid",
      phoneNumber: null,
      identityType: "STAFF" as const,
      staffRoles: [],
      effectivePermissions: [],
      securityTokenVersion: 0,
      status: "ACTIVE",
      createdAt: "2026-01-01T00:00:00.000Z",
      updatedAt: "2026-01-01T00:00:00.000Z",
    };
    adminUserDetailMock.mockResolvedValue(target);
    staffRolesMock.mockResolvedValue([{
      roleKey: "CUSTOMER_SUPPORT",
      displayName: "Customer Support",
      description: "Handle support tickets",
      systemProtected: false,
      active: true,
      version: 1,
      permissions: ["SUPPORT_TICKET_VIEW"],
    }]);
    staffPermissionsMock.mockResolvedValue([{
      key: "SUPPORT_TICKET_VIEW",
      domain: "Support",
      description: "View support tickets",
      sensitive: false,
      delegable: true,
    }]);
    assignAdminUserStaffRolesMock.mockResolvedValue({
      userId: 27,
      staffRoles: ["CUSTOMER_SUPPORT"],
      effectivePermissions: ["SUPPORT_TICKET_VIEW"],
      securityTokenVersion: 1,
      accessRequestId: null,
      accessRequestStatus: null,
    });

    const user = userEvent.setup();
    render(<AdminUsersPage />, { wrapper: createWrapper("/admin-users/27") });
    await user.click(await screen.findByRole("button", { name: "Manage roles" }));
    await user.click(await screen.findByRole("checkbox", { name: /Customer Support/ }));
    await user.click(screen.getByRole("combobox", { name: "Reason for role assignment" }));
    await user.click(screen.getByRole("option", { name: "Other" }));

    const saveButton = screen.getByRole("button", { name: "Save staff roles" });
    expect(saveButton).toBeDisabled();
    expect(screen.getByText("Additional details are required when Other is selected."))
      .toBeInTheDocument();

    await act(async () => {
      await i18n.changeLanguage("am");
    });
    await user.click(screen.getByRole("combobox", { name: "የሚና ምደባ ምክንያት" }));
    expect(screen.getByRole("option", { name: "ለአዲስ ሠራተኛ ሥራ ማስጀመር" }))
      .toBeInTheDocument();
    await user.keyboard("{Escape}");
    await act(async () => {
      await i18n.changeLanguage("en");
    });

    await user.type(
      screen.getByRole("textbox", { name: "Additional details" }),
      "  Temporary operational coverage  ",
    );
    expect(saveButton).toBeEnabled();
    await user.click(saveButton);
    await user.click(screen.getByRole("button", { name: "Continue" }));
    await waitFor(() => expect(assignAdminUserStaffRolesMock).toHaveBeenCalledWith(27, {
      roleKeys: ["CUSTOMER_SUPPORT"],
      expectedSecurityTokenVersion: 0,
      reasonCode: "OTHER",
      reasonDetails: "Temporary operational coverage",
    }));
  });

  it("switches operational labels and display-only statuses without changing API values", async () => {
    adminUsersMock.mockResolvedValue({
      content: [
        {
          id: 1,
          displayName: "Alice Admin",
          email: "alice@bingo.local",
          phoneNumber: "251911000001",
          roles: [],
          status: "ACTIVE",
          createdAt: "2026-01-01T00:00:00.000Z",
          updatedAt: "2026-01-01T00:00:00.000Z",
        },
      ],
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
      first: true,
      last: true,
    });

    render(<AdminUsersPage />, { wrapper: createWrapper() });
    expect(await screen.findByText("Alice Admin")).toBeInTheDocument();
    expect(
      screen.queryByRole("heading", { name: "Admin users" }),
    ).not.toBeInTheDocument();

    await act(async () => {
      await i18n.changeLanguage("am");
    });

    expect(
      screen.queryByRole("heading", { name: "የአስተዳዳሪ ተጠቃሚዎች" }),
    ).not.toBeInTheDocument();
    expect(screen.getAllByText("ንቁ")[0]).toBeInTheDocument();
    expect(screen.getAllByText("Alice Admin")[0]).toBeInTheDocument();
    expect(adminUsersMock).toHaveBeenCalledWith(0, 20, "", "");
  });
});
