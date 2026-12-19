export type PlatformAvailability = "comingSoon" | "released";

export interface PlatformMetadata {
  availability: PlatformAvailability;
  url: string | null;
}

export interface SupportMetadata {
  email: string | null;
  telegramUrl: string | null;
  whatsappUrl: string | null;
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

const siteUrl = readUrl(runtimeEnv.PUBLIC_SITE_URL) ?? "http://localhost:4321";
let productionSite = false;
try {
  productionSite = new URL(siteUrl).hostname.toLowerCase() === "bingo.bakaroo.com";
} catch {
  productionSite = false;
}

export const siteConfig: SiteConfig = {
  brandName: "Sunset Bingo",
  siteUrl,
  indexable: runtimeEnv.PUBLIC_SITE_INDEXABLE === "true",
  platforms: {
    android: {
      availability: readAvailability(
        runtimeEnv.PUBLIC_ANDROID_AVAILABILITY || (productionSite ? "released" : undefined),
      ),
      url:
        readUrl(runtimeEnv.PUBLIC_ANDROID_URL) ??
        (productionSite ? "https://bingo.bakaroo.com/download-apk" : null),
    },
    ios: {
      availability: readAvailability(
        runtimeEnv.PUBLIC_IOS_AVAILABILITY || (productionSite ? "released" : undefined),
      ),
      url:
        readUrl(runtimeEnv.PUBLIC_IOS_URL) ??
        (productionSite ? "https://testflight.apple.com/join/uwgZa8WQ" : null),
    },
  },
  support: {
    email: readText(runtimeEnv.PUBLIC_SUPPORT_EMAIL),
    telegramUrl: readUrl(runtimeEnv.PUBLIC_SUPPORT_TELEGRAM_URL),
    whatsappUrl: readUrl(runtimeEnv.PUBLIC_SUPPORT_WHATSAPP_URL),
  },
};
