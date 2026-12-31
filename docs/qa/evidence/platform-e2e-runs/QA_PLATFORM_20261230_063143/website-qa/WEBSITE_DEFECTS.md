# Website Defects — `QA_PLATFORM_20261230_063143`

Local rendering and navigation were functional. The findings below concern
content/usability, not source changes; no website source was modified.

## WEB-DEF-01 — Release invitation conflicts with unavailable platform cards

- **Severity:** MEDIUM
- **Component:** `bingo-website` home and download pages
- **Business impact:** A visitor is invited to download the Android app or join
  the iOS TestFlight/beta, but both platform panels say “Coming soon” and
  provide no destination. The wording can create an unsupported expectation
  that a release is available.
- **Reproduction:** Open `http://127.0.0.1:4321/`; read the hero and app
  invitation; open the local “Get the app” link to `/download/`; compare the
  copy with the Android and iPhone/iOS cards.
- **Expected:** Public availability copy matches the configured release state
  and only directs users to approved, available destinations.
- **Actual:** Home/download copy invites downloading the Android APK and
  joining iOS TestFlight/beta; both rendered cards say “Coming soon” and no
  release link is present.
- **Evidence:** `test-results/qa-runs/QA_PLATFORM_20261230_063143/website-home-desktop.png`;
  rendered download-page observation; site-only network capture shows local
  route requests only for this check.
- **Suspected cause (unconfirmed):** General promotional copy is not conditioned
  on the platform availability configuration.
- **Recommended remediation:** Keep unavailable wording consistent across
  home/download pages, or publish only after Product/Operations approve release
  status and provide verified Android/iOS metadata and destinations.
- **Approval note:** This is a public-content finding, not proof that either
  store release exists or is approved.

## WEB-DEF-02 — Account-deletion instructions require an unpublished contact

- **Severity:** MEDIUM
- **Component:** `bingo-website` account deletion and help pages
- **Business impact:** The account-deletion page says to email support, but the
  linked Help page provides no verified support channel. A visitor cannot
  follow the published instructions from the current site.
- **Reproduction:** Open
  `http://127.0.0.1:4321/account-deletion/`; read “How to submit a request”;
  follow only the local “Contact Sunset Bingo support” link to `/help/`.
- **Expected:** The account-deletion instructions provide a verified, available
  contact path or clearly state that requests cannot yet be submitted.
- **Actual:** Deletion page instructs the visitor to email support and provide
  a registered account phone number; Help says verified contact channels are
  coming soon and provides no contact address/link.
- **Evidence:** `test-results/qa-runs/QA_PLATFORM_20261230_063143/website-account-deletion-mobile.png`;
  `test-results/qa-runs/QA_PLATFORM_20261230_063143/website-help-mobile.png`.
- **Suspected cause (unconfirmed):** Account-deletion copy assumes support
  metadata is configured even when all configured contact channels are absent.
- **Recommended remediation:** Obtain owner-approved support details and make
  both pages consistent; do not publish placeholder addresses or imply a
  request was submitted. Re-review with Product/Legal before public release.
- **Approval note:** No legal certification is made. No support message was
  sent, and no account identifier or credential was entered.

## Release disposition

The above defects are confirmed in the local rendering. Production
public-content/store approval remains **BLOCKED** by the open NO-GO decision
and unresolved owner approval for support, store metadata, indexing and policy
wording. This file records defects only; no fix was applied.
