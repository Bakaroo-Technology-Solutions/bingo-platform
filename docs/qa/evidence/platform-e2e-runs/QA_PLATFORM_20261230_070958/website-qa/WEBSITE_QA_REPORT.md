# Website Component QA — QA_PLATFORM_20261230_070958

**Execution:** 2026-12-30, approximately 07:17–07:24 America/New_York  
**Component:** checked-out `bingo-website` Astro site  
**Source commit:** `6be7dffd363ed872f4268292ca8292efe17bcc35`  
**Website source fingerprint:** `b182f5ddc4d0a094b862b88ce54f1fab86e174ac751faf8463b7b757d3f2bb20` (25 tracked website files)  
**Website worktree:** clean; no application source edits made. The repository has unrelated pre-existing changes outside `bingo-website`.

## Verdict

- **Local rendering and route smoke: PASS.** Actual Astro UI rendered on a verified IPv4 loopback listener. Seven HTML routes and `robots.txt` returned HTTP 200; the deliberate missing route returned HTTP 404. Internal paths and fragments resolved, and the tested widths had no horizontal overflow.
- **Website component QA: FAIL.** Confirmed findings are recorded in [WEBSITE_DEFECTS.md](WEBSITE_DEFECTS.md): release-state copy conflicts with visible unavailable store states; claim-flow wording conflicts with the current platform readiness record; privacy/deletion wording is contradictory; the home-page heading outline skips a level; and the website README documents environment settings not implemented by the checked-out config.
- **Production public-content/store approval: BLOCKED.** The current repository release decision remains NO-GO. Production store/support links, final legal/product/finance wording, and approval evidence were not available and were not accessed or inferred. This local run is not production certification.

## Environment and gate

The same-run preflight already existed at `docs/qa/evidence/platform-e2e-runs/QA_PLATFORM_20261230_070958/readiness.json` (generated `2026-12-30T12:14:22.3881720+00:00`). It reports `FunctionalInfrastructure: READY`, but `Website: BLOCKED` at that time because port 4321 had no listener. That existing artifact was preserved. A second preflight was not run because the preflight script refuses an existing run ID and its fixed remediation-report path already exists; writing another run directory would violate this task's output boundary.

Using the repository-pinned Node.js 22.23.4, the normal command was started from `bingo-website` as `npm run dev -- --host 127.0.0.1 --port 4321 --strictPort`, with the local canonical URL set to `http://127.0.0.1:4321/`, indexing disabled, and store/support destinations unset. Before browser interaction, the actual listener was verified as exactly `127.0.0.1:4321`, owned by `node.exe` running the repository's Astro dev command with the explicit host/port/strict-port arguments. An HTTP request without redirect following returned 200, canonical URL `http://127.0.0.1:4321/`, and `noindex,nofollow`.

The existing Playwright context was reused (it exposed only an `about:blank` tab and the current loopback page during this test). Its retained network history was filtered for HTTPS and non-loopback HTTP destinations; no external destination requests were present. All website navigation and browser-side link checks were restricted to `127.0.0.1:4321`. No credentials, customer data, support messages, financial actions, downloads, provider calls, or remote applications were used.

## Validation and browser coverage

