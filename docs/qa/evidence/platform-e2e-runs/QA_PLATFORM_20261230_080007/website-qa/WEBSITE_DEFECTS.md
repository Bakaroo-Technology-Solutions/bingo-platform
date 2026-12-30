# Website Defects — `QA_PLATFORM_20261230_080007`

This inventory retests the two Website findings from
`QA_PLATFORM_20261230_063143`. It does not combine them with the distinct
claim-wording finding that reused WEB-DEF-02 in another run.

## WEB-DEF-01 — Release invitation conflicts with unavailable platform cards

- **Original severity:** MEDIUM
- **Current disposition:** RESOLVED in local behavior
- **Component:** Homepage, download page, header CTA, platform cards and release FAQ
- **Verification:** Playwright MCP with both default unavailable settings and
  test-only loopback release destinations.
- **Resolution:** Platform availability and destination are centralized in
  `src/config/site.ts`. Homepage, download copy, FAQ, header action and cards
  now derive from the same state. A platform is actionable only when its
  availability is explicitly `released` and its destination is HTTP(S).
- **Unavailable-state result:** Both cards said “Coming soon”; the home CTA
  said “Check availability”; no Android download or iOS beta invitation was
  present.
- **Configured-state result:** Each platform rendered its own action using
  synthetic loopback-only test destinations. No test destination was followed.
- **Evidence:** [`WEBSITE_QA_REPORT.md`](WEBSITE_QA_REPORT.md);
  `test-results/qa-runs/QA_PLATFORM_20261230_080007/website-qa/download-coming-soon-mobile.png`;
  `test-results/qa-runs/QA_PLATFORM_20261230_080007/website-qa/download-configured-desktop.png`.
- **Remaining release blocker:** Actual owner-approved Android/iOS release
  destinations and release approval were not supplied or verified. The test
  URLs are not production evidence.

## WEB-DEF-02 — Account-deletion instructions require an unpublished contact

- **Original severity:** MEDIUM
- **Current disposition:** RESOLVED in local behavior; production contact blocker remains
- **Component:** Help and account-deletion pages
- **Verification:** Playwright MCP on both pages with no support channels
  configured.
- **Resolution:** Both pages use the same `getSupportChannels()` source and
  shared `SupportContacts` component. When no verified channel is configured,
  both show an explicit unavailable state; the deletion page no longer
  instructs visitors to email an unpublished address, provide a phone number,
  or expect a particular verification, timing, or retention outcome.
- **Actual result:** Help and account deletion disclosed that no verified
  contact is configured and that requests cannot currently be submitted
  through the site. No contact link or invented address/number rendered.
- **Evidence:** [`WEBSITE_QA_REPORT.md`](WEBSITE_QA_REPORT.md);
  `test-results/qa-runs/QA_PLATFORM_20261230_080007/website-qa/help-no-support-mobile.png`;
  `test-results/qa-runs/QA_PLATFORM_20261230_080007/website-qa/account-deletion-no-support-mobile.png`.
- **Remaining release blocker:** No owner-approved support email, Telegram, or
  WhatsApp destination was available in local configuration. Do not publish
  until the owner supplies the approved contact configuration and the
  production build is retested.

## Defect disposition

Both requested defects are resolved as implementation defects for the tested
local configurations. Public release remains blocked by the missing verified
release destinations and support contact; this report does not assert release
approval or legal-policy approval.
