import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  activateGameDrawPolicy,
  createGameDrawPolicy,
  gameDrawPolicy,
  gameDrawPolicyHistory,
  validateGameDrawPolicy,
} from "../../api/admin";
import { GameDrawSettingsPage } from "./GameDrawSettingsPage";

vi.mock("../../api/admin", () => ({
  activateGameDrawPolicy: vi.fn(),
  createGameDrawPolicy: vi.fn(),
  gameDrawPolicy: vi.fn(),
  gameDrawPolicyHistory: vi.fn(),
  validateGameDrawPolicy: vi.fn(),
}));
vi.mock("../../api/session", () => ({
  useSession: () => ({ user: { id: 7, roles: [], effectivePermissions: ["GAME_POLICY_MANAGE"] } }),
  hasPermission: (user: { effectivePermissions?: string[] }, permission: string) =>
    user.effectivePermissions?.includes(permission) === true,
}));

const activePolicy = {
  version: 1,
  standardIntervalSeconds: 10,
  periodicPauseEnabled: true,
  callsBetweenPauses: 10,
  periodicPauseIntervalSeconds: 20,
  claimWindowSeconds: 30,
  effectiveAt: "1970-01-01T00:00:00Z",
  status: "ACTIVE" as const,
  reason: "Migration default",
  createdByUserId: null,
  createdByDisplayName: null,
  createdAt: "2026-12-01T00:00:00Z",
  activatedByUserId: null,
  activatedByDisplayName: null,
  activatedAt: "2026-12-01T00:00:00Z",
  statusChangedByUserId: null,
  statusChangedByDisplayName: null,
  statusChangedAt: "2026-12-01T00:00:00Z",
};
const draftPolicy = {
  ...activePolicy,
  version: 3,
  status: "DRAFT" as const,
  reason: "Future schedule",
  effectiveAt: "2030-01-01T00:00:00Z",
  createdByUserId: 7,
  createdByDisplayName: "Admin",
  activatedAt: null,
};

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}><GameDrawSettingsPage /></QueryClientProvider>);
}

describe("GameDrawSettingsPage", () => {
  afterEach(cleanup);
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(gameDrawPolicy).mockResolvedValue({ current: activePolicy, scheduled: null });
    vi.mocked(gameDrawPolicyHistory).mockResolvedValue([draftPolicy, activePolicy]);
    vi.mocked(validateGameDrawPolicy).mockResolvedValue({
      valid: true,
      errors: [],
      estimatedDurationSeconds: 810,
    });
    vi.mocked(createGameDrawPolicy).mockResolvedValue(draftPolicy);
    vi.mocked(activateGameDrawPolicy).mockResolvedValue({ ...draftPolicy, status: "SCHEDULED" });
  });

  it("shows the current policy, estimated game duration, and administrator history", async () => {
    renderPage();

    expect(await screen.findByText("Current active policy · v1")).toBeVisible();
    expect(screen.getByText("Estimated complete game duration: 13 min 30 sec")).toBeVisible();
    expect(screen.getByText("Admin")).toBeVisible();
    expect(screen.getByText("Policy history")).toBeVisible();
    expect(screen.getByRole("button", { name: "Activate" })).toBeVisible();
  });

  it("validates a draft before creating it and sends an idempotency key", async () => {
    renderPage();
    await screen.findByText("Current active policy · v1");

    fireEvent.change(screen.getByLabelText("Change reason (required)"), {
      target: { value: "Improve game pacing" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Validate policy" }));

    await waitFor(() => expect(validateGameDrawPolicy).toHaveBeenCalledWith(
      expect.objectContaining({
        standardIntervalSeconds: 10,
        periodicPauseEnabled: true,
        callsBetweenPauses: 10,
        periodicPauseIntervalSeconds: 20,
        claimWindowSeconds: 30,
        reason: "Improve game pacing",
      }),
    ));
    fireEvent.click(await screen.findByRole("button", { name: "Create draft" }));

    await waitFor(() => expect(createGameDrawPolicy).toHaveBeenCalledWith(
      expect.objectContaining({
        standardIntervalSeconds: 10,
        reason: "Improve game pacing",
      }),
      expect.any(String),
    ));
  });

  it("activates a draft with an idempotency key", async () => {
    renderPage();
    await screen.findByText("Future schedule");
    fireEvent.click(screen.getByRole("button", { name: "Activate" }));

    await waitFor(() => expect(activateGameDrawPolicy).toHaveBeenCalledWith(3, expect.any(String)));
  });
});
