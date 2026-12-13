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

const adminUsersMock = vi.fn();
const adminUserDetailMock = vi.fn();
const createAdminUserMock = vi.fn();
const updateAdminUserMock = vi.fn();

vi.mock("../../api/admin", () => ({
  adminUsers: (...args: unknown[]) => adminUsersMock(...args),
  adminUserDetail: (...args: unknown[]) => adminUserDetailMock(...args),
  createAdminUser: (...args: unknown[]) => createAdminUserMock(...args),
  updateAdminUser: (...args: unknown[]) => updateAdminUserMock(...args),
}));

function createWrapper() {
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
        <MemoryRouter initialEntries={["/admin-users"]}>
          <Routes>
            <Route path="/admin-users" element={children} />
            <Route path="/admin-users/new" element={children} />
            <Route
              path="/admin-users/:userId"
              element={<AdminUserReviewPage />}
            />
            <Route path="/admin-users/:userId/edit" element={children} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>
    );
  };
}

describe("AdminUsersPage", () => {
  afterEach(cleanup);

  beforeEach(async () => {
    vi.clearAllMocks();
    await i18n.changeLanguage("en");
  });

  it("renders admin users and creates a new one", async () => {
    adminUsersMock.mockResolvedValue({
      content: [
        {
          id: 1,
          displayName: "Alice Admin",
          email: "alice@bingo.local",
          phoneNumber: "251911000001",
          roles: ["ADMIN"],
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
    expect(screen.getByRole("button", { name: "Review" })).toBeInTheDocument();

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
        roles: ["ADMIN"],
      });
    });
  }, 20000);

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

  it("opens the edit details route and saves changes", async () => {
    const adminUser = {
      id: 1,
      displayName: "Alice Admin",
      email: "alice@bingo.local",
      phoneNumber: "251911000001",
      roles: ["ADMIN", "SUPPORT"],
      status: "ACTIVE",
      createdAt: "2026-01-01T00:00:00.000Z",
      updatedAt: "2026-01-02T00:00:00.000Z",
      createdByDisplayName: "Platform Owner",
      updatedByDisplayName: "Operations Admin",
      passwordResetEmailStatus: "FAILED" as const,
      passwordResetEmailStatusUpdatedAt: "2026-01-03T00:00:00.000Z",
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
    updateAdminUserMock.mockResolvedValue({});

    const user = userEvent.setup();
    render(<AdminUsersPage />, { wrapper: createWrapper() });

    expect(await screen.findByText("Alice Admin")).toBeInTheDocument();
    await user.click(await screen.findByRole("button", { name: "Review" }));
    expect(
      await screen.findByRole("heading", { name: "Review admin user" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("region", { name: "Account details" }),
    ).toHaveTextContent("Alice Admin");
    await user.click(screen.getByRole("button", { name: "Edit" }));
    expect(
      await screen.findByRole("heading", { name: "Edit admin user" }),
    ).toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: /phone number/i })).toHaveValue(
      "0911000001",
    );
    const accountActivity = screen.getByRole("region", {
      name: "Account activity",
    });
    expect(
      within(accountActivity).getByText(
        /Password reset email status: Failed to send/,
      ),
    ).toBeInTheDocument();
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
      within(accountActivity).getByText("Platform Owner"),
    ).toBeInTheDocument();
    expect(
      within(accountActivity).getByText("Operations Admin"),
    ).toBeInTheDocument();
    expect(
      within(accountActivity).getByText(
        formatEthiopianDateTime("2026-01-01T00:00:00.000Z"),
      ),
    ).toBeInTheDocument();
    expect(
      within(accountActivity).getByText(
        formatEthiopianDateTime("2026-01-02T00:00:00.000Z"),
      ),
    ).toBeInTheDocument();
    const saveButton = screen.getByRole("button", { name: "Save changes" });
    expect(saveButton).toBeDisabled();

    const nameField = screen.getByRole("textbox", { name: /display name/i });
    await user.clear(nameField);
    await user.type(nameField, "Alice Administrator");
    expect(saveButton).toBeEnabled();
    await user.clear(nameField);
    await user.type(nameField, "Alice Admin");
    expect(saveButton).toBeDisabled();
    await user.clear(nameField);
    await user.type(nameField, "Alice Admin Updated");
    await user.click(saveButton);

    await waitFor(() => {
      expect(updateAdminUserMock).toHaveBeenCalledWith(1, {
        displayName: "Alice Admin Updated",
        email: "alice@bingo.local",
        phoneNumber: "0911000001",
        status: "ACTIVE",
        roles: ["ADMIN", "SUPPORT"],
      });
    });
  });

  it("shows activation email activity on the review page for pending accounts", async () => {
    const pendingAdmin = {
      id: 2,
      displayName: "Pending Admin",
      email: "pending@bingo.local",
      phoneNumber: null,
      roles: ["ADMIN"],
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
    await user.click(await screen.findByRole("button", { name: "Review" }));

    const accountActivity = await screen.findByRole("region", {
      name: "Account activity",
    });
    expect(
      within(accountActivity).getByText(
        /Activation email status: Sent successfully/,
      ),
    ).toBeInTheDocument();
    expect(
      within(accountActivity).getByText("Activation email last sent"),
    ).toBeInTheDocument();
    expect(
      within(accountActivity).queryByText(/Password reset email status:/),
    ).not.toBeInTheDocument();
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
          roles: ["ADMIN", "SUPPORT"],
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
    expect(screen.getByText("Administrator")).toBeInTheDocument();
    expect(screen.getByText("Support staff")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Review" })).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: /revoke finance/i }),
    ).not.toBeInTheDocument();
  });

  it("switches operational labels and display-only statuses without changing API values", async () => {
    adminUsersMock.mockResolvedValue({
      content: [
        {
          id: 1,
          displayName: "Alice Admin",
          email: "alice@bingo.local",
          phoneNumber: "251911000001",
          roles: ["ADMIN"],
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
