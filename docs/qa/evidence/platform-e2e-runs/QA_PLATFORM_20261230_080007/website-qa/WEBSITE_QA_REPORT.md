# Website QA Report — `QA_PLATFORM_20261230_080007`

**Generated:** 2026-12-30T13:04:35Z  
**Component:** Astro Website (`bingo-website`)  
**Branch / source commit:** `functional-review` / `6be7dffd363ed872f4268292ca8292efe17bcc35`  
**Source fingerprint:** SHA-256 `a0e16ea9f909813d327f2e607a46093deb3041c81d9f4dd0b36a5ba7460b908f`  
**Browser target:** `http://127.0.0.1:4321` only  
**Toolchain:** Node.js 22.23.4 from the repository `.node-version`; Microsoft Playwright MCP  
**Readiness evidence:** [`../readiness.json`](../readiness.json)

## Result

The local Website scope is **READY**. WEB-DEF-01 and WEB-DEF-02 from
`QA_PLATFORM_20261230_063143` are resolved in the tested local behavior. The
Website is **not accepted for public release**: no owner-approved Android/iOS
release destinations or support contact were available in the local
configuration. Full-platform readiness remains **BLOCKED** and is not promoted
by this Website-only result.

## Executed checks

| Test | Expected | Actual | Status |
|---|---|---|---|
| Default platform state — home and download | Unreleased platforms are marked Coming soon; no download or beta invitation is shown. | Both cards showed Coming soon, the primary CTA said “Check availability,” and no TestFlight or download invitation appeared. | PASS |
| Configured platform state — home and download | Each explicitly released platform with an HTTP(S) destination has an actionable link and matching availability copy. | With test-only loopback destinations, Android and iOS each rendered their own action; the home and download copy said both were available. Neither synthetic link was clicked or requested. | PASS |
| Help contact fallback | Missing verified contacts are stated clearly, without invented contact details. | Help showed the shared unavailable state and no email, phone, Telegram, WhatsApp, or external contact link. | PASS |
| Account-deletion fallback | The page uses the same contact configuration and does not promise an unavailable workflow. | It displayed that requests cannot currently be submitted through this site, showed no contact action, and made no verification, timing, or deletion-policy promise. | PASS |
| Local navigation | Home CTA, mobile Apps navigation, Help, and account-deletion links navigate to their local destinations. | The homepage CTA opened `/download/`; keyboard-opened mobile navigation reached `/download/`; the Help link opened `/account-deletion/`. | PASS |
| Internal links | All published local routes and same-origin linked paths respond successfully. | Seven routes and all discovered same-origin paths returned HTTP 200; no external destination was requested. | PASS |
| Responsive layout | No horizontal overflow at narrow mobile and desktop sizes. | Home, download, Help, and account-deletion pages had no horizontal overflow at 320×780; home had no overflow at 1280×900. | PASS |
| Keyboard/accessibility smoke | Skip link, visible focus, menu keyboard operation, names and page landmarks are usable. | Tab focused “Skip to content” with a visible 3px outline; Tab/Enter opened the mobile menu; controls had accessible names, with one `main` and one `h1`. | PASS |
| Browser console/network | No current-run browser errors or remote resource requests. | Current-page console error query returned zero; observed resources and navigation targets were loopback-only. | PASS |
| Website readiness preflight | The website process and canonical origin are local and responsive. | Website readiness was PASS and the requested Website scope was READY. Other component and full-platform statuses remained BLOCKED. | PASS |

The test-only available state used
`http://127.0.0.1:4321/__qa_synthetic_android_destination` and
`http://127.0.0.1:4321/__qa_synthetic_ios_destination`. These are not release
URLs or evidence of an approved store release. The application was not
navigated to either destination.

## Build and regression results

| Command | Result |
|---|---|
| `npm test` | PASS — 5 tests |
| `npm run validate:links` (no release configuration) | PASS |
| `npm run validate:links` (test-only loopback release configuration) | PASS |
| `npm run check` | PASS — 0 errors, 0 warnings, 0 hints |
| `npm run build` | PASS — 7 static pages generated |
| `git diff --check` | PASS |

The browser session was already open from an earlier QA run. Current-run
navigation and console checks were performed against the verified loopback
Website; older all-history 404 entries from that prior session were not
counted as current-run failures.

## Evidence

Raw screenshots are in the Git-ignored local QA results directory:

- [Download page — Coming soon state, mobile](../../../../../../test-results/qa-runs/QA_PLATFORM_20261230_080007/website-qa/download-coming-soon-mobile.png)
- [Download page — configured loopback test destinations, desktop](../../../../../../test-results/qa-runs/QA_PLATFORM_20261230_080007/website-qa/download-configured-desktop.png)
- [Help — support unavailable, mobile](../../../../../../test-results/qa-runs/QA_PLATFORM_20261230_080007/website-qa/help-no-support-mobile.png)
- [Account deletion — support unavailable, mobile](../../../../../../test-results/qa-runs/QA_PLATFORM_20261230_080007/website-qa/account-deletion-no-support-mobile.png)

Detailed test statuses are in [`website-test-cases.csv`](website-test-cases.csv).
Defect dispositions are in [`WEBSITE_DEFECTS.md`](WEBSITE_DEFECTS.md), and
release acceptance is in
[`WEBSITE_ACCEPTANCE_ASSESSMENT.md`](WEBSITE_ACCEPTANCE_ASSESSMENT.md).

## Scope and limitations

- Only WEB-DEF-01 and WEB-DEF-02 from run `QA_PLATFORM_20261230_063143` were
  retested. A distinct later claim-wording finding with a reused defect ID is
  not part of this scope.
- No production, SIT, UAT, shared QA, payment provider, or real release URL was
  accessed.
- No deployment or publication occurred.
- The full-platform readiness result remains BLOCKED; see the readiness
  snapshot for component-level details.
