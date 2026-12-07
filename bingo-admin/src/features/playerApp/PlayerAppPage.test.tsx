import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  playerAnnouncements,
  playerAppSettings,
  playerBannerSlides,
} from "../../api/admin";
import i18n from "../../i18n";
import { PlayerAppPage } from "./PlayerAppPage";

vi.mock("../../api/admin", () => ({
  createPlayerAnnouncement: vi.fn(),
  deletePlayerAnnouncement: vi.fn(),
  playerAnnouncements: vi.fn(),
  playerBannerSlides: vi.fn(),
  playerAppSettings: vi.fn(),
  savePlayerAppSettings: vi.fn(),
  updatePlayerAnnouncement: vi.fn(),
  uploadPlayerBannerImage: vi.fn(),
}));

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <PlayerAppPage />
    </QueryClientProvider>,
  );
}

describe("PlayerAppPage", () => {
  beforeEach(() => {
    vi.mocked(playerAppSettings).mockResolvedValue({
      bannerTitleEn: "Welcome", bannerTitleAm: "", bannerBodyEn: "", bannerBodyAm: "",
      bannerImageUrl: "", termsUrl: "", telegramUrl: "", tiktokUrl: "", supportPhoneNumbers: "",
      updatedAt: "2026-12-06T12:00:00Z",
    });
    vi.mocked(playerAnnouncements).mockResolvedValue([]);
    vi.mocked(playerBannerSlides).mockResolvedValue([]);
  });

  afterEach(async () => {
    cleanup();
    vi.resetAllMocks();
    await i18n.changeLanguage("en");
  });

  it("shows one content section at a time using tabs within the Player app page", async () => {
    const user = userEvent.setup();
    renderPage();

    expect(await screen.findByRole("heading", { name: "Player app information" })).toBeInTheDocument();
    expect(document.querySelector("#player-app-panel-information")).not.toHaveAttribute("hidden");
    expect(document.querySelector("#player-app-panel-carousel")).toHaveAttribute("hidden");
    expect(document.querySelector("#player-app-panel-messages")).toHaveAttribute("hidden");

    await user.click(screen.getByRole("tab", { name: "Carousel slides" }));
    expect(document.querySelector("#player-app-panel-information")).toHaveAttribute("hidden");
    expect(document.querySelector("#player-app-panel-carousel")).not.toHaveAttribute("hidden");
    expect(document.querySelector("#player-app-panel-messages")).toHaveAttribute("hidden");
    expect(screen.getByRole("heading", { name: "Profile carousel slides" })).toBeInTheDocument();

    await user.click(screen.getByRole("tab", { name: "Messages and announcements" }));
    expect(document.querySelector("#player-app-panel-carousel")).toHaveAttribute("hidden");
    expect(document.querySelector("#player-app-panel-messages")).not.toHaveAttribute("hidden");
    expect(screen.getByRole("heading", { name: "Player messages and announcements" })).toBeInTheDocument();
  });
});
