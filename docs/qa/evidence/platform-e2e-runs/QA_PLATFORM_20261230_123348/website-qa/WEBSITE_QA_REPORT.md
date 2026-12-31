# Website QA Report

## Run identity and disposition

| Field | Value |
|---|---|
| Parent run | `QA_PLATFORM_20261230_123348` |
| Source commit | `e58d792cdad724f8dc8723b3d6c58360ae14073d` |
| Source fingerprint | `2B5219C38B50F480480F911639E204E01F1A18777C5F303A5058D8740172AE0C` |
| Component | `bingo-website` — static Astro site |
| Allowed application target | `http://127.0.0.1:4321` only |
| Test window | 2026-12-30 12:38–12:52 ET |
| Source edits | None |

**Website module result: FAIL (one confirmed low-severity accessibility defect).** The pinned scripts and all seven public HTML routes rendered successfully on the verified loopback preview. Actual browser coverage confirmed local-only navigation/network, safe unavailable store/support states, draft notices, responsive layout, and keyboard operation. The Download page has a visible heading-level skip (`H1` to `H3`), recorded as `WEB-DEF-06`.

**Local rendering readiness:** PASS with the heading defect noted; static checks/build and route rendering succeeded. **Production public-content/store approval:** BLOCKED. Terms and Privacy remain drafts, and Product/Legal/Operations approvals, verified public support contacts, approved store destinations/metadata, production canonical host, and indexing decision are not evidenced. This is not a production-readiness or legal certification.

The current 125-case source matrix contributed **19 unique Website scenario IDs**. The Website environment scenario was attempted twice: attempt 1 was BLOCKED because no preview listener existed; attempt 2 passed after the repository-pinned Astro dev server was started on `127.0.0.1:4321`. Final unique-ID status is **18 PASS, 1 BLOCKED** (`WEB-APPROVAL-01`). Across attempts: 18 PASS and 2 BLOCKED. `WEB-DEF-06` is a defect finding, not a repurposed matrix scenario ID.

## Execution and actual browser coverage

1. Read the current shared QA instructions, repository branch/deployment policy, Website README, current runbook/matrix, current release-readiness decision, blockers/approvals, finance controls, and relevant product inventory.
2. Confirmed HEAD and the run manifest match the requested commit/fingerprint. The current-source `FunctionalInfrastructure` preflight was already recorded as READY in the parent run.
3. Ran `Test-LocalQAEnvironment.ps1 -RequestedScope Website` before browser interaction. At that time there was no listener on 4321, so Website was BLOCKED. Ran the Website checks using the repository-pinned Node.js 22.23.4 and then started only `astro dev --host 127.0.0.1 --port 4321`.
4. Re-ran the preflight before browsing. It verified the Astro listener/process, page response, and loopback canonical origin; Website readiness was READY. No application login was requested, no application credentials were submitted, and no real or external user data was used.
5. Used Playwright against the verified loopback URL. Opened `/`, `/download/`, `/help/`, `/account-deletion/`, `/privacy/`, `/terms/`, `/responsible-play/`, `/robots.txt`, and the local `/og-image.svg`. The seven HTML routes returned HTTP 200; `robots.txt` and `og-image.svg` returned 200; the deliberate `/qa-not-a-real-route/` probe returned 404 without a remote redirect.
6. Exercised the homepage “Check availability” CTA to `/download/`, footer Help navigation, the Help-to-account-deletion route, FAQ disclosure, and mobile menu keyboard operation (Tab focus, Space to open, Tab to Overview, Enter to navigate to `/#overview`).
7. Checked 320×780, 390×844, 768×1024, and 1440×1000 viewports. No horizontal overflow was observed. A native browser 200% zoom audit, screen-reader audit, and full WCAG audit were not performed; the responsive-width checks are not represented as a native zoom test.
8. Captured raw screenshots, browser snapshots, DOM audit results, console output, and network output under the ignored run folder. The Astro dev server was stopped after testing; port 4321 has no listener.

Microsoft Playwright MCP initially reported that its shared browser was already in use; the available Playwright browser session was used successfully instead. Screenshots include the Astro development toolbar overlay; this is preview tooling, not page content.

## Current-run results