| Area | Result | Evidence |
|---|---|---|
| `npm run check` | **PASS** — 18 files, 0 errors, 0 warnings, 0 hints | Script output recorded in this report |
| `npm run validate:links` | **PASS** — configured links valid or intentionally unavailable | No external link was opened |
| `npm run build` | **PASS** — 7 static pages built | Normal Astro output; no application source change |
| Home and navigation | **PASS** — mobile menu opened by click and keyboard; Apps navigation worked; skip link moved to `#main` | `home-mobile.png`, `home-tablet.png`, `home-desktop.png` |
| Routes and local navigation | **PASS** — `/`, `/download/`, `/help/`, `/account-deletion/`, `/privacy/`, `/terms/`, `/responsible-play/`; all 200 | Browser navigation and same-origin GET checks |
| Internal links/fragments | **PASS** — internal paths 200; all tested fragments resolve; no empty accessible link names | Browser-side same-origin crawl |
| Download/referral | **PASS, LIMITED** — Android and iOS show “Coming soon”; no store links/APK metadata are configured; synthetic `ABC123` banner rendered without an outbound link | `download-mobile.png`, `download-referral-preview.png` |
| Support/account deletion | **PASS for safe unavailable state; content finding recorded** — support contacts absent; no message sent; deletion page offers only a `/help/` fallback | `help-mobile.png`, `account-deletion-mobile.png` |
| Privacy/terms/responsible play | **FAIL / BLOCKED for approval** — draft markers visible; content conflicts/gaps detailed below | `privacy-mobile.png`, `terms-mobile.png`, `responsible-play-mobile.png` |
| Responsive rendering | **PASS** — 360×800, 390×844, 768×1024, and 1440×1000; no horizontal overflow; mobile navigation at narrow/tablet widths and desktop navigation at 1440 | Responsive DOM metrics; mobile/tablet/desktop screenshots |
| Accessibility basics | **FAIL, LIMITED** — visible keyboard focus and skip link pass; no missing image alt text or unnamed links; one heading-level skip on home | Browser DOM/focus evidence; see defect WEB-DEF-04 |
| Metadata/indexing | **PASS for local preview** — unique route titles/H1s, loopback canonical, `noindex,nofollow`; `/robots.txt` disallows indexing; favicon and OG SVG return 200 | Browser DOM and same-origin resource checks |
| Missing route | **PASS** — `/qa-not-a-real-route/` returns 404 as expected | `not-found.png` |
| Network/console | **PASS, LIMITED** — no external destinations; no current errors after final navigation. Cumulative context history included expected 404 probe entries and prior-context noise; not treated as application JS failures | Playwright request/console queries |

Contrast spot checks of the site palette against the dark base color measured 17.43:1 for primary text, 12.21:1 for muted text, 13.23:1 for gold links, and 14.72:1 for focus color. These are token-level spot checks, not a full WCAG audit: gradient/composited backgrounds, all states, zoom, and assistive-technology behavior were not certified.

## Confirmed defects and approval gaps

1. Homepage and download descriptions state Android download/iOS TestFlight availability while both platform panels say “Coming soon” and have no links. The unavailable state itself is safe, but the surrounding copy is contradictory.
2. The home page and draft Terms tell users to submit win claims. The current platform release-readiness record explicitly says this wording conflicts with automatic claim evaluation behavior and requires Product/Legal approval before publication.
3. Privacy says no deletion workflow is published, while `/account-deletion/` describes an email request and deletion/retention outcome. The local support configuration is empty, so the deletion page cannot provide a configured email action or verified contact.
4. Home page skips from H1 to an H3 (“A look inside Sunset Bingo”) before the next H2.
5. `bingo-website/README.md` lists APK metadata variables such as `PUBLIC_ANDROID_APK_URL`, `PUBLIC_APP_VERSION`, size, release date, and checksum; the checked-out `src/config/site.ts` does not read or render those fields.

The run also identifies unresolved approval questions for numeric legal age/eligibility, deposits and verification, fees/restrictions, prize/payout settlement, withdrawals, supported providers, account deletion/retention, support availability, store listings, production canonical host, and indexing. Absence of public text is not treated as evidence of an approved policy.

## Evidence and limitations

Redacted browser screenshots and `website-runtime-evidence.json` are in ignored storage:
`test-results/qa-runs/QA_PLATFORM_20261230_070958/website-qa/`.

External store/support destinations were not configured for the local preview and were not contacted. APK metadata and production link correctness therefore remain **BLOCKED / NOT VERIFIED**. Actual browser zoom and a full accessibility conformance audit were **NOT_EXECUTED**. No production readiness recommendation is made from the successful local build or render smoke.
