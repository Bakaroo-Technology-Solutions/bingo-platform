# Website Local QA Smoke

- **Run:** `QA_PLATFORM_20261229_164620`
- **Date:** 2026-12-29
- **Component:** `bingo-website` Astro local preview
- **Target:** `http://127.0.0.1:4321` only
- **Source commit:** `d9fc5318642002ed0878201092d74da6d8e30621`
- **Website source fingerprint:** `9142FF8F7CB034A9285B721E7777C5669658042DEAFBE409F7903CEA0D9C78E0` (SHA-256 over sorted `bingo-website/src` relative paths and per-file SHA-256 values)
- **Test mode:** Read-only browser smoke; no authentication, forms, external links, downloads, source edits, builds, or process changes.

## Decision

**Local rendering readiness: PASS.** The pre-existing Website preflight result for this run is `PASS`; it verified the Astro process on port 4321 and a loopback canonical origin. Actual browser interaction confirmed the home page, mobile menu, and sampled internal routes rendered from `127.0.0.1:4321`. All 169 captured browser network entries were to that loopback origin and returned HTTP 200 or 304. Console evidence reports 0 errors and 0 warnings.

**Public-content usability: FAIL.** The account-deletion page instructs players to email support, while the Help page says verified support details are “coming soon” and provides no email or other contact link. A player cannot follow the published deletion instructions with the current configuration. Also, the home/download copy invites users to download/join the Android/iOS release while both platform panels show “Coming soon” and expose no links.

**Production public/store approval: BLOCKED.** Privacy and terms are visibly marked as drafts requiring operator review. The repository’s current release-readiness decision is NO-GO and identifies public website/store metadata and policy approvals as open. APK metadata, approved store destinations, approved support channels, and legal/product acceptance were not established by this smoke. No legal or production-readiness certification is made.

## Scope and observed behavior

- Loaded `http://127.0.0.1:4321/` in a new isolated browser context after reviewing the supplied current preflight (`Website: PASS`; full-platform scope: `BLOCKED`).
- Visited only local website routes: `/`, `/download/`, `/help/`, `/account-deletion/`, `/terms/`, `/privacy/`, `/responsible-play/`. Each route returned HTTP 200.
- Exercised the mobile navigation disclosure and a keyboard Tab step. Focus moved to a visible link with a 3px yellow focus outline.
- Tested 390×844 mobile and 1280×900 desktop viewports. No horizontal overflow was observed; desktop navigation and mobile disclosure were present.
- The home page had one H1, a main landmark, footer, and `noindex,nofollow`. The current canonical value is `http://localhost:4321/`, still loopback but not the exact `127.0.0.1` browser origin.
- The home page contained no `<img>` elements, so image alt-text coverage was not applicable to that page. No automated contrast, zoom, or screen-reader audit was run.
- No external app, download, store, payment, support, or other remote endpoint was followed or contacted. No external link/store metadata was certified.

## Evidence

All raw browser captures are in the ignored run folder:

- `test-results/qa-runs/QA_PLATFORM_20261229_164620/website-home-desktop-1280.png` — verified full-page desktop screenshot.
- `test-results/qa-runs/QA_PLATFORM_20261229_164620/website-home-mobile.png` — full-page mobile screenshot.
- `test-results/qa-runs/QA_PLATFORM_20261229_164620/website-home-desktop-verified.png` — verified full-page screenshot at the initial desktop-sized viewport.
- `test-results/qa-runs/QA_PLATFORM_20261229_164620/website-network-routes.txt` — 169 requests; all `127.0.0.1:4321`, all 200/304.
- `test-results/qa-runs/QA_PLATFORM_20261229_164620/website-console-routes.txt` — 16 messages; zero errors and warnings.
- Initial home-only network and console captures are `website-network-initial.txt` and `website-console-initial.txt`.

`website-home-desktop.png` in the same raw folder is a blank capture from a separate Playwright context and is **not** valid screenshot evidence. Use the verified screenshot filenames above.

## Limitations / next action

This is a bounded browser smoke, not full website acceptance. No project check, link-validation script, build, external link validation, full route/404 matrix, browser zoom/contrast audit, or product/legal review was run. Obtain approved support details and approved store/build metadata; resolve the account-deletion/support mismatch and availability wording; then have Product/Legal/Operations approve the public content before release.
