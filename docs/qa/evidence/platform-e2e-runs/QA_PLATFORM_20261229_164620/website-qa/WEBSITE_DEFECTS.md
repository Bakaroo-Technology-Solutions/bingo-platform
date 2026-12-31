# Website Smoke Defects and Blockers

## Confirmed defects

### WEB-CONTENT-001 — Account deletion instructions have no available support channel

- **Severity:** MEDIUM
- **Component:** Public website — account deletion/help
- **Business impact:** A player cannot follow the stated account deletion request procedure because the page instructs them to email support, but no verified support address or channel is published.
- **Reproduction:** Open `/account-deletion/`; read “Email support…” and follow “Contact Sunset Bingo support” to `/help/`.
- **Expected:** The deletion instructions direct users to a verified available channel, or clearly state that requests are not yet available without suggesting an unusable email path.
- **Actual:** `/help/` says support details are coming soon and exposes no contact link.
- **Evidence:** Browser-rendered `/account-deletion/` and `/help/`; local route responses in `test-results/qa-runs/QA_PLATFORM_20261229_164620/website-network-routes.txt`.
- **Suspected root cause:** Public support configuration is unset while deletion wording remains actionable.
- **Recommended remediation:** Publish an owner-verified contact route or change the deletion-page copy to an accurate safe-unavailable state; recheck with Product/Legal/Operations.

### WEB-CONTENT-002 — Download invitation conflicts with unavailable platform states

- **Severity:** LOW
- **Component:** Public website — home/download
- **Business impact:** Visitors may infer that Android/iOS installs are available even though both cards show Coming soon and provide no links.
- **Reproduction:** Read the home hero and `/download/` introduction, then inspect the Android/iOS platform panels.
- **Expected:** Availability language matches configured release state.
- **Actual:** Copy invites users to download the Android APK or join the iOS TestFlight; the platform cards state Coming soon and have no destination.
- **Evidence:** `test-results/qa-runs/QA_PLATFORM_20261229_164620/website-home-desktop-1280.png`; local `/download/` route response in the network capture.
- **Suspected root cause:** Generic release-ready copy is shown alongside the safe unconfigured state.
- **Recommended remediation:** Make the invitation conditional on an approved platform release; preserve Coming soon until approved store metadata exists.

## Approval blockers (not code defects established by this smoke)

- **WEB-APPROVAL-001 — Public release approval not established.** Privacy and terms visibly remain drafts; official support/store metadata and legal/product approval were not verified. The repository’s 2026-12-26 release decision is NO-GO. Keep public/store release readiness BLOCKED pending owner evidence.
- External links, APK/store downloads, and external support channels were not opened or contacted, as required by scope.

## Non-defect observation

- The local Astro development toolbar is visible in screenshots. This is a local development preview and was not evaluated as a production artifact.
- One file, `test-results/qa-runs/QA_PLATFORM_20261229_164620/website-home-desktop.png`, is blank and came from a disconnected browser context. It is not valid evidence; use `website-home-desktop-1280.png`, `website-home-desktop-verified.png`, and `website-home-mobile.png`.
