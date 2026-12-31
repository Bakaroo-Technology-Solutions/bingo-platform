# Website Defects

**Run:** `QA_PLATFORM_20261230_123348`  
**Source commit/fingerprint:** `e58d792cdad724f8dc8723b3d6c58360ae14073d` / `2B5219C38B50F480480F911639E204E01F1A18777C5F303A5058D8740172AE0C`

## Confirmed defects

### WEB-DEF-06 — Download route skips a heading level

- **Severity:** LOW
- **Component:** `bingo-website`, `/download/`
- **Status:** Confirmed in current-run browser DOM; unresolved. No source change was made.
- **Business/accessibility impact:** Screen-reader users navigating by headings encounter platform cards and the app-preview title as level-three headings directly after the page’s level-one heading, before a visible level-two section heading. This weakens structural navigation, although the visual layout remains usable.
- **Reproduction:**
  1. Open `http://127.0.0.1:4321/download/`.
  2. Inspect visible DOM headings, excluding hidden elements.
  3. Observe visible H1 “Sunset Bingo releases.” followed by H3 “Android”, H3 “iPhone / iOS”, and H3 “A look inside Sunset Bingo”; the next visible H2 (“What to expect”) occurs later.
- **Expected:** Visible headings use a coherent hierarchy, with section headings at H2 and subordinate platform/preview headings nested at an appropriate level.
- **Actual:** Visible H1 is followed by H3 headings without a visible H2 parent.
- **Evidence:** `test-results/qa-runs/QA_PLATFORM_20261230_123348/website-qa/download-heading-audit.json`; `test-results/qa-runs/QA_PLATFORM_20261230_123348/website-qa/download-mobile-390.png`.
- **Suspected cause (not confirmed):** The shared platform-card component always emits H3 elements, and the non-hero PhonePreview variant also emits H3, while the Download route does not provide a visible H2 section heading before those components.
- **Recommended remediation:** Add an appropriate visible H2 section heading to the Download page and keep platform/preview titles subordinate to it, or adjust the component heading semantics for that route. Re-run the Website accessibility and route checks.

## Approval blockers, not Website defects

- `WEB-APPROVAL-01` remains **BLOCKED**: Terms and Privacy are drafts; final Product/Legal approval, verified support channels, approved store destinations/metadata, production canonical host, and indexing decision are not established.
- Public prize wording should receive Product/Finance/Legal approval for clarity about Admin approval and wallet credit. No automatic cash payout or payout timing is stated.
- Jurisdiction-specific age/eligibility wording is not approved.
- Native 200% browser zoom, screen-reader testing, and full WCAG evaluation were not completed.
- External store, support, payment, and download destinations were intentionally not contacted or followed.

No stale Home heading defect, support-contact invention, unsafe download link, or current `WEB-CONT-001` purchase-copy mismatch was confirmed in this run. Prior historical Website defects were re-evaluated against this run’s rendered source; historical PASS was not reused as current evidence.
