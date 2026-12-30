import assert from "node:assert/strict";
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
