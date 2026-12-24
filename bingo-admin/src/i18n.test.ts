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

  it("translates gateway management navigation and financial-safety labels", () => {
    const labels = [
      "nav.paymentGateways",
      "Overview",
      "Gateway Devices",
      "Receiving Accounts",
      "Add Receiving Account",
      "Received Payments",
      "Unmatched Payments",
      "Verification Exceptions",
      "Reconciliation",
      "Settings",
      "Device name",
      "UNMATCHED",
      "UNVERIFIED",
      "SMS parsing and matching are operational evidence only. Verification and deposit posting are separate steps.",
    ];
    expect(i18n.getFixedT("en")("nav.paymentGateways")).toBe("Payment Gateways");
    for (const language of ["am", "ti"] as const) {
      const translate = i18n.getFixedT(language);
      for (const label of labels) {
        expect(translate(label), `${language}.${label}`).not.toBe(label);
      }
    }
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
    expect(i18n.getFixedT("am")("Review claim")).not.toBe("Review claim");
    expect(i18n.getFixedT("am")("Select a rejection reason")).not.toBe("Select a rejection reason");
    expect(i18n.getFixedT("am")("Approval credits the verified prize amount directly to the player's withdrawable wallet balance.")).not.toBe(
      "Approval credits the verified prize amount directly to the player's withdrawable wallet balance.",
    );
    expect(i18n.getFixedT("am")("Cancellation is available until the first draw, even when tickets have been sold.")).not.toBe("Cancellation is available until the first draw, even when tickets have been sold.");
  });

  it("translates prize-credit control and claim-restriction copy in both signed-in locales", () => {
    const requiredKeys = [
      "Prize credit control",
      "Emergency control for prize approval and wallet crediting.",
      "Prize credits are enabled",
      "Prize credits are suspended",
      "Validated claims can be approved. Approval credits the prize atomically to the player's transferable wallet balance.",
      "Claims remain visible and may be rejected, but cannot be approved while credits are suspended. Resuming does not automatically approve claims or credit historical entitlements.",
      "Last changed by {{actor}} on {{time}}",
      "Admin #{{id}}",
      "System",
      "Control version {{version}}",
      "Reason: {{reason}}",
      "Change reason (required)",
      "Suspend prize credits",
      "Resume prize credits",
      "Only Admins can change prize credit control.",
      "Unable to load prize credit control.",
      "Unable to update prize credit control.",
      "Resume prize credits?",
      "Suspend prize credits?",
      "Resuming allows future claim approvals. Historical pending entitlements still require explicit recovery.",
      "Suspending blocks claim approvals and prize credits until an Admin resumes this control.",
      "Prize credits are suspended. This claim cannot be approved until an Admin resumes crediting.",
      "View prize entitlement #",
      "Cancel",
      "Saving...",
      "Confirm",
    ];
    const english = i18n.getResourceBundle("en", "translation");

    for (const language of ["am", "ti"] as const) {
      const translations = i18n.getResourceBundle(language, "translation");
      for (const key of requiredKeys) {
        expect(english, `en.${key}`).toHaveProperty(key);
        expect(typeof translations[key], `${language}.${key}`).toBe("string");
        expect(translations[key].trim(), `${language}.${key}`).not.toBe("");
        expect(translations[key], `${language}.${key}`).not.toBe(key);
      }
    }
  });

  it("translates the reported backend errors in Amharic for the shared API error handler", () => {
    const expectedTranslations = [
      "A different eligible staff member must verify this deposit. Assign it to another verifier.",
      "Automatic claim processing has not resolved every eligible winning ticket. Retry or investigate claim recovery before settling the session.",
      "Automatic claim processing or historical recovery is incomplete. Do not record an expired disposition; investigate or retry processing.",
      "Prize settlement is disabled by the environment setting. Ask an operator to enable the settlement gate, then retry.",
      "A different Admin must approve this resume request. Sign in with another eligible Admin account.",
      "This resume request is no longer current. Refresh the policy and review the latest request.",
      "Prize settlement is already enabled. Refresh the policy to see its current state.",
      "The withdrawal amount is outside the current per-request range. Check the limits shown on the withdrawal page and enter an eligible amount.",
    ];
    const amharic = i18n.getFixedT("am");
    for (const english of expectedTranslations) {
      expect(amharic(english)).not.toBe(english);
    }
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
      "Search claim, player, ticket, or session",
      "Review & approve",
      "Review claim",
      "Game session",
      "Draw history through claim",
      "Select a validation note",
      "Claimed pattern does not match the ticket.",
      "Approval credits the verified prize amount directly to the player's withdrawable wallet balance.",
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
      "Deposit review activity",
      "Deposit ID",
      "Bank statement payment reference",
      "Bank transaction reference",
      "Verify and deposit",
      "Review submitted claims and record validation evidence.",
      "A player receipt or review note is not payment evidence. Use an independently reconciled bank statement entry.",
      "PAYMENT_REFERENCE_NOT_FOUND",
      "PAYMENT_REFERENCE_MISMATCH",
      "PAYMENT_NOT_SETTLED",
      "Only create entries from the synthetic QA statement fixture. This does not confirm real settlement.",
      "Prize credit activity",
      "Prize wallet credits are filtered by creation date.",
      "Prize credit",
      "Record evidence that you verified the external transfer before completing this withdrawal.",
      "Enter the external transfer reference before completing this withdrawal.",
      "This external transfer reference is already recorded for this payout provider. Check the reference and request.",
      "You cannot review your own withdrawal request.",
      "This deposit amount is above the current limit. Enter a smaller amount.",
      "This deposit amount is below the current minimum.",
      "Enter a deposit amount with no more than two decimal places.",
      "The selected receiving account is inactive. Choose an active account.",
      "The selected account is not enabled for player deposits.",
      "Record a reconciled bank statement entry before verifying this deposit.",
      "This bank statement entry is already linked to another deposit.",
      "This deposit is not eligible for verification in its current status. Refresh the record.",
      "A receiving account is already bound to this deposit.",
      "Bind and verify the company Telebirr account before approval.",
      "Add supporting evidence before linking the company Telebirr account to this deposit.",
      "This deposit is not eligible for receiving-account remediation.",
      "Receiving-account management is unavailable until encryption is configured.",
      "The selected receiving account is not approved for player deposits.",
    ];
    const untranslated = keys.filter((key) => english[key] === tigrinya[key]);

    expect(untranslated).toEqual([]);
  });
  it("keeps live Admin money workflows translated in Tigrinya", () => {
    const english = i18n.getResourceBundle("en", "translation");
    const tigrinya = i18n.getResourceBundle("ti", "translation");
    const sharedEnglishTerms = new Set([
      "ETB",
      "JSON",
      "PIN",
      "API",
      "BINGO!",
      "Sunset Bingo",
    ]);
    const workflowPattern = /deposit|withdraw|wallet|transfer|payment|payout|prize|claim|refund|reference/i;
    const workflowKeys = Object.keys(english).filter(
      (key) => workflowPattern.test(key) && !sharedEnglishTerms.has(key),
    );
    const untranslated = workflowKeys.filter(
      (key) => typeof tigrinya[key] !== "string" || tigrinya[key] === english[key],
    );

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
    expect(translateAdminValue("TICKET_REFUND_CREDIT", amharic)).toBe("የቲኬት ተመላሽ");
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
