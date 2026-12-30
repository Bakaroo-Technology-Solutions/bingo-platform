import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { Profiler, act } from "react";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AdminAccountActivationPage } from "./AdminAccountActivationPage";

const activateMock = vi.fn();
const resetMock = vi.fn();
const validateResetMock = vi.fn();
const validateActivationMock = vi.fn();

vi.mock("../../api/admin", () => ({
  validateAdminAccountActivationToken: (...args: unknown[]) => validateActivationMock(...args),
  activateAdminAccount: (...args: unknown[]) => activateMock(...args),
  resetAdminAccountPassword: (...args: unknown[]) => resetMock(...args),
  validateAdminPasswordResetToken: (...args: unknown[]) => validateResetMock(...args),
}));

vi.mock("../../api/types", () => ({
  parseApiError: (error: unknown) => ({
    code: (error as { response?: { data?: { code?: string } } })?.response?.data?.code ?? "ACTIVATION_FAILED",
    message: (error as Error).message,
    status: (error as { response?: { status?: number } })?.response?.status ?? 0,
  }),
  getFieldError: () => undefined,
}));

function renderPage(
  token: string | null = "single-use-token",
  onRender?: () => void,
  resetPassword = false,
) {
  const path = resetPassword ? "/reset-password" : "/activate-account";
  window.history.replaceState(
    null,
    "",
    `${path}${token ? `#token=${encodeURIComponent(token)}` : ""}`,
  );
  const queryClient = new QueryClient({
    defaultOptions: { mutations: { retry: false }, queries: { retry: false } },
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <Profiler id="activation" onRender={onRender ?? (() => {})}>
        <MemoryRouter initialEntries={[path]}>
          <Routes>
            <Route path="/activate-account" element={<AdminAccountActivationPage />} />
            <Route path="/reset-password" element={<AdminAccountActivationPage resetPassword />} />
            <Route path="/login" element={<div>Sign in page</div>} />
          </Routes>
        </MemoryRouter>
      </Profiler>
    </QueryClientProvider>,
  );
}

describe("AdminAccountActivationPage", () => {
  afterEach(cleanup);

  beforeEach(() => {
    vi.clearAllMocks();
    activateMock.mockResolvedValue(undefined);
    validateActivationMock.mockResolvedValue({ onboardingState: "READY_FOR_ACTIVATION" });
    resetMock.mockResolvedValue(undefined);
    validateResetMock.mockResolvedValue(undefined);
  });

  afterEach(() => {
    window.history.replaceState(null, "", "/");
  });

  it("redirects to sign-in after activating with the link token and matching password", async () => {
    const user = userEvent.setup();
    renderPage();
    await screen.findByLabelText(/New password/);

    await user.type(screen.getByLabelText(/New password/), "new-password-123");
    await user.type(screen.getByLabelText(/Confirm new password/), "new-password-123");
    await user.click(screen.getByRole("button", { name: "Activate account" }));

    await waitFor(() => expect(activateMock).toHaveBeenCalledWith({
      token: "single-use-token",
      newPassword: "new-password-123",
    }));
    expect(await screen.findByText("Sign in page")).toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: "Set up your Sunset Bingo Admin account" }))
      .not.toBeInTheDocument();
    expect(screen.queryByLabelText(/New password/)).not.toBeInTheDocument();
  });

  it("rejects mismatched passwords without calling the API", async () => {
    const user = userEvent.setup();
    renderPage();
    await screen.findByLabelText(/New password/);

    await user.type(screen.getByLabelText(/New password/), "new-password-123");
    await user.type(screen.getByLabelText(/Confirm new password/), "different-password");
    const activate = screen.getByRole("button", { name: "Activate account" });
    expect(activate).toBeDisabled();
    fireEvent.submit(activate.closest("form")!);

    expect(await screen.findByText(/passwords do not match/i)).toBeInTheDocument();
    expect(activateMock).not.toHaveBeenCalled();
  });

  it("enables activation only for a valid matching password and submits with Enter", async () => {
    const user = userEvent.setup();
    const commits = { count: 0 };
    renderPage("single-use-token", () => { commits.count += 1; });
    await screen.findByLabelText(/New password/);

    const password = screen.getByLabelText(/New password/);
    const confirmation = screen.getByLabelText(/Confirm new password/);
    const activate = screen.getByRole("button", { name: "Activate account" });
    const startCommits = commits.count;

    expect(activate).toBeDisabled();
    await user.type(password, "short");
    await user.type(confirmation, "short");
    expect(activate).toBeDisabled();
    expect(screen.getByText(/choose a password that meets the requirements/i)).toBeInTheDocument();
    expect(activateMock).not.toHaveBeenCalled();

    await user.clear(password);
    await user.type(password, "new-password-123");
    await user.clear(confirmation);
    await user.type(confirmation, "new-password-123");
    expect(activate).toBeEnabled();
    expect(commits.count - startCommits).toBeLessThan(30);

    await user.keyboard("{Enter}");
    await waitFor(() => expect(activateMock).toHaveBeenCalledTimes(1));
  });

  it("does not submit without an activation token", async () => {
    renderPage(null);

    expect(screen.getByText(/activation link is invalid, expired or already used/i)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Activate account" })).not.toBeInTheDocument();
  });

  it("shows onboarding status and waits for independent approval before rendering password fields", async () => {
    const user = userEvent.setup();
    validateActivationMock
      .mockResolvedValueOnce({ onboardingState: "AWAITING_INDEPENDENT_APPROVAL" })
      .mockResolvedValueOnce({ onboardingState: "READY_FOR_ACTIVATION" });
    renderPage();

    expect(await screen.findByText(/Your role assignment is awaiting independent approval/i)).toBeInTheDocument();
    expect(screen.queryByLabelText(/New password/)).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Check again" }));
    expect(await screen.findByLabelText(/New password/)).toBeInTheDocument();
  });

  it("returns to the approval waiting state if approval changes after token validation", async () => {
    const user = userEvent.setup();
    activateMock.mockRejectedValue({
      response: { status: 409, data: { code: "STAFF_ROLE_APPROVAL_PENDING" } },
    });
    renderPage();
    await user.type(await screen.findByLabelText(/New password/), "new-password-123");
    await user.type(screen.getByLabelText(/Confirm new password/), "new-password-123");
    await user.click(screen.getByRole("button", { name: "Activate account" }));

    expect(await screen.findByText(/Your role assignment is awaiting independent approval/i)).toBeInTheDocument();
    expect(screen.queryByLabelText(/New password/)).not.toBeInTheDocument();
  });

  it("does not show password fields while an activation link is being checked", async () => {
    let finishValidation: (() => void) | undefined;
    validateActivationMock.mockReturnValue(new Promise(resolve => { finishValidation = () => resolve({
      onboardingState: "READY_FOR_ACTIVATION",
    }); }));
    renderPage();
    expect(screen.getByText("Checking activation link...")).toBeInTheDocument();
    expect(screen.queryByLabelText(/New password/)).not.toBeInTheDocument();
    fireEvent.submit(screen.getByText("Checking activation link...").closest("form")!);
    expect(activateMock).not.toHaveBeenCalled();
    await act(async () => { finishValidation?.(); });
    expect(await screen.findByLabelText(/New password/)).toBeInTheDocument();
  });

  it("reopening a consumed activation link shows already used instead of the password form", async () => {
    const user = userEvent.setup();
    renderPage();
    await user.type(await screen.findByLabelText(/New password/), "first-password-123");
    await user.type(screen.getByLabelText(/Confirm new password/), "first-password-123");
    await user.click(screen.getByRole("button", { name: "Activate account" }));
    expect(await screen.findByText("Sign in page")).toBeInTheDocument();
    cleanup();
    validateActivationMock.mockRejectedValue({ response: { status: 401 } });
    renderPage();
    expect(await screen.findByText(/activation link is invalid, expired or already used/i)).toBeInTheDocument();
    expect(screen.queryByLabelText(/New password/)).not.toBeInTheDocument();
    expect(activateMock).toHaveBeenCalledTimes(1);
  });

  it("hides the form if another request consumes the activation link before submission", async () => {
    activateMock.mockRejectedValue({ response: { status: 401 } });
    const user = userEvent.setup();
    renderPage();
    await user.type(await screen.findByLabelText(/New password/), "first-password-123");
    await user.type(screen.getByLabelText(/Confirm new password/), "first-password-123");
    await user.click(screen.getByRole("button", { name: "Activate account" }));
    expect(await screen.findByText(/activation link is invalid, expired or already used/i)).toBeInTheDocument();
    expect(screen.queryByLabelText(/New password/)).not.toBeInTheDocument();
  });

  it("waits for reset-link validation before showing the password form", async () => {
    let finishValidation: (() => void) | undefined;
    validateResetMock.mockReturnValue(new Promise<void>(resolve => {
      finishValidation = resolve;
    }));
    renderPage("single-use-token", undefined, true);

    expect(screen.getByText("Checking password reset link...")).toBeInTheDocument();
    expect(screen.queryByLabelText(/New password/)).not.toBeInTheDocument();
    expect(validateResetMock).toHaveBeenCalledWith("single-use-token");

    await act(async () => finishValidation?.());
    expect(await screen.findByLabelText(/New password/)).toBeInTheDocument();
  });

  it("shows an expired-link message without password fields for a used token", async () => {
    validateResetMock.mockRejectedValue({ response: { status: 401 } });
    renderPage("single-use-token", undefined, true);

    expect(await screen.findByText(
      "This password reset link has expired or has already been used. Ask an administrator to send a new one.",
    )).toBeInTheDocument();
    expect(screen.queryByLabelText(/New password/)).not.toBeInTheDocument();
    expect(resetMock).not.toHaveBeenCalled();
  });

  it("revalidates a reset link when it is opened again in the same page", async () => {
    validateResetMock
      .mockResolvedValueOnce(undefined)
      .mockRejectedValueOnce({ response: { status: 401 } });
    renderPage("single-use-token", undefined, true);

    expect(await screen.findByLabelText(/New password/)).toBeInTheDocument();
    window.location.hash = "token=single-use-token";

    expect(await screen.findByText(
      "This password reset link has expired or has already been used. Ask an administrator to send a new one.",
    )).toBeInTheDocument();
    expect(validateResetMock).toHaveBeenCalledTimes(2);
    expect(screen.queryByLabelText(/New password/)).not.toBeInTheDocument();
  });

  it("resets the password after validating a live reset link", async () => {
    const user = userEvent.setup();
    renderPage("single-use-token", undefined, true);

    await user.type(await screen.findByLabelText(/New password/), "new-password-123");
    await user.type(screen.getByLabelText(/Confirm new password/), "new-password-123");
    await user.click(screen.getByRole("button", { name: "Reset password" }));

    await waitFor(() => expect(resetMock).toHaveBeenCalledWith({
      token: "single-use-token",
      newPassword: "new-password-123",
    }));
    expect(await screen.findByText("Sign in page")).toBeInTheDocument();
    expect(screen.queryByLabelText(/New password/)).not.toBeInTheDocument();
  });

  it("shows a connection message when activation cannot reach the server", async () => {
    const user = userEvent.setup();
    activateMock.mockRejectedValue(new Error("offline"));
    renderPage();
    await screen.findByLabelText(/New password/);

    await user.type(screen.getByLabelText(/New password/), "new-password-123");
    await user.type(screen.getByLabelText(/Confirm new password/), "new-password-123");
    await user.click(screen.getByRole("button", { name: "Activate account" }));

    expect(
      await screen.findByText("We couldn’t reach the server right now. Check your connection or try again in a moment."),
    ).toBeInTheDocument();
  });

  it("allows retry when reset-link validation has a server failure", async () => {
    const user = userEvent.setup();
    validateResetMock
      .mockRejectedValueOnce({ response: { status: 500 } })
      .mockResolvedValueOnce(undefined);
    renderPage("single-use-token", undefined, true);

    expect(await screen.findByText(
      "Unable to verify this password reset link. Check your connection and try again.",
    )).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Retry" }));
    expect(await screen.findByLabelText(/New password/)).toBeInTheDocument();
  });
});
