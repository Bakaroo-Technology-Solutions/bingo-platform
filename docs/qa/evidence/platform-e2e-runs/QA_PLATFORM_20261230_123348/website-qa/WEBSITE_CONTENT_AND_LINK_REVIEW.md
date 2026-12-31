# Website Content and Link Review

**Run:** `QA_PLATFORM_20261230_123348`  
**Source:** `e58d792cdad724f8dc8723b3d6c58360ae14073d`  
**Fingerprint:** `2B5219C38B50F480480F911639E204E01F1A18777C5F303A5058D8740172AE0C`  
**Browser target:** `http://127.0.0.1:4321` only

## Route-by-route observations

| Actual local URL | Observed content/state | Review |
|---|---|---|
| `/` | Live 75-ball game introduction, English/Amharic, platform availability, responsible-play summary, FAQ, and footer navigation. Android/iOS “coming soon” copy matches the unavailable cards. Automatic win evaluation is described against the official draw; prize credit is qualified by implemented rules. | No stale manual-claim guidance observed. Public prize wording has no payout timing/cash promise, but Finance says Admin approval creates the wallet entitlement; Product/Finance/Legal should approve whether the present qualifier is sufficiently explicit. |
| `/download/` | Both platforms say “Coming soon”; no actionable release/store link, APK binary, or version/size/date/checksum metadata is shown. Installation warning directs users away from unverified shared files. | Safe unavailable state. README says APK metadata fields/configuration are not supported by this Website. Public store destinations and listings remain unapproved/unverified. |
| `/help/` | Verified support details are not configured. There are no email, phone, Telegram, WhatsApp, or other contact links. The page advises users not to share passwords, verification codes, or mobile-money PINs. | Safe unavailable placeholder. No support message/contact attempt was made. |
| `/account-deletion/` | States that requests cannot currently be submitted through the site because no verified support contact is configured; no contact action appears. | Unavailable state is explicit and consistent with Help and Privacy; no account identifier or request was submitted. |
| `/privacy/` | Visible draft/operator-review notice. Describes categories processed by implemented account/game/ticket/wallet/deposit/support flows, but does not publish retention periods or a deletion request process/outcome. | Draft state is clear. Final privacy wording, retention/deletion disclosures, analytics/cookie decisions, and legal approval remain open. |
| `/terms/` | Visible draft/operator-review notice. Ticket purchase is conditional on the build’s purchase setting; guarded QA disables controls; server-side session/wallet eligibility applies. Describes automatic evaluation and conditional wallet prize credit, and warns against treating simulated deposits as real-money instructions. | Current purchase copy reconciles with current D15 feature-gated product status. Finance’s Admin-approval wallet-credit step is not spelled out; exact public settlement wording still needs owner approval. No real-money, provider, cash-payout, fee, or payout-timing promise was observed. |
| `/responsible-play/` | Adults-only statement; guidance on limits, breaks, not chasing losses, protecting younger people, and using verified support channels. It says support contact becomes available when verified channels exist. | Does not name a jurisdiction-specific minimum age or claim that support is currently reachable. Product/Legal must approve age/eligibility language and any regulated-market restrictions. |
| `/robots.txt` | `User-agent: *` and `Disallow: /`. | Local non-indexing behavior confirmed. Production indexing decision remains open. |
| `/og-image.svg` and `/favicon.svg` | Both local resources returned HTTP 200. | Same-origin asset checks only. The Open Graph URL uses the local canonical hostname. |
| `/qa-not-a-real-route/` | Deliberate unknown path returned HTTP 404. | Expected local error path; no remote redirect. |

All seven implemented HTML routes returned HTTP 200 during browser navigation. Their titles and route-specific canonical values were inspected. Each HTML route declared `noindex,nofollow`. The local canonical and `og:url` host is `localhost:4321`, while the tested browser origin is `127.0.0.1:4321`. Both are loopback, and the page remains non-indexable; this is not evidence of the production canonical host.

## Public business-rule alignment

Reviewed against the current QA business-domain inventory, current blocker/approval record, and Finance reconciliation controls—not inferred from UI or source behavior alone.

