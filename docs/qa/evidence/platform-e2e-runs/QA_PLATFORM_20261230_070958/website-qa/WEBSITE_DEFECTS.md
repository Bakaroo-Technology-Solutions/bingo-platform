# Website Defects and Approval Gaps

**Run:** `QA_PLATFORM_20261230_070958`  
**Baseline:** `6be7dffd363ed872f4268292ca8292efe17bcc35`  
**Scope:** Findings confirmed in the local browser or checked-out website documentation. No source changes were made.

## Confirmed defects

### WEB-DEF-01 — Download copy overstates current platform availability

- **Severity:** MEDIUM
- **Component:** `bingo-website` home and download pages
- **Business impact:** A visitor is told to download Android or join TestFlight while both actual platform cards say “Coming soon” and offer no link. The visible card state prevents an accidental download, but the page description and call-to-action copy still misstate release availability.
- **Reproduction:** Open `http://127.0.0.1:4321/` or `http://127.0.0.1:4321/download/` under the local non-release config. Compare the hero/download descriptions with the Android and iPhone/iOS cards.
- **Expected:** Release language agrees with approved current availability; unavailable platforms are not described as downloadable.
- **Actual:** Home/download text advertises Android download and iOS TestFlight; both panels show “Coming soon” and no actionable platform link.
- **Evidence:** `test-results/qa-runs/QA_PLATFORM_20261230_070958/website-qa/home-mobile.png`; `.../download-mobile.png`.
- **Suspected cause (not verified):** Copy may not have been updated when public links/availability changed.
- **Recommended remediation:** Have Product/Operations confirm launch state, then update descriptive copy and metadata to match approved store availability. Do not add a placeholder or unverified link.

### WEB-DEF-02 — Win-claim wording conflicts with approved current readiness record

- **Severity:** MEDIUM
- **Component:** Home page and draft Terms
- **Business impact:** Public text describes player-submitted claims while current platform release-readiness documentation identifies automatic claim evaluation and explicitly requires Product/Legal correction before publication. This can misstate what a player is expected to do.
- **Reproduction:** Read the home page “Clear win claims” and “Claim bingo” sections, then `http://127.0.0.1:4321/terms/` “Implemented game flow.” Compare with `docs/qa/platform-release-readiness-2026-12-26.md`, Website and documentation review.
- **Expected:** Public description matches Product-approved current claim evaluation and review behavior.
- **Actual:** Pages say the player can/should “submit a claim”; Terms is correctly marked as draft, but the conflicting text remains.
- **Evidence:** `test-results/qa-runs/QA_PLATFORM_20261230_070958/website-qa/home-mobile.png`; `.../terms-mobile.png`; `docs/qa/platform-release-readiness-2026-12-26.md`.
- **Suspected cause (not verified):** Draft text appears to retain older claim-flow language.
- **Recommended remediation:** Product and Legal approve replacement wording before the draft is published. Do not infer settlement or payout promises.

### WEB-DEF-03 — Privacy and account-deletion instructions contradict and the local request path is unavailable

- **Severity:** MEDIUM
- **Component:** Privacy, account-deletion, and help pages
- **Business impact:** Privacy says no deletion workflow is published, while the separate deletion page describes email-based requests and a deletion/retention outcome. With no support contact configured, a visitor has no actionable email address and is routed to a Help page that also says contact details are coming soon.
- **Reproduction:** Open `/privacy/`, `/account-deletion/`, and `/help/` on the local site. No message is sent.
- **Expected:** Approved privacy/deletion statements are consistent, and the approved request route is available or clearly identified as unavailable.
- **Actual:** Privacy says no workflow is published; account deletion describes a workflow, but the support email is absent and the fallback leads to the unavailable support state.
- **Evidence:** `test-results/qa-runs/QA_PLATFORM_20261230_070958/website-qa/privacy-mobile.png`; `.../account-deletion-mobile.png`; `.../help-mobile.png`; release-readiness record dated 2026-12-26.
- **Suspected cause (not verified):** Privacy and deletion pages were drafted at different times or under different approval assumptions.
- **Recommended remediation:** Legal/Privacy and Operations approve one consistent deletion process, contact channel, verification steps, response expectations, and retention language; publish only after the contact path is verified.

### WEB-DEF-04 — Home page heading outline skips from H1 to H3

- **Severity:** LOW
- **Component:** Home page PhonePreview heading
- **Business impact:** Assistive-technology users navigating by heading level encounter a skipped level, which weakens document structure.
- **Reproduction:** Inspect headings on `http://127.0.0.1:4321/`; the PhonePreview heading “A look inside Sunset Bingo” is H3 directly after the page H1, before the next H2.
- **Expected:** Heading levels reflect a logical hierarchy without skipping.
- **Actual:** H1 → H3 → H2.
- **Evidence:** Browser accessibility snapshot and DOM outline; `test-results/qa-runs/QA_PLATFORM_20261230_070958/website-qa/home-mobile.png`.
- **Suspected cause (not verified):** Reusable PhonePreview component hard-codes an H3 for multiple placement contexts.
- **Recommended remediation:** Make the component heading level fit its page context or adjust its semantic structure, then rerun the heading-outline check.

### WEB-DEF-05 — Website README advertises APK metadata configuration absent from implementation

- **Severity:** LOW
- **Component:** `bingo-website/README.md` versus `src/config/site.ts`
- **Business impact:** Maintainers may set documented APK metadata variables expecting version, size, date, and checksum to appear, although the checked-out site config does not read or render them.
- **Reproduction:** Compare README configuration entries `PUBLIC_ANDROID_APK_URL`, `PUBLIC_APP_VERSION`, `PUBLIC_ANDROID_APK_SIZE`, `PUBLIC_ANDROID_RELEASE_DATE`, and `PUBLIC_ANDROID_APK_SHA256` with `src/config/site.ts`. Repository search finds those names only in the README.
- **Expected:** Documentation matches the actual configuration contract, or the feature is separately approved and implemented.
- **Actual:** The implementation reads `PUBLIC_ANDROID_URL`, availability variables, and support fields; it has no APK metadata model or UI output for the documented values.
- **Evidence:** Read-only source comparison and `rg` results; current local platform cards are unavailable.
- **Suspected cause (not verified):** README configuration text is stale relative to the current site config.
- **Recommended remediation:** Product/Operations confirm whether APK metadata remains a requirement; then align documentation and implementation under a separately authorized change.

## Approval gaps (not counted as source defects)

- Exact legal gaming age and eligibility criteria were not established in approved release evidence; the page only says “adults only” / “legal gaming age.”
- Final public Terms/Privacy, deposit verification and pending flows, provider support, fees/restrictions, prize/payout settlement, withdrawals, and deletion/retention require Product, Legal, Finance, Security, and Operations decisions as applicable.
- Production Android/iOS destinations, APK identity/metadata, verified support contacts, canonical production hostname, indexing decision, and store listing approvals were unavailable and intentionally not verified remotely.
- No legal certification is offered. These issues keep production public-content/store approval **BLOCKED**, consistent with the current overall NO-GO release decision.
