# Website Content and Link Review

- **Run:** `QA_PLATFORM_20261230_063143`
- **Target:** `http://127.0.0.1:4321` only
- **Source commit:** `a86011a85523a2a59ba547b6cf0ac68dca4bb034`
- **Review scope:** rendered home, download, help and account-deletion pages; limited to smoke and immediately visible public-content conflicts.

## Local rendered checks

- Home: `/` rendered with title “Sunset Bingo Ethiopia | Live 75-ball bingo”,
  one H1, one main landmark, loopback canonical URL and `noindex,nofollow`.
- Download: `/download/` rendered with a loopback canonical URL and
  `noindex,nofollow`. Both platform cards show **Coming soon** and no app/store
  link was available in the rendered page.
- Help: `/help/` rendered with “Support details coming soon” and states that
  verified contact channels will be published before launch.
- Account deletion: `/account-deletion/` rendered instructions to email support,
  with an internal link back to Help.
- The anchors inspected on home/download/help/account-deletion were local
  navigation; no external URL was followed. The link-check script also passed,
  but that is static configuration validation, not external-site certification.
- Home and download canonical/robots metadata are consistent with a local,
  non-indexable preview. This does not establish a production canonical URL,
  production indexing decision or sitemap approval.

## Confirmed content mismatches

### C-01 — App availability language conflicts with unavailable states

Home copy says “Download the Android app or join the iOS TestFlight” and also
identifies Android and iPhone as supported platforms. The download page repeats
that users can download the Android APK or join the iOS beta. Both platform
cards render **Coming soon** and expose no link. The local link validator passes
because the missing destinations are intentionally unavailable; it does not
resolve the visible-copy contradiction.

**Review outcome:** confirmed content defect; see `WEBSITE_DEFECTS.md`.
No download was attempted and no store destination was opened.

### C-02 — Account-deletion route depends on unpublished support details

The deletion page tells players to email support and include the phone number
associated with the account. Its internal Help destination says verified
contacts are coming soon and lists no email, Telegram, WhatsApp or other
channel. No request or message was sent and no account identifier was entered.

**Review outcome:** confirmed content/usability defect; see
`WEBSITE_DEFECTS.md`. This is not a legal opinion about deletion obligations.

## Release approvals and unverified content

The current release-readiness decision is **NO-GO**. The blockers record public
support contacts, approved store/build metadata, production metadata/indexing
and Product/Legal review as unresolved. Privacy, terms, responsible-play rules,
deposits, game rules, claims/settlement, withdrawals, fees, age/eligibility and
full policy wording were not reviewed in this bounded smoke. No content is
certified for production.

External app, store, payment and support destinations were not opened, probed
or contacted; APK metadata/checksum and external download availability were
not verified. Any future approval should provide the approved metadata and
wording, resolve C-01/C-02, and require a separate release-candidate review.
