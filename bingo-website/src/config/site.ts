export type PlatformAvailability = "comingSoon" | "released";

export interface PlatformMetadata {
  availability: PlatformAvailability;
  url: string | null;
}

export type PlatformKey = "android" | "ios";

export interface PlatformAvailabilityState {
  available: PlatformKey[];
  comingSoon: PlatformKey[];
  hasAvailablePlatform: boolean;
}

export interface PlatformAvailabilityCopy extends PlatformAvailabilityState {
  message: string;
  primaryActionLabel: string;
  pageTitle: string;
  pageDescription: string;
  sectionHeading: string;
  sectionDescription: string;
  faqAnswer: string;
}

export interface SupportMetadata {
  email: string | null;
  telegramUrl: string | null;
  whatsappUrl: string | null;
}

export interface SupportChannel {
  kind: "email" | "telegram" | "whatsapp";
  label: string;
  href: string;
}

export interface SiteConfig {
  brandName: string;
  siteUrl: string;
  indexable: boolean;
  platforms: {
    android: PlatformMetadata;
    ios: PlatformMetadata;
  };
  support: SupportMetadata;
}

const runtimeEnv =
  ((import.meta as ImportMeta & { env?: Record<string, string | undefined> }).env ?? process.env) as Record<
    string,
    string | undefined
  >;

function readText(value: string | undefined): string | null {
  const trimmed = value?.trim();
  return trimmed ? trimmed : null;
}

function readUrl(value: string | undefined): string | null {
  const trimmed = readText(value);
  if (!trimmed) {
    return null;
  }

  try {
    return new URL(trimmed).toString();
  } catch {
    return trimmed;
  }
}

function readAvailability(value: string | undefined): PlatformAvailability {
  const normalized = value?.trim().toLowerCase();
  return normalized === "released" ? "released" : "comingSoon";
}

const siteUrl = readUrl(runtimeEnv.PUBLIC_SITE_URL) ??
  (runtimeEnv.PUBLIC_DEPLOY_ENVIRONMENT === "qa" ? "http://127.0.0.1:4321" : "http://localhost:5174");

export const siteConfig: SiteConfig = {
  brandName: "Sunset Bingo",
  siteUrl,
  indexable: runtimeEnv.PUBLIC_SITE_INDEXABLE === "true",
  platforms: {
    android: {
      availability: readAvailability(runtimeEnv.PUBLIC_ANDROID_AVAILABILITY),
      url: readUrl(runtimeEnv.PUBLIC_ANDROID_URL),
    },
    ios: {
      availability: readAvailability(runtimeEnv.PUBLIC_IOS_AVAILABILITY),
      url: readUrl(runtimeEnv.PUBLIC_IOS_URL),
    },
  },
  support: {
    email: readText(runtimeEnv.PUBLIC_SUPPORT_EMAIL),
    telegramUrl: readUrl(runtimeEnv.PUBLIC_SUPPORT_TELEGRAM_URL),
    whatsappUrl: readUrl(runtimeEnv.PUBLIC_SUPPORT_WHATSAPP_URL),
  },
};

const platformLabels: Record<PlatformKey, string> = {
  android: "Android",
  ios: "iOS",
};

const platformKeys: PlatformKey[] = ["android", "ios"];

function formatPlatformList(platforms: PlatformKey[]): string {
  return platforms.map((platform) => platformLabels[platform]).join(" and ");
}

export function isPlatformAvailable(
  platform: PlatformMetadata,
): platform is PlatformMetadata & { url: string } {
  if (platform.availability !== "released" || !platform.url) {
    return false;
  }

  try {
    const protocol = new URL(platform.url).protocol;
    return protocol === "https:" || protocol === "http:";
  } catch {
    return false;
  }
}

export function getPlatformAvailabilityState(
  platforms: SiteConfig["platforms"] = siteConfig.platforms,
): PlatformAvailabilityState {
  const available = platformKeys.filter((key) => isPlatformAvailable(platforms[key]));
  const comingSoon = platformKeys.filter((key) => !available.includes(key));

  return {
    available,
    comingSoon,
    hasAvailablePlatform: available.length > 0,
  };
}

export function getPlatformAvailabilityCopy(
  platforms: SiteConfig["platforms"] = siteConfig.platforms,
): PlatformAvailabilityCopy {
  const state = getPlatformAvailabilityState(platforms);
  const message =
    state.available.length === 0
      ? "Android and iOS releases are coming soon."
      : state.comingSoon.length === 0
        ? "Android and iOS releases are available now."
        : `${platformLabels[state.available[0]]} is available now. ${platformLabels[state.comingSoon[0]]} is coming soon.`;
  const availablePlatformNames = formatPlatformList(state.available);

  return {
    ...state,
    message,
    primaryActionLabel: state.hasAvailablePlatform ? "Get the app" : "Check availability",
    pageTitle: state.hasAvailablePlatform
      ? `Get Sunset Bingo | ${availablePlatformNames} available`
      : "Sunset Bingo platform availability",
    pageDescription: `${message} Play in English or Amharic.`,
    sectionHeading: state.hasAvailablePlatform
      ? "Choose an available platform."
      : "Platform availability",
    sectionDescription: state.hasAvailablePlatform
      ? "Use the approved link for an available platform."
      : "No release links are available yet.",
    faqAnswer: state.hasAvailablePlatform
      ? `${message} Use only the corresponding link above.`
      : `${message} No download links are available yet.`,
  };
}

export function getSupportChannels(support: SupportMetadata = siteConfig.support): SupportChannel[] {
  return [
    ...(support.email
      ? [{ kind: "email" as const, label: support.email, href: `mailto:${support.email}` }]
      : []),
    ...(support.telegramUrl
      ? [{ kind: "telegram" as const, label: "Telegram support", href: support.telegramUrl }]
      : []),
    ...(support.whatsappUrl
      ? [{ kind: "whatsapp" as const, label: "WhatsApp support", href: support.whatsappUrl }]
      : []),
  ];
}