| Area | Result |
|---|---|
| Pinned Node / project checks | Node 22.23.4 matched `.node-version`; `npm run check` passed with 0 errors, 0 warnings, 0 hints. |
| Website regression script | `npm test`: 8/8 tests passed. |
| Configured link validation | `npm run validate:links`: passed; public links were valid or intentionally unavailable. This script did not contact external destinations. |
| Static build | `npm run build`: passed; seven static pages built, plus the `robots.txt` resource. |
| Actual routes | All seven HTML routes returned 200 on loopback; page title, canonical, `noindex,nofollow`, and rendered page content were inspected. |
| Unavailable download state | Android and iOS both show “Coming soon”; no actionable store/download links or APK version/size/date/checksum metadata are rendered. |
| Support and deletion | No verified support channel is configured or linked. Help and account deletion clearly state that requests cannot currently be submitted through the site. No message was sent. |
| Legal / responsible play | Terms and Privacy visibly retain draft/operator-review notices. Responsible-play copy says adults only; a jurisdiction-specific age threshold and legal approval remain unverified. |
| Local navigation and accessibility basics | CTA, footer navigation, FAQ disclosure, and mobile menu keyboard interaction worked. Visible focus outline was present. No `<img>` without `alt` was found; the inspected pages had no content `<img>` elements. |
| Responsive rendering | No horizontal overflow at the four tested viewport sizes. Sampled theme-token contrast ratios: body text/page 17.43:1, muted text/page 12.21:1, link/page 13.23:1, focus/page 14.72:1, dark CTA on amber 10.10:1 and coral 7.88:1. These are spot checks, not a complete contrast audit. |
| Heading semantics | **FAIL — `WEB-DEF-06`, Low.** The visible Download page heading sequence jumps from H1 to H3 for the platform cards and preview title. Other reviewed pages, including Home, had the intended heading outline. |
| Metadata/indexing | Local pages use `noindex,nofollow`; `/robots.txt` says `User-agent: *` / `Disallow: /`. Canonical and `og:url` resolve to loopback `http://localhost:4321`, not the exact browser host `127.0.0.1`; this remains local/non-indexable. Production host/indexing configuration is BLOCKED. |
| Network / console | Captured application requests were loopback-only; no non-loopback request was observed. Two console errors were the deliberate unknown-route 404 and the browser’s `/favicon.ico` probe; the declared `/favicon.svg` loaded successfully. No application JavaScript error or warning was observed. |
| External destinations | Store/download/provider/support URLs were not followed or probed. No external href was rendered in the default configuration. Production destination verification is BLOCKED by the local-only policy and absent approval evidence. |

## Prior Website resolution retests

These are **current-run observations**, not inherited historical PASS results:

- **`WEB-CONT-001` — PASS for public copy only.** Current Terms say the Player purchase flow is available only when enabled for that build, state that guarded QA disables the controls, and retain server-side eligibility checks. This aligns with current D15 and the blockers record. No Player purchase or financial operation was attempted.
- **Earlier automatic win-claim wording — no stale manual-claim instruction observed.** Home and Terms describe automatic evaluation against the official draw and qualify prize credit by implemented validation/settlement rules. There is no payout timing or cash-settlement promise. Current Finance documentation says Admin approval creates the wallet entitlement/credit; Product/Finance/Legal should explicitly approve whether the public qualifier is sufficiently clear before release.
- **Legal/draft state — PASS.** Terms and Privacy visibly remain drafts/operator-review content.
- **Privacy/deletion consistency — PASS.** Privacy does not promise a deletion workflow or outcome; Help and Account deletion both say requests cannot currently be submitted because verified support is unavailable.
- **Home preview heading correction — PASS on Home.** The visible Home heading outline uses H1/H2/H3 in order; the separately found H1-to-H3 skip is on Download only.
- **Release/APK metadata and support gating — PASS for the unavailable local state.** Both platforms and all support channels remain unavailable without invented placeholders; APK metadata fields are not supported/documented as configurable Website content.

The 2026-12-26 release-readiness decision remains NO-GO and the current blockers record leaves public Website/store approvals open. The local browser and repository checks do not change that release disposition.

## Evidence

Reviewable reports are in this directory. Raw artifacts are in the ignored folder `test-results/qa-runs/QA_PLATFORM_20261230_123348/website-qa/`:

- Screenshots: `home-mobile-390.png`, `home-tablet-768.png`, `home-desktop-1440x1000.png`, `download-mobile-390.png`, `help-mobile-390.png`, `account-deletion-mobile-390.png`, `privacy-mobile-390.png`, `terms-mobile-390.png`, `responsible-play-mobile-390.png`, and `not-found.png`.
- Browser records: `network-requests.txt`, `network-requests-final.txt`, `console-messages.txt`, `console-messages-final.txt`, `playwright-snapshots/`.
- Focused DOM evidence: `home-heading-audit.json`, `download-heading-audit.json`, and `terms-content-audit.json`.
- Run preflights: `preflight-before.json` and `poststart/readiness.json` (with the companion remediation reports).

Database verification is not applicable to this independent static Website test. No website source, configuration, policy, matrix, or test-data registry was changed.

## Recommendation

Keep the Website non-indexable and do not describe the site, stores, or public policies as production approved. Resolve `WEB-DEF-06`; obtain Product/Finance/Legal review of the public win/prize text and age/eligibility wording; and obtain verified support/store/canonical/indexing decisions before public release. The native 200% zoom and full accessibility audit remain unverified.
