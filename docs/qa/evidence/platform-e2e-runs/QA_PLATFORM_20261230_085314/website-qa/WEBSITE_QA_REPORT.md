# Website QA Report

**Run:** `QA_PLATFORM_20261230_085314`  
**Attempt:** `website-regression-01`  
**Source commit:** `5aff9836d25baf86acba3db2dd2fdfa7f50aec5`  
**Source fingerprint:** `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`  
**Target:** local Astro preview `http://127.0.0.1:4321`  
**Overall:** PARTIAL — source regression, links, Astro check/build, and bounded
browser retests pass; full browser/accessibility coverage remains incomplete.

## Executed checks

| Check | Result | Exit code | Evidence |
|---|---|---:|---|
| `npm test` | PASS, 8 tests | 0 | `bingo-website/tests/site-config.test.ts` |
| `npm run validate:links` | PASS | 0 | Internal public links are valid or intentionally unavailable |
| `npm run check` | PASS, 20 Astro files; 0 errors/warnings/hints | 0 | Run with the already-installed Node.js v22.23.4 toolchain, matching `.node-version` |
| `npm run build` | PASS, 7 static pages | 0 | Run with the already-installed Node.js v22.23.4 toolchain |
| Playwright MCP retests | PASS, bounded local smoke | n/a | Preview on `127.0.0.1:4321`; seven routes rendered; FAQ interaction and 390px viewport checked |
| Saved browser snapshot | PASS | n/a | `RESPONSIBLE_PLAY_SNAPSHOT.yml` |

The default PATH Node.js v22.22.0 initially rejected both Astro commands; the
preinstalled v22.23.4 toolchain was then used process-locally. No runtime was
installed or globally changed. No remote Website origin was contacted.

## Findings and content corrections

The Website source was aligned with verified backend behavior: Bingo wins are
evaluated automatically, and eligible prizes are credited under the implemented
validation and settlement rules. Manual win-claim wording was removed. No
payout timing or guarantee was added, and Terms/legal approval requirements
remain.

Privacy and account-deletion wording was made consistent without inventing an
unpublished process. The homepage PhonePreview heading hierarchy and APK
metadata documentation were corrected. Existing availability and support
configuration fixes were retained; no support contacts or release destinations
were invented.

The passing regression tests cover availability/support link state, automatic
win guidance, privacy/deletion consistency, the homepage heading, and APK
metadata documentation. Playwright MCP rendered `/`, `/terms/`, `/privacy/`,
`/account-deletion/`, `/download/`, `/help/`, and `/responsible-play/`; each
snapshot showed one page-level H1. The homepage FAQ opened and stated automatic
win evaluation with eligible prize credit under implemented rules. At a 390px
viewport, the homepage had one H1, no horizontal overflow, and the PhonePreview
heading was H2. The download route showed no release links. The privacy and
account-deletion pages remained consistent, and inspected browser resource
origins were loopback only.

## Remaining coverage

The route smoke did not exhaust navigation, keyboard interaction, browser
accessibility, all responsive breakpoints, or all-page console/network
behavior. No confirmed Website defect was found in the executed scope.
