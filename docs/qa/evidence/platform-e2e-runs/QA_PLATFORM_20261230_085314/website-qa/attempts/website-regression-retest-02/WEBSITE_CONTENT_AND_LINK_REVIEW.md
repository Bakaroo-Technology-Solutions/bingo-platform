# Website Content and Link Review

**Run:** `QA_PLATFORM_20261230_085314`  
**Attempt:** `website-regression-retest-02`  
**Evidence:** local rendered Website plus current checked-out QA/product/finance documentation. No external application or production link was opened.

## Observed public content

| Area | Actual local preview | Review |
|---|---|---|
| Wins and prizes | Homepage says the game evaluates completed patterns automatically against the official draw. FAQ repeats automatic evaluation. Prize copy says eligible prizes are credited to a Player wallet under implemented validation/settlement rules. | Automatic evaluation matches the current release-readiness description of automatic claim evaluation. The copy makes no timing or cash-payout promise. Current finance documentation says Admin approval creates the prize entitlement and wallet credit; Product/Finance/Legal should confirm the generic wallet-credit wording cannot be read as automatic settlement. |
| Ticket purchase | Terms says players “buy a ticket inside the app”; homepage “Get your ticket” steps say to select a ticket before sales close. | **Confirmed mismatch WEB-CONT-001.** Current product inventory D15 says Player UI currently previews but does not buy; GAME-04 also says the purchase UI is absent. Do not publish this as an available present-tense flow until product status/copy is reconciled. |
| Terms and Privacy | Both remain visibly marked as drafts/operator-review content. Terms says it is not legal approval to run paid gaming. | Draft state correctly retained. It is not Legal certification or approval. |
| Privacy and deletion | Privacy says it does not define a deletion-request process or retention outcome. Help and Account deletion say requests cannot currently be submitted through the site because no verified support contact is configured. | Statements are consistent in this local build. No deletion timeline, outcome, retention period, or contact was invented. Legal/Privacy must approve final wording. |
| Deposits | Terms warns not to present simulated deposits as instructions to send real money and leaves future payment wording for approval. | No public deposit verification, pending-state, automatic-credit, or rejection rules are approved or described. Finance reference says a submission is uncredited until trusted statement evidence is verified and approved. Do not add product or provider claims without approval. |
| Withdrawals/payout | No public withdrawal workflow or approved payout terms were found. | D23 in the current inventory records no supported player withdrawal/payout workflow. Do not promise withdrawals, cash settlement, or payout timing. |
| Providers and fees | No provider names, provider links, fees, or payment restrictions are rendered in this safe build. | Appropriate not to invent names/fees. Production support for any provider and all commercial terms remain unapproved/unverified. |
| Age/responsible play | Responsible-play page says “adults only” and references the legal gaming age without specifying a numeric age. | Content was observed; legal/jurisdictional approval and enforcement were not certified by this Website-only test. |
| App releases and APK metadata | Android/iOS show “Coming soon”; no release destinations render. README states the site has no supported APK version/size/release-date/checksum fields. | No release destination or APK metadata was invented. Production stores, signed artifact, listing, and availability are not verified. |
| Support | Help shows verified contact details unavailable; no support email, Telegram, or WhatsApp link renders. Account deletion is explicitly unavailable through the site. | Safe unavailable state; no support channel or contact process was fabricated or contacted. Production contacts and response process remain unverified. |

## Links, route coverage, and metadata

The actual browser visited:

- `http://127.0.0.1:4321/`
- `http://127.0.0.1:4321/download/`
- `http://127.0.0.1:4321/help/`
- `http://127.0.0.1:4321/privacy/`
- `http://127.0.0.1:4321/terms/`
- `http://127.0.0.1:4321/responsible-play/`
- `http://127.0.0.1:4321/account-deletion/`
- `http://127.0.0.1:4321/robots.txt` (200)
- `http://127.0.0.1:4321/not-a-route/` (expected 404)

All seven HTML routes had one H1, a main landmark, a route-matching loopback canonical URL, and `noindex,nofollow`. The local `robots.txt` response was `User-agent: * / Disallow: /`. Production canonical, indexing, sitemap, and store configuration were not examined.

The homepage exposed 23 internal links; no unknown route path or broken same-page fragment was found. The safe local build rendered zero external anchors. `npm run validate:links` passed. A local browser network inspection showed successful route and CSS requests only on `127.0.0.1`; no remote app, support, store, payment, or download destination was followed.

At 390px, the seven HTML routes showed no horizontal overflow. Homepage reflow was also checked at 640px (narrow-width stress), 768px, and 1280px. The homepage PhonePreview heading rendered as H2 at 390px and 768px. Tab/Enter navigation exercised the mobile menu and reached the local Download page. Spot-checked computed text contrast ratios on the homepage were high (H1 17.43:1, lead label 13.23:1, footer text 12.21:1); this is not a full WCAG audit. The page uses no `<img>` elements requiring alt text in the checked routes.

The browser console was clear on the final homepage. An intentionally requested unknown route logged its expected 404; the browser also logged `/favicon.ico` 404 while opening non-HTML/error content. The site-declared `/favicon.svg` was fetched from loopback and returned 200. No JavaScript exception or remote network request was observed.

## Approval disposition

The 2026-12-26 platform release-readiness decision remains **NO-GO for public Website content**. This local build deliberately used an explicit loopback canonical origin, disabled indexing, and no support/store destination variables. That safe test configuration is not evidence that production configuration is approved. Production links, listings, support contacts, policy wording, and approval records remain unverified. Do not publish until the content mismatch and required Product/Legal/Finance/Operations gates are resolved.

Sources reviewed:

- `docs/qa/platform-release-readiness-2026-12-26.md`
- `docs/qa/qa-blockers-and-approvals.md`
- `docs/qa/master-business-domain-inventory.md` (D15 and D23)
- `docs/qa/platform-e2e-scenario-matrix.md` (GAME-04)
- `docs/qa/financial-reconciliation.md`
- `bingo-website/README.md`