| Topic | Rendered public statement | Current documented product/finance boundary | Result / approval gap |
|---|---|---|---|
| Game format | Home FAQ describes 75-ball bingo, 5×5 card, free center, and examples of available patterns. | Current D17 lists implemented card/rule evaluation, including line, two-line, full-house and other patterns. | No conflicting game-format claim observed; wording is not a complete rules catalog and remains draft. |
| Ticket purchase | Terms says the purchase flow is present only when purchases are enabled for a build; guarded QA disables it; server session/wallet eligibility still applies. | Current D15 says Player purchase controls and server flow exist behind `BINGO_PLAYER_PURCHASES_ENABLED`; guarded QA disables controls. Ticket sale cutoff is transition to `STARTED`, not scheduled time. | Current copy fixes the prior `WEB-CONT-001` mismatch. This is a Website-copy PASS only; no purchase was made or independently tested in this module. Timing, cancellation/refund, and accounting policy remain open. |
| Win evaluation and prize credit | Home/Terms say completed patterns are evaluated automatically against the official draw; eligible prizes follow implemented validation/settlement rules. | Finance says Admin approval creates the wallet entitlement/credit in the implemented wallet path; production payout/accounting approval and reconciliation remain open. | Copy does not promise cash settlement or a payout time. It does not explicitly identify Admin approval; Product/Finance/Legal must approve whether the qualifier is clear enough for publication. |
| Deposits / verification / pending | Terms says simulated deposits must not be presented as instructions to send real money. No public deposit instructions, verification timing, pending-state commitment, or external provider settlement claim was rendered. | Finance controls treat a deposit as an uncredited claim until trusted evidence and authorized review; no provider settlement integration is implied. | No conflict found in the limited public statements. Do not infer settlement/provider availability. Any future deposit language requires Finance/Product/Legal approval. |
| Withdrawals / payout destination | No withdrawal workflow, cash settlement, or payout timing is advertised. | Current Finance documentation has no approved production payout path; current blockers leave settlement approval open. | No unsupported withdrawal promise observed. Owner approval is still required before adding any such wording. |
| Providers / fees | No payment provider, mobile-money provider, receiving account, or fee amount is named. | Current Finance documentation does not imply provider settlement; production financial posting is not authorized. | No provider or fee claim to verify. Do not add a provider, rate, fee, or receiving detail without approval. |
| Age / eligibility / restrictions | Responsible-play and Home say “Adults only”; Responsible play refers to the legal gaming age, but no numeric age or jurisdictional legal rule is stated. | Current public-site blockers leave legal/product policy wording open. | A general adults-only notice exists; it is not legal certification or a verified jurisdiction-specific eligibility disclosure. Product/Legal approval is required. |
| Privacy / deletion | Privacy is explicitly a draft and does not promise a deletion path/outcome. Help and Account deletion say requests cannot currently be submitted through the site. | Public support and deletion process are not approved/configured. | Current pages are internally consistent and avoid inventing a contact route or service commitment. Publication approval remains blocked. |

## Availability, support, and external-link controls

- The default rendered configuration exposed **no external anchor hrefs**, store links, download URLs, or support contact URLs.
- Download cards were non-actionable and visibly unavailable; no APK was downloaded or inferred.
- Support and account-deletion links stay within the local site and do not submit a request. No email, Telegram, WhatsApp, phone, provider, or payment endpoint was contacted.
- The project’s `npm run validate:links` passed and confirmed configured links are valid or intentionally unavailable. It is a static configuration check, not external destination certification.
- Captured browser requests in `test-results/qa-runs/QA_PLATFORM_20261230_123348/website-qa/` were loopback-only; 0 non-loopback requests were observed.

## Prior-resolution verification in this run

The prior Website findings were not promoted from historical status. Current-run rendering and checks observed:

1. `WEB-CONT-001`: current feature-gated ticket-purchase wording passes against current D15; no Player purchase was performed.
2. Automatic win evaluation: Home and Terms retain automatic evaluation wording; no stale manual claim instruction was observed. Wallet credit remains qualified; explicit Admin-approval language remains an approval question, not a tested payout.
3. Legal draft markers: Terms and Privacy remain visibly marked for operator/operator review.
4. Privacy/deletion: no retention or deletion outcome is promised; Help and Account deletion use the same unavailable-support state.
5. Prior Home preview heading correction: Home’s visible heading outline is H1/H2/H3 in order. A **separate Download-route** H1-to-H3 skip was found and is recorded as `WEB-DEF-06`.
6. APK/release/support claims: no unsupported APK metadata or unapproved support/store destination is rendered in the unavailable default configuration.

## Link and metadata disposition

Internal Home fragments resolved. Browser clicks reached `/download/`, `/help/`, and `/account-deletion/`; all implemented destinations were opened locally. `robots.txt`, favicon, and Open Graph image requests stayed on loopback. The intentional 404 was local. No production hostname, external application, store listing, provider, download, or support destination was visited or tested. Production metadata, canonical host, and indexing intention remain BLOCKED pending Operations/Product approval.

This is a public-content QA review, not legal advice or legal approval.
