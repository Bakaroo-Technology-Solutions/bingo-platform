import { afterEach, describe, expect, it, vi } from "vitest";
import i18n, { resolvePreferredLanguage, translateAdminStatus, translateAdminValue } from "./i18n";

describe("Admin translations", () => {
  afterEach(async () => {
    window.localStorage.clear();
    window.sessionStorage.clear();
    vi.resetModules();
    await i18n.changeLanguage("en");
  });

  it("keeps English and Amharic resource keys in parity", () => {
    const englishKeys = Object.keys(i18n.getResourceBundle("en", "translation")).sort();
    const amharicKeys = Object.keys(i18n.getResourceBundle("am", "translation")).sort();
    const tigrinyaKeys = Object.keys(i18n.getResourceBundle("ti", "translation")).sort();

    expect(amharicKeys).toEqual(englishKeys);
    expect(tigrinyaKeys).toEqual(englishKeys);
  });

  it("removes cash-prize copy from every Admin locale", () => {
    for (const language of ["en", "am", "ti"] as const) {
      const keys = Object.keys(i18n.getResourceBundle(language, "translation"));
      expect(keys.filter((key) => /cash prize|cash entitlements|cash settlement|cash payout/i.test(key))).toEqual([]);
      expect(keys).toContain("Dashboard");
    }
  });

  it("keeps interpolation variables and non-empty strings in both signed-in locales", () => {
    const english = i18n.getResourceBundle("en", "translation");
    const interpolation = /{{\s*([^{}\s]+)\s*}}/g;
    const variables = (value: string) =>
      [...value.matchAll(interpolation)].map((match) => match[1]).sort();

    for (const language of ["am", "ti"] as const) {
      const translations = i18n.getResourceBundle(language, "translation");
      for (const [key, value] of Object.entries(english)) {
        expect(typeof value, `en.${key}`).toBe("string");
        if (typeof value !== "string") continue;
        const translation = translations[key];
        expect(typeof translation, `${language}.${key}`).toBe("string");
        if (typeof translation !== "string") continue;
        expect(translation.trim(), `${language}.${key}`).not.toBe("");
        expect(variables(translation), `${language}.${key}`).toEqual(
          variables(value),
        );
      }
    }
  });

  it("preserves labels containing colons in both languages", () => {
    expect(i18n.getFixedT("en")("Started:")).toBe("Started:");
    expect(i18n.getFixedT("en")("Capacity:")).toBe("Capacity:");
    expect(i18n.getFixedT("am")("Started:")).toBe("የተጀመረው፦");
  });

  it("translates representative operational labels", () => {
    expect(i18n.getFixedT("en")("Dashboard")).toBe("Dashboard");
    expect(i18n.getFixedT("am")("Dashboard")).toBe("ዳሽቦርድ");
    expect(i18n.getFixedT("am")("Save")).toBe("አስቀምጥ");
  });

  it("translates core Admin workflows and enum statuses into Tigrinya", () => {
    const tigrinya = i18n.getFixedT("ti");
    const english = i18n.getResourceBundle("en", "translation");
    const tiBundle = i18n.getResourceBundle("ti", "translation");

    for (const key of [
      "Dashboard",
      "Fetching current operations",
      "Search sessions",
      "Search deposit, player, payment reference, or operation",
      "Cancellation unavailable after tickets have been sold.",
      "Search claim, player, ticket, or session",
      "Approve claim",
      "Full payment reference",
      "Deposit actions",
      "Search by name, email, or phone",
      "Wallet adjustment requests",
      "Change player account status",
      "Audit logs",
      "Export matching CSV",
      "No payment provider verification is connected. Verify the transfer outside this system and record the evidence below. This action records manual verification; it does not verify payment automatically.",
    ]) {
      expect(tigrinya(key), key).not.toBe(key);
    }
    for (const key of [
      "nav.withdrawalPolicy",
      "Wallet adjustment requests",
      "Deposit actions",
      "Full payment reference",
      "Confirm settlement",
    ]) {
      expect(tiBundle[key], `Untranslated Tigrinya fallback: ${key}`).not.toBe(english[key]);
    }

    expect(translateAdminStatus("PENDING_REVIEW", tigrinya)).toBe(
      "ገና ይግምገም ኣሎ",
    );
  });

  it("flags English fallbacks in the core Admin money-flow translations", () => {
    const english = i18n.getResourceBundle("en", "translation");
    const tigrinya = i18n.getResourceBundle("ti", "translation");
    const keys = [
      "Open deposit reviews", "Pending withdrawals", "Review pending deposits",
      "Verify payment", "Wallet credit", "Wallet policies", "Player deposits",
      "Transfer reference", "Settlement state", "Enter the full payment reference",
      "A different finance approver must approve this verified deposit.",
    ];
    const untranslated = keys.filter((key) => english[key] === tigrinya[key]);

    expect(untranslated).toEqual([]);
  });
  it("translates known status values while preserving a humanized fallback for unknown values", () => {
    const amharic = i18n.getFixedT("am");
    const english = i18n.getFixedT("en");

    expect(translateAdminStatus("pending_review", amharic)).toBe("ግምገማ በመጠባበቅ ላይ");
    expect(translateAdminStatus("APPROVED", amharic)).toBe("ጸድቋል");
    expect(translateAdminStatus("COMPLETED", amharic)).toBe("ተጠናቋል");
    expect(translateAdminStatus("PENDING", amharic)).toBe("በመጠባበቅ ላይ");
    expect(translateAdminStatus("FAILED_SERVER_VALIDATION", amharic)).toBe("የአገልጋይ ማረጋገጫ አልተሳካም");
    expect(translateAdminStatus("SETTLED", amharic)).toBe("ክፍያ ተፈጽሟል");
    expect(translateAdminStatus("VOID", amharic)).toBe("ተሽሯል");
    expect(translateAdminValue("UPDATE_SESSION_STATE", amharic)).toBe("የክፍለ ጊዜ ሁኔታን ያዘምኑ");
    expect(translateAdminStatus("FUTURE_VENDOR_STATE", amharic)).toBe("FUTURE VENDOR STATE");
    expect(translateAdminStatus("FUTURE_VENDOR_STATE", english)).toBe("FUTURE VENDOR STATE");
  });

  it("resolves only supported language codes and defaults to English", () => {
    expect(resolvePreferredLanguage("am")).toBe("am");
    expect(resolvePreferredLanguage("ti")).toBe("ti");
    expect(resolvePreferredLanguage("en")).toBe("en");
    expect(resolvePreferredLanguage("fr")).toBe("en");
    expect(resolvePreferredLanguage(undefined)).toBe("en");
    expect(resolvePreferredLanguage(null)).toBe("en");
  });

  it("initializes with the signed-in account's cached preference to avoid a language flash", async () => {
    vi.resetModules();
    window.sessionStorage.setItem(
      "bingo-admin-session",
      JSON.stringify({
        accessToken: "token",
        tokenType: "Bearer",
        user: { id: 1, preferredLanguage: "ti" },
      }),
    );
    const fresh = (await import("./i18n")).default;
    expect(fresh.language).toBe("ti");
  });

  it("falls back to English when the cached preference is unsupported", async () => {
    vi.resetModules();
    window.sessionStorage.setItem(
      "bingo-admin-session",
      JSON.stringify({
        accessToken: "token",
        tokenType: "Bearer",
        user: { id: 1, preferredLanguage: "fr" },
      }),
    );
    const fresh = (await import("./i18n")).default;
    expect(fresh.language).toBe("en");
  });

  it("updates the document language when the active language changes", async () => {
    await i18n.changeLanguage("am");
    expect(document.documentElement.lang).toBe("am");
    await i18n.changeLanguage("en");
    expect(document.documentElement.lang).toBe("en");
  });
});
