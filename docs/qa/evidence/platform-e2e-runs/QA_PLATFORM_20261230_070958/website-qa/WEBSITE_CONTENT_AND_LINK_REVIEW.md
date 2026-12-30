# Website Public Content and Link Review

**Run:** `QA_PLATFORM_20261230_070958`  
**Local preview reviewed:** `http://127.0.0.1:4321` only  
**Source commit:** `6be7dffd363ed872f4268292ca8292efe17bcc35`  
**Review date:** 2026-12-30

## Route and link findings

Actual browser navigation covered:

| Local URL | Result | Observed state |
|---|---:|---|
| `http://127.0.0.1:4321/` | 200 | Home, mobile/desktop navigation, product description and platform panels |
| `http://127.0.0.1:4321/download/` | 200 | Android/iOS “Coming soon”; no download/store anchors |
| `http://127.0.0.1:4321/help/` | 200 | Support contacts unavailable; safe placeholder |
| `http://127.0.0.1:4321/account-deletion/` | 200 | Deletion request instructions; fallback to Help because no email is configured |
| `http://127.0.0.1:4321/privacy/` | 200 | Draft notice and operator-review badge |
| `http://127.0.0.1:4321/terms/` | 200 | Draft terms and operator-review badge |
| `http://127.0.0.1:4321/responsible-play/` | 200 | Adults-only and responsible-play text |
| `http://127.0.0.1:4321/robots.txt` | 200 | `User-agent: *` / `Disallow: /` |
| `http://127.0.0.1:4321/qa-not-a-real-route/` | 404 | Expected unknown-route response |

The browser-side same-origin crawl found all internal route and fragment targets resolving, no unnamed links, and no configured external hrefs. The favicon SVG and Open Graph SVG each returned HTTP 200 from the local origin. The test did not open an external site, store, payment service, support channel, or download.

The project link validator (`npm run validate:links`) passed with the local preview config and reports that public URLs are valid or intentionally unavailable. Since Android/iOS and support destinations were unset locally, this validates the unavailable state, not actual production URLs. Production store metadata, support contacts, canonical hostname, and provider links remain **BLOCKED / NOT VERIFIED**.

## Public release and install content

- The home hero says Android can be downloaded and iOS users can join TestFlight; the home and `/download/` descriptions repeat that language. The actual configured panels for both platforms say **Coming soon** and contain no link. No APK version, file size, release date, or checksum appears. This is a confirmed release-state copy conflict, not a broken external URL.
- No APK was downloaded and no installation was attempted. Unavailable platforms are correctly represented as non-clickable local states, but the surrounding copy must be reconciled before public release.
- The checked-out `bingo-website/README.md` documents `PUBLIC_ANDROID_APK_URL`, `PUBLIC_APP_VERSION`, `PUBLIC_ANDROID_APK_SIZE`, `PUBLIC_ANDROID_RELEASE_DATE`, and `PUBLIC_ANDROID_APK_SHA256`. `src/config/site.ts` instead reads Android/iOS availability and URLs and has no APK metadata model. This is a confirmed README/config contract mismatch. It does not by itself establish which production metadata is approved.
- Local test config used canonical `http://127.0.0.1:4321/`, `PUBLIC_SITE_INDEXABLE=false`, and unset store/support destinations. It rendered canonical URLs on loopback, `noindex,nofollow`, and `robots.txt` disallowing crawling. This is correct for this local preview; the actual production hostname/indexing approval was not loaded or checked.

## Support and account deletion

- `/help/` shows “Support details coming soon” and says verified channels will be published before launch. The local preview has no support email, Telegram, or WhatsApp links. No contact was invented and no support request was sent.
- `/account-deletion/` tells users to email support, include the account phone number, and says the request will be verified and processed with retention exceptions. With support unset, the page has no `mailto:` action and its fallback routes to `/help/`, where contacts are unavailable.
- `/privacy/` says “No deletion workflow is published here.” This conflicts with the separate account-deletion page that describes an email request and deletion/retention outcome. The current public release-readiness document already identifies this discrepancy as needing Legal/Privacy reconciliation.
- The deletion page’s stated processing and retention outcomes are not legal approval and were not tested by sending a request. Legal/Privacy and Operations must approve the process, contact path, response expectations, and retention language.

## Product and business-rule statements

- The homepage and draft Terms say a player submits a win claim. The current platform release-readiness decision explicitly records this as conflicting with automatic claim evaluation behavior and requires Product/Legal approval before publication. This QA did not infer behavior from code or exercise a claim.
- The Terms draft enumerates `LINE`, `TWO_LINES`, and `FULL_HOUSE` as the implemented pattern set. The business-domain inventory describes additional implemented patterns, but the reviewed materials do not establish which exact public pattern list is approved for customers. Product must confirm the complete public rules before the draft is finalized.
- The Terms page appropriately remains marked as a draft and says it does not authorize paid gaming. No deposits, provider verification, fees, payout/settlement, withdrawals, reversals, or real-money instructions are provided. The current Finance/QA documentation says public deposit, verification, financial, and payout terms still require appropriate approvals; the website must not invent them.
- Public content does not state verified payment providers, fees, restrictions, winning-prize amounts, payout timing, withdrawal options, or approved purchase eligibility. The absence of statements is safer than asserting unsupported capability, but it does not satisfy release-policy approval.
- Responsible-play text says “adults only” and references “the legal gaming age,” but the exact approved age/eligibility wording was not present in the reviewed public-release evidence. Legal/Product approval is **BLOCKED**.
- The current release-readiness record (2026-12-26) is **NO-GO** and explicitly lists Terms, Privacy, payment, withdrawal, prize, support, and account-deletion language as requiring approval. This component check does not change that release decision or certify legal compliance.

## Accessibility, metadata, and presentation review

- One H1 was present on each of the seven HTML routes. No route had an image lacking an `alt` attribute; this site uses CSS/SVG preview visuals rather than content `<img>` images. Local anchors had accessible names.
- Keyboard Tab exposed a visible skip link with a 3px outline; Enter moved to `#main`. At mobile width, the menu summary was keyboard-focusable, opened with Enter, and its “Apps” link navigated locally.
- Home has one heading outline defect: its PhonePreview heading is H3 immediately after the page H1, before the next H2. It is recorded as a LOW confirmed issue.
- Sample contrast ratios for theme tokens against the base dark token were 17.43:1 (primary), 12.21:1 (muted), 13.23:1 (gold link), and 14.72:1 (focus). This is a limited token check; not a full WCAG audit of gradients, hover/visited/disabled states, zoom, or assistive technology.
- At 360×800, 390×844, 768×1024, and 1440×1000, the rendered page had no horizontal overflow. Mobile navigation was displayed through tablet width; desktop navigation appeared at 1440px. Footer and policy links were present.
- Titles, descriptions, canonical URLs, Open Graph image references, and robots values were inspected in the browser. Metadata canonical URLs were local by test configuration; all tested pages were `noindex,nofollow`.
- The deliberate missing route returned 404. Playwright’s cumulative context contained 404 resource logs from deliberate route probes and prior context history; after the last page navigation, the current error query returned zero. No uncaught application JavaScript error was observed.

## Approval and verification limits

Production destinations and actual store binaries were intentionally not contacted. No APK metadata, approved public support channel, approved legal policy text, production canonical URL, or production indexing decision was verified. External store/provider verification and legal/product approval remain **BLOCKED**. Browser zoom, full WCAG conformance, real install behavior, real customer support availability, and all financial/business workflows were **NOT_EXECUTED**.
