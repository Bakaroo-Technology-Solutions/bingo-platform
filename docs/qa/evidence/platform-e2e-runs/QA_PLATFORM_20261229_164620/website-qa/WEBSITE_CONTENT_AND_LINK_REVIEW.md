# Website Content and Link Review

## Inspected local routes

All routes below rendered from `http://127.0.0.1:4321` and returned HTTP 200:

| Route | Observed state |
|---|---|
| `/` | Home, 75-ball bingo overview, app/platform panels, responsible-play statement and FAQ. `noindex,nofollow`; canonical is `http://localhost:4321/` (loopback). |
| `/download/` | Android and iOS both say “Coming soon”; no APK/store link or APK metadata was exposed. |
| `/help/` | Verified support details are “coming soon”; no email, telephone, Telegram, WhatsApp, or contact submission link was exposed. |
| `/account-deletion/` | Says to email support and include the registered account phone number; its contact-support link leads back to Help, where no channel is available. |
| `/privacy/` | Explicit “Draft privacy notice” and operator-review requirement; no retention period, deletion workflow or analytics/tracking provider is promised. |
| `/terms/` | Explicit “Draft rules only” and operator-review requirement; paid gaming, money handling, prize/payout wording is not represented as approved. |
| `/responsible-play/` | Adults-only, risk and break guidance visible; support reference acknowledges verified channels may not yet be available. |

## Findings

1. **Deletion support channel is unavailable (FAIL).** The deletion page gives an email-based instruction, but the site publishes no verified email or other contact route. The linked Help page explicitly says contact details are coming soon. No message was composed or sent.
2. **Release availability copy conflicts with state (FAIL).** Home/download copy invites downloading the Android APK or joining the iOS TestFlight, while both platform cards show “Coming soon” and no links. The safe unavailable state is present, but surrounding copy may imply availability.
3. **Store and support metadata unavailable (BLOCKED).** No configured APK URL, version, size, checksum, store destination, or support contact was rendered. External URLs/downloads were not tested by design.
4. **Legal/product approval remains open (BLOCKED).** Privacy and terms visibly identify themselves as drafts. This smoke does not verify the accuracy of their business-rule descriptions or provide legal certification. The current repository release-readiness decision is NO-GO and lists public website/store approvals as open.

## Link/network safety

- Browser network evidence includes 169 requests. Each request is `http://127.0.0.1:4321/...`; status codes observed were 200 or 304, with no failed response.
- No external application, download, payment, support, or store URL was followed. No off-site request was initiated.
- The inspected local page links lead to the site’s local routes or in-page anchors. Missing platform links remain visibly unavailable rather than actionable placeholders.
- The local canonical host is `localhost:4321`, which remains loopback; no canonical redirect occurred during the smoke.

## Approval boundary

Observed rendering and configured unavailable states are local-preview facts, not production approval. Obtain Product/Legal/Operations approval for terms, privacy, age/eligibility language, deletion instructions, support channels, canonical/indexing, and release metadata before publishing. Do not mark store or public launch availability based on this smoke.
