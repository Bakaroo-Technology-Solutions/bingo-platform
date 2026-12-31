import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { spawnSync } from "node:child_process";
import { test } from "node:test";

import {
  getPlatformAvailabilityCopy,
  getPlatformAvailabilityState,
  getSupportChannels,
  isPlatformAvailable,
  type SiteConfig,
  type SupportMetadata,
} from "../src/config/site";

const unavailablePlatforms: SiteConfig["platforms"] = {
  android: { availability: "comingSoon", url: null },
  ios: { availability: "comingSoon", url: null },
};
const readSource = (path: string) => readFileSync(new URL(path, import.meta.url), "utf8");

test("DEV defaults to the strict local website port", () => {
  const result = spawnSync(process.execPath, ["--input-type=module", "-e", `
    const { default: config } = await import("./astro.config.mjs");
    if (config.site !== "http://localhost:5174" ||
        config.server.host !== "127.0.0.1" || config.server.port !== 5174 ||
        config.vite.server.strictPort !== true) process.exit(1);
  `], {
    cwd: new URL("..", import.meta.url),
    env: { ...process.env, PUBLIC_DEPLOY_ENVIRONMENT: "dev", PUBLIC_SITE_URL: "" },
    encoding: "utf8",
  });
  assert.equal(result.status, 0, result.stderr);
});

test("QA defaults to its separate local website port", () => {
  const result = spawnSync(process.execPath, ["--input-type=module", "-e", `
    const { default: config } = await import("./astro.config.mjs");
    if (config.site !== "http://127.0.0.1:4321" ||
        config.server.port !== 4321 || config.vite.server.strictPort !== true) process.exit(1);
  `], {
    cwd: new URL("..", import.meta.url),
    env: { ...process.env, PUBLIC_DEPLOY_ENVIRONMENT: "qa", PUBLIC_SITE_URL: "" },
    encoding: "utf8",
  });
  assert.equal(result.status, 0, result.stderr);
});

test("page canonical origins match the DEV and QA server defaults", () => {
  for (const [environment, origin] of [["dev", "http://localhost:5174"], ["qa", "http://127.0.0.1:4321"]]) {
    const result = spawnSync(process.execPath, ["--import", "tsx", "--input-type=module", "-e", `
      import { siteConfig } from "./src/config/site.ts";
      if (siteConfig.siteUrl !== ${JSON.stringify(origin)}) process.exit(1);
    `], {
      cwd: new URL("..", import.meta.url),
      env: { ...process.env, PUBLIC_DEPLOY_ENVIRONMENT: environment, PUBLIC_SITE_URL: "" },
      encoding: "utf8",
    });
    assert.equal(result.status, 0, result.stderr);
  }
});

test("build environments reject aliases, production URLs in QA, and non-production indexing", () => {
  const check = (environment: string, siteUrl: string, indexable = "false") =>
    spawnSync(process.execPath, ["--input-type=module", "-e", "import('./astro.config.mjs')"], {
      cwd: new URL("..", import.meta.url),
      env: {
        ...process.env,
        PUBLIC_DEPLOY_ENVIRONMENT: environment,
        PUBLIC_SITE_URL: siteUrl,
        PUBLIC_SITE_INDEXABLE: indexable,
      },
      encoding: "utf8",
    });

  assert.equal(check("qa", "http://127.0.0.1:4321").status, 0);
  assert.equal(check("prod", "https://bingo.bakaroo.com").status, 0);
  assert.notEqual(check("test", "http://127.0.0.1:4321").status, 0);
  assert.notEqual(check("qa", "https://bingo.bakaroo.com").status, 0);
  assert.notEqual(check("qa", "http://127.0.0.1:4321", "true").status, 0);
  assert.notEqual(check("prod", "https://localhost:4321").status, 0);
});

test("platform links require an explicitly released platform and an HTTP(S) URL", () => {
  assert.equal(isPlatformAvailable({ availability: "comingSoon", url: "https://example.test/app" }), false);
  assert.equal(isPlatformAvailable({ availability: "released", url: null }), false);
  assert.equal(isPlatformAvailable({ availability: "released", url: "javascript:alert(1)" }), false);
  assert.equal(isPlatformAvailable({ availability: "released", url: "https://example.test/app" }), true);
});

