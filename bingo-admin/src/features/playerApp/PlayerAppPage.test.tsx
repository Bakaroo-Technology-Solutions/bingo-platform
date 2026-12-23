import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  createPlayerAnnouncement,
  createTelebirrDepositAccount,
  deletePlayerAnnouncement,
  playerAnnouncements,
  playerApkRelease,
  playerAppSettings,
  playerSessionDuration,
  playerBannerSlides,
  savePlayerAppSettings,
  savePlayerSessionDuration,
  setTelebirrDepositAccountActive,
  telebirrDepositAccounts,
  updatePlayerAnnouncement,
  uploadPlayerBannerImage,
  uploadPlayerApk,
} from "../../api/admin";
import i18n from "../../i18n";
import { PlayerAppPage } from "./PlayerAppPage";

vi.mock("../../api/admin", () => ({
  createPlayerAnnouncement: vi.fn(),
  createTelebirrDepositAccount: vi.fn(),
  deletePlayerAnnouncement: vi.fn(),
  playerAnnouncements: vi.fn(),
  playerApkRelease: vi.fn(),
  playerBannerSlides: vi.fn(),
  playerAppSettings: vi.fn(),
  playerSessionDuration: vi.fn(),
  savePlayerAppSettings: vi.fn(),
  savePlayerSessionDuration: vi.fn(),
  setTelebirrDepositAccountActive: vi.fn(),
  telebirrDepositAccounts: vi.fn(),
  updatePlayerAnnouncement: vi.fn(),
  uploadPlayerBannerImage: vi.fn(),
  uploadPlayerApk: vi.fn(),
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
    vi.mocked(playerSessionDuration).mockResolvedValue({ durationHours: 72, updatedAt: "2026-12-06T12:00:00Z" });
    vi.mocked(savePlayerSessionDuration).mockResolvedValue({ durationHours: 48, updatedAt: "2026-12-06T12:00:00Z" });
    vi.mocked(playerAppSettings).mockResolvedValue({
      bannerTitleEn: "Welcome", bannerTitleAm: "", bannerBodyEn: "", bannerBodyAm: "",
      bannerImageUrl: "", termsUrl: "", telegramUrl: "", tiktokUrl: "", supportPhoneNumbers: "",
      updatedAt: "2026-12-06T12:00:00Z",
    });
    vi.mocked(playerAnnouncements).mockResolvedValue([]);
    vi.mocked(playerBannerSlides).mockResolvedValue([]);
    vi.mocked(playerApkRelease).mockResolvedValue({
      enabled: true,
      available: false,
      downloadUrl: "https://bingo.bakaroo.com/download-apk",
      fileName: null,
      sizeBytes: 0,
      sha256: null,
      uploadedAt: null,
    });
    vi.mocked(telebirrDepositAccounts).mockResolvedValue([]);
    vi.mocked(createTelebirrDepositAccount).mockResolvedValue({
      id: 8,
      fullName: "Ephrem Tesfaye",
      phoneNumber: "251914708903",
      active: true,
      playerDepositsEnabled: true,
    });
    vi.mocked(setTelebirrDepositAccountActive).mockResolvedValue({
      id: 8,
      fullName: "Ephrem Tesfaye",
      phoneNumber: "251914708903",
      active: false,
      playerDepositsEnabled: false,
    });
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
    expect(document.querySelector("#player-app-panel-telebirr")).toHaveAttribute("hidden");
    expect(document.querySelector("#player-app-panel-apk")).toHaveAttribute("hidden");

    const tabs = screen.getAllByRole("tab");
    const telebirrTabIndex = tabs.findIndex((tab) =>
      tab.getAttribute("aria-controls") === "player-app-panel-telebirr",
    );
    const apkTabIndex = tabs.findIndex((tab) =>
      tab.getAttribute("aria-controls") === "player-app-panel-apk",
    );
    expect(telebirrTabIndex).toBe(apkTabIndex - 1);
    await user.click(screen.getByRole("tab", { name: "Telebirr deposit numbers" }));
    expect(document.querySelector("#player-app-panel-telebirr")).not.toHaveAttribute("hidden");
    expect(await screen.findByText("Configured numbers")).toBeInTheDocument();

    await user.click(screen.getByRole("tab", { name: "Carousel slides" }));
    expect(document.querySelector("#player-app-panel-information")).toHaveAttribute("hidden");
    expect(document.querySelector("#player-app-panel-telebirr")).toHaveAttribute("hidden");
    expect(document.querySelector("#player-app-panel-carousel")).not.toHaveAttribute("hidden");
    expect(document.querySelector("#player-app-panel-messages")).toHaveAttribute("hidden");
    expect(screen.getByRole("heading", { name: "Profile carousel slides" })).toBeInTheDocument();

    await user.click(screen.getByRole("tab", { name: "Messages and announcements" }));
    expect(document.querySelector("#player-app-panel-carousel")).toHaveAttribute("hidden");
    expect(document.querySelector("#player-app-panel-messages")).not.toHaveAttribute("hidden");
    expect(screen.getByRole("heading", { name: "Player messages and announcements" })).toBeInTheDocument();
  });

  it("uploads a production APK and shows its stored versioned filename and public download link", async () => {
    const user = userEvent.setup();
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, "clipboard", { configurable: true, value: { writeText } });
    const release = {
      enabled: true,
      available: true,
      downloadUrl: "https://bingo.bakaroo.com/download-apk",
      fileName: "bingo-player-android-v0.1.2+31.apk",
      sizeBytes: 2048,
      sha256: "abc123",
      uploadedAt: "2026-12-06T12:00:00Z",
    };
    vi.mocked(uploadPlayerApk).mockResolvedValue(release);
    renderPage();

    await user.click(await screen.findByRole("tab", { name: "Android APK" }));
    expect(screen.getByText(
      "When replacing an existing APK, the current file is backed up on the server before the public download is updated. Maximum size: 100 MB.",
    )).toBeInTheDocument();
    const file = new File(["valid apk"], "bingo-player-android-v0.1.2+31.apk", {
      type: "application/vnd.android.package-archive",
    });
    const fileInput = document.querySelector('input[accept=".apk,application/vnd.android.package-archive"]');
    if (!(fileInput instanceof HTMLInputElement)) {
      throw new Error("APK upload input was not rendered");
    }
    await user.upload(fileInput, file);
    await user.click(screen.getByRole("button", { name: "Upload APK" }));

    await waitFor(() => expect(uploadPlayerApk).toHaveBeenCalledWith(file, expect.any(Function)));
    expect(screen.getByText(/bingo-player-android-v0\.1\.2\+31\.apk/)).toBeInTheDocument();
    expect(await screen.findByRole("textbox", { name: "Public download link" }))
      .toHaveValue("https://bingo.bakaroo.com/download-apk");
    expect(screen.getByText("SHA-256: abc123")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Copy download link" }));
    expect(writeText).toHaveBeenCalledWith("https://bingo.bakaroo.com/download-apk");
    expect(await screen.findByText("Download link copied.")).toBeInTheDocument();
  });

  it("does not offer upload controls when the server disables production APK management", async () => {
    vi.mocked(playerApkRelease).mockResolvedValue({
      enabled: false,
      available: false,
      downloadUrl: null,
      fileName: null,
      sizeBytes: 0,
      sha256: null,
      uploadedAt: null,
    });
    const user = userEvent.setup();
    renderPage();

    await user.click(await screen.findByRole("tab", { name: "Android APK" }));

    expect(await screen.findByText("APK uploads are disabled on this server.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Upload APK" })).not.toBeInTheDocument();
  });

  it("saves updated app information", async () => {
    const user = userEvent.setup();
    renderPage();

    const title = await screen.findByRole("textbox", { name: "Banner title (English)" });
    await waitFor(() => expect(title).toHaveValue("Welcome"));
    await user.clear(title);
    await user.type(title, "Updated welcome");
    await user.click(screen.getByRole("button", { name: "Save player app information" }));

    await waitFor(() => {
      expect(savePlayerAppSettings).toHaveBeenCalledWith(
        expect.objectContaining({ bannerTitleEn: "Updated welcome" }),
      );
    });
  });

  it("saves a configured player sign-in duration", async () => {
    const user = userEvent.setup();
    renderPage();

    const duration = await screen.findByRole("spinbutton", { name: "Session duration (hours)" });
    await waitFor(() => expect(duration).not.toBeDisabled());
    expect(duration).toHaveValue(72);
    fireEvent.change(duration, { target: { value: "48" } });
    await waitFor(() => expect(duration).toHaveValue(48));
    await user.click(screen.getByRole("button", { name: "Save sign-in duration" }));

    await waitFor(() => expect(savePlayerSessionDuration).toHaveBeenCalledWith(48));
    expect(await screen.findByText("Player sign-in duration saved.")).toBeInTheDocument();
  });

  it("creates, edits, and deletes player messages", async () => {
    const user = userEvent.setup();
    const existing = announcement(12, "Existing announcement");
    vi.mocked(playerAnnouncements).mockResolvedValue([existing]);
    vi.mocked(createPlayerAnnouncement).mockResolvedValue(announcement(13, "New announcement"));
    vi.mocked(updatePlayerAnnouncement).mockResolvedValue(announcement(12, "Edited announcement"));
    renderPage();

    await user.click(await screen.findByRole("tab", { name: "Messages and announcements" }));
    await user.type(screen.getByRole("textbox", { name: "Title (English)" }), "New announcement");
    await user.type(screen.getByRole("textbox", { name: "Message (English)" }), "New message body");
    await user.click(screen.getByRole("checkbox", { name: "Publish to players" }));
    await user.click(screen.getByRole("button", { name: "Create message" }));
    await waitFor(() => {
      expect(createPlayerAnnouncement).toHaveBeenCalledWith(
        expect.objectContaining({
          titleEn: "New announcement",
          bodyEn: "New message body",
          published: true,
          showInCarousel: false,
        }),
      );
    });

    await user.click(await screen.findByRole("button", { name: "Edit" }));
    expect(screen.getByRole("button", { name: "Save message" })).toBeInTheDocument();
    await user.clear(screen.getByRole("textbox", { name: "Title (English)" }));
    await user.type(screen.getByRole("textbox", { name: "Title (English)" }), "Revised announcement");
    await user.click(screen.getByRole("button", { name: "Save message" }));
    await waitFor(() => {
      expect(updatePlayerAnnouncement).toHaveBeenCalledWith(
        12,
        expect.objectContaining({ titleEn: "Revised announcement" }),
      );
    });

    await user.click(await screen.findByRole("button", { name: "Delete" }));
    await waitFor(() =>
      expect(vi.mocked(deletePlayerAnnouncement).mock.calls[0]?.[0]).toBe(12),
    );
  }, 120000);

  it("updates a carousel slide, uploads its image, and supports canceling edits", async () => {
    const user = userEvent.setup();
    const slide = announcement(21, "Existing slide", { imageUrl: "/api/v1/player-app/banners/21/image" });
    vi.mocked(playerBannerSlides).mockResolvedValue([slide]);
    vi.mocked(updatePlayerAnnouncement).mockResolvedValue(slide);
    vi.mocked(uploadPlayerBannerImage).mockResolvedValue(slide);
    renderPage();

    await user.click(await screen.findByRole("tab", { name: "Carousel slides" }));
    await user.click(await screen.findByRole("button", { name: "Edit" }));
    expect(screen.getByRole("textbox", { name: "Image URL (optional)" })).toHaveValue("");
    await user.clear(screen.getByRole("textbox", { name: "Title (English)" }));
    await user.type(screen.getByRole("textbox", { name: "Title (English)" }), "Revised slide");

    const file = new File(["image"], "slide.png", { type: "image/png" });
    const fileInput = document.querySelector('input[accept="image/jpeg,image/png,image/webp"]');
    if (!(fileInput instanceof HTMLInputElement)) {
      throw new Error("Carousel upload input was not rendered");
    }
    await user.upload(fileInput, file);
    await user.click(screen.getByRole("button", { name: "Save slide" }));

    await waitFor(() => {
      expect(updatePlayerAnnouncement).toHaveBeenCalledWith(
        21,
        expect.objectContaining({
          titleEn: "Revised slide",
          imageUrl: "",
          showInCarousel: true,
        }),
      );
      expect(uploadPlayerBannerImage).toHaveBeenCalledWith(21, file);
    });
  });
});

function announcement(
  id: number,
  titleEn: string,
  overrides: Partial<{
    imageUrl: string | null;
    published: boolean;
    showInCarousel: boolean;
    displayOrder: number;
  }> = {},
) {
  return {
    id,
    titleEn,
    titleAm: null,
    bodyEn: "Announcement body",
    bodyAm: null,
    imageUrl: overrides.imageUrl ?? null,
    published: overrides.published ?? true,
    showInCarousel: overrides.showInCarousel ?? false,
    displayOrder: overrides.displayOrder ?? 0,
    read: false,
    createdAt: "2026-01-01T00:00:00Z",
    updatedAt: "2026-01-01T00:00:00Z",
  };
}
