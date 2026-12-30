# Website QA Retest Report

**Parent run:** `QA_PLATFORM_20261230_085314`  
**Attempt:** `website-regression-retest-02`  
**Source commit:** `5aff9836d25baf86acba3db2dd2f2dfa7f50aec5`  
**Source fingerprint:** `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`  
**Executed:** 2026-12-30, approximately 09:31–09:47 local time (UTC−05:00)  
**Target:** `http://127.0.0.1:4321` only  
**Component result:** **BLOCKED for public release** — bounded local rendering checks passed, but one confirmed public-content discrepancy and outstanding approval/configuration gates remain.

## Scope and evidence level

This was a Website-only regression retest. The shared local-environment gate reported Website `READY`, with the exact parent commit/fingerprint and repository-pinned Node.js `22.23.4`. Preview PID `40272` was bound to `127.0.0.1:4321` and was stopped after testing; the port was verified closed.

- **LOCAL_BROWSER:** Playwright interaction with the rendered static Astro site. It is not `REAL_UI_E2E`: no application API, database, authenticated user, or financial state was exercised.
- **STATIC:** Existing website regression, link validation, Astro diagnostics/build, and comparison with current QA/product/finance documents.
- No credentials, real user data, external application links, downloads, payment providers, or support requests were used.
- The worktree was already dirty at the start. This attempt did not edit application source, public content, configuration, policy, or the parent checkpoint.

## Results

| Check | Result | Evidence |
|---|---|---|
| Local Website preflight | PASS — Website `READY`; loopback canonical origin verified | `readiness.json` |
| `npm test` | PASS — 8/8 | STATIC |
| `npm run validate:links` | PASS — configured links valid or intentionally unavailable | STATIC |
| `npm run check` | PASS — 20 Astro files, 0 errors/warnings/hints | STATIC |
| `npm run build` | PASS — 7 static routes built | STATIC |
| Implemented routes | PASS — `/`, `/download/`, `/help/`, `/privacy/`, `/terms/`, `/responsible-play/`, `/account-deletion/`; all rendered locally. `/robots.txt` returned 200. | LOCAL_BROWSER |
| Unknown route | PASS — `/not-a-route/` returned the expected 404 | LOCAL_BROWSER |
| Automatic win wording | PASS — homepage FAQ and copy state wins are evaluated automatically against the official draw; eligible wallet prizes remain conditional on implemented validation/settlement rules. No payout timing or cash payout promise appeared. | LOCAL_BROWSER; screenshots below |
| Legal draft retention | PASS — Terms and Privacy visibly remain drafts/operator-review content | LOCAL_BROWSER |
| Privacy/deletion consistency | PASS — Privacy says it does not define a deletion request process or retention outcome; account deletion and Help say requests cannot currently be submitted through the site because verified support is unavailable. | LOCAL_BROWSER |
| Homepage heading hierarchy | PASS — one H1; PhonePreview title is H2 at mobile/tablet widths | LOCAL_BROWSER |
| APK metadata documentation | PASS — README accurately says the site does not support APK version, size, release-date, or checksum configuration fields | STATIC |
| Availability/support state | PASS — Android/iOS are “coming soon”; no release destinations or support contacts were configured or invented; Help and deletion show unavailable states | LOCAL_BROWSER + STATIC |
| Keyboard navigation | PASS — Tab focused the skip link with visible 3px outline, then the brand and menu; Enter opened the menu, Tab reached “Apps,” Enter navigated to `/download/` | LOCAL_BROWSER |
| Responsive rendering | PASS — all seven HTML routes checked at 390px with no horizontal overflow; homepage also checked at 640, 768, and 1280px with no horizontal overflow | LOCAL_BROWSER |
| Metadata/indexing | PASS for local preview — route canonicals use the loopback origin; HTML carries `noindex,nofollow`; `/robots.txt` returns `Disallow: /` | LOCAL_BROWSER |
| Link/navigation locality | PASS — homepage internal paths and fragment targets resolve; zero external anchors were rendered in this safe-unavailable build. No external link was followed. | LOCAL_BROWSER + STATIC |
| Console/network | PASS with noted expected negative-route noise — successful app/resource requests observed were loopback-only; current homepage console had no errors. The intentionally requested 404 route logged its 404. The browser also logged `/favicon.ico` 404 while visiting non-HTML/error content; the page-declared `/favicon.svg` returned 200. | LOCAL_BROWSER |
| In-app ticket purchase claim | **FAIL — WEB-CONT-001, Medium** | LOCAL_BROWSER + current product inventory |
| Production content/store approval | BLOCKED — not established by this local retest | Current release-readiness decision and blocker register |

### Confirmed content defect

The Terms page says, in present tense, “Players join an available session and buy a ticket inside the app.” The homepage “Get your ticket” steps likewise direct players to select a ticket. Current product documentation records the Player ticket UI as preview-only, with purchase unavailable in that UI (`master-business-domain-inventory.md`, D15; `platform-e2e-scenario-matrix.md`, GAME-04). This could tell a prospective user that an in-app purchase flow is available when it is not. See `WEBSITE_DEFECTS.md` and `evidence/terms-ticket-flow-390.png`.

No application change was made. Product/Legal should approve accurate copy or wait until the supported player purchase UI is available.

## Public-content and release disposition

The corrected automatic win-evaluation language was observed in the actual preview and passes the bounded regression. The finance reference says prize entitlement/wallet credit follows Admin approval; the Website does not state a timing or cash payout, but Product/Finance/Legal should confirm that the conditional credit wording is not read as automatic wallet settlement.

Public content still does not establish approved deposit verification/pending rules, withdrawal/payout rules, supported payment providers, or fees/restrictions. Do not invent those statements. Current Finance documentation says a deposit submission is an uncredited claim requiring trusted evidence, and no player withdrawal/payout workflow is documented. The Terms page itself remains an operator-review draft.

Production canonical/indexing settings, store destinations/listings, support contacts, response process, and legal/product approvals were not verified. The local noindex and unavailable states are not evidence of production settings. The current platform release-readiness decision remains **NO-GO for public Website content**; this retest does not change it.

## Reviewable evidence

- `evidence/home-desktop.png`
- `evidence/home-mobile-390.png`
- `evidence/home-faq-auto-win-390.png`
- `evidence/terms-ticket-flow-390.png`
- `evidence/home-desktop-snapshot.yml`
- `readiness.json` and `remediation-report.md`
- `WEBSITE_TEST_CASES.csv`
- `WEBSITE_CONTENT_AND_LINK_REVIEW.md`
- `WEBSITE_DEFECTS.md`

Screenshots contain only the local static public site and synthetic design-preview numbers; no personal or credential data.

## Final status

Local render/build/regression readiness: **PASS, bounded**.  
Public content/store readiness: **BLOCKED**.  
Confirmed defect: **1 Medium content discrepancy**.  
No historical PASS was promoted, and the parent checkpoint was not updated.

Next action: Product/Legal review `WEB-CONT-001` and unresolved prize/deposit/withdrawal/provider wording; Operations/Product verify production support/store/canonical/indexing settings. Retest on a separately identified attempt after approval or copy correction.
