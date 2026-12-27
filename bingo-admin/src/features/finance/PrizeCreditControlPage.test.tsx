import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { prizeCreditControl, updatePrizeCreditControl } from "../../api/admin";
import { PrizeCreditControlPage } from "./PrizeCreditControlPage";

vi.mock("../../api/admin", () => ({
  prizeCreditControl: vi.fn(),
  updatePrizeCreditControl: vi.fn(),
}));
vi.mock("../../api/session", () => ({
  useSession: () => ({ user: { id: 7, effectivePermissions: ["FINANCE_PRIZE_CREDIT_CONTROL"] } }),
  hasPermission: (user: { effectivePermissions?: string[] } | null | undefined, permission: string) =>
    user?.effectivePermissions?.includes(permission) === true,
}));

const controlMock = vi.mocked(prizeCreditControl);
const updateMock = vi.mocked(updatePrizeCreditControl);

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}><PrizeCreditControlPage /></QueryClientProvider>);
}

describe("PrizeCreditControlPage", () => {
  afterEach(cleanup);
  beforeEach(() => {
    vi.clearAllMocks();
    controlMock.mockResolvedValue({
      creditingEnabled: false,
      version: 2,
      updatedBy: 7,
      updatedAt: "2026-12-01T00:00:00Z",
      updateReason: "Initial suspension",
    });
    updateMock.mockResolvedValue({
      creditingEnabled: true,
      version: 3,
      updatedBy: 7,
      updatedAt: "2026-12-02T00:00:00Z",
      updateReason: "Operational checks passed",
    });
  });

  it("explains the suspension and requires confirmation and a reason to resume", async () => {
    renderPage();
    expect(await screen.findByText("Prize credits are suspended")).toBeInTheDocument();
    expect(screen.getByText(/cannot be approved while credits are suspended/i)).toBeInTheDocument();

    fireEvent.change(screen.getByRole("textbox", { name: /Change reason/ }), {
      target: { value: "Operational checks passed" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Resume prize credits" }));
    fireEvent.click(await screen.findByRole("button", { name: "Confirm" }));

    await waitFor(() => expect(updateMock).toHaveBeenCalledWith(true, "Operational checks passed"));
  });

  it("does not allow changing the control without a reason", async () => {
    renderPage();
    expect(await screen.findByRole("button", { name: "Resume prize credits" })).toBeDisabled();
  });
});