test("unavailable releases use coming-soon copy without download or beta invitations", () => {
  const copy = getPlatformAvailabilityCopy(unavailablePlatforms);

  assert.equal(copy.hasAvailablePlatform, false);
  assert.equal(copy.primaryActionLabel, "Check availability");
  assert.equal(copy.message, "Android and iOS releases are coming soon.");
  assert.match(copy.faqAnswer, /No download links are available yet/);
  assert.doesNotMatch(copy.faqAnswer, /download (?:the Android app|for Android)|join .*iOS|TestFlight/i);
});

test("release copy distinguishes an available platform from one coming soon", () => {
  const copy = getPlatformAvailabilityCopy({
    android: { availability: "released", url: "https://example.test/android" },
    ios: { availability: "comingSoon", url: null },
  });

  assert.deepEqual(copy.available, ["android"]);
  assert.deepEqual(copy.comingSoon, ["ios"]);
  assert.equal(copy.message, "Android is available now. iOS is coming soon.");
  assert.equal(copy.primaryActionLabel, "Get the app");
});

test("missing support configuration yields no contact links", () => {
  const noSupport: SupportMetadata = {
    email: null,
    telegramUrl: null,
    whatsappUrl: null,
  };

  assert.deepEqual(getSupportChannels(noSupport), []);
});

test("availability state treats a released platform without a valid URL as unavailable", () => {
  const state = getPlatformAvailabilityState({
    android: { availability: "released", url: "invalid-destination" },
    ios: { availability: "comingSoon", url: null },
  });

  assert.deepEqual(state.available, []);
  assert.deepEqual(state.comingSoon, ["android", "ios"]);
  assert.equal(state.hasAvailablePlatform, false);
});

test("public win guidance reflects automatic evaluation without claiming a payout time", () => {
  const home = readSource("../src/pages/index.astro");
  const terms = readSource("../src/pages/terms.astro");
  const faq = readSource("../src/pages/index.astro");
  const download = readSource("../src/pages/download.astro");

  assert.match(home, /game evaluates completed patterns against the official draw/i);
  assert.match(terms, /Eligible prizes are credited to a Player wallet under the implemented validation and settlement rules/i);
  assert.match(faq, /Are wins checked automatically\?/i);
  assert.match(faq, /Wins are evaluated automatically against the official draw/i);
  assert.match(download, /win results together in the app/i);
  assert.doesNotMatch(`${home}\n${terms}`, /submit (?:a|your) win claim/i);
  assert.doesNotMatch(download, /claims together in the app/i);
  assert.doesNotMatch(`${home}\n${terms}`, /within \d+ (?:minutes?|hours?|days?)/i);
});

test("privacy draft and account-deletion page do not contradict on an unpublished process", () => {
  const privacy = readSource("../src/pages/privacy.astro");
  const deletion = readSource("../src/pages/account-deletion.astro");

  assert.match(privacy, /does not define an account-deletion request process or retention outcome/i);
  assert.match(deletion, /account deletion information/i);
  assert.doesNotMatch(privacy, /No deletion workflow is published here/i);
  assert.doesNotMatch(deletion, /will be deleted|will be removed|within \d+ (?:days?|hours?)/i);
});

test("homepage phone preview uses a section heading and APK metadata docs match the config", () => {
  const phonePreview = readSource("../src/components/PhonePreview.astro");
  const websiteReadme = readSource("../README.md");

  assert.match(phonePreview, /variant === "hero"[\s\S]*?<h2 class="phone-preview__title">/);
  assert.doesNotMatch(websiteReadme, /PUBLIC_ANDROID_APK_URL|PUBLIC_APP_VERSION|PUBLIC_ANDROID_APK_SIZE|PUBLIC_ANDROID_RELEASE_DATE|PUBLIC_ANDROID_APK_SHA256/);
  assert.match(websiteReadme, /no configuration variables for those fields are supported/i);
});

test("Download page labels platform links and app preview before their subsection headings", () => {
  const download = readSource("../src/pages/download.astro");
  const platformPanels = readSource("../src/components/PlatformPanels.astro");
  const phonePreview = readSource("../src/components/PhonePreview.astro");

  assert.match(
    download,
    /<section class="download-grid" aria-labelledby="download-section-heading">\s*<h2 id="download-section-heading" class="visually-hidden">Platform links and app preview<\/h2>[\s\S]*?<PlatformPanels \/>[\s\S]*?<PhonePreview variant="download" \/>/,
  );
  assert.match(platformPanels, /<h3>\{platform\.title\}<\/h3>/);
  assert.match(phonePreview, /<h2 class="phone-preview__title">[\s\S]*?<h3 class="phone-preview__title">/);
});
