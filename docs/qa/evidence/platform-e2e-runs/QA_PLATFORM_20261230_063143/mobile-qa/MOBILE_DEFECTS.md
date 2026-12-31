# Player Mobile Defects

## Confirmed defects

None confirmed in this limited unauthenticated run.

## Observations and blockers (not classified as defects)

1. **Existing synthetic login attempt was rejected in same-run preflight.** The configured ignored PIN was not reset, changed, re-entered, or retried. The UI showed a sign-in screen with a session-expired notice. The evidence cannot distinguish an invalid/stale fixture value from an application authentication defect; keep `AUTH-01` **BLOCKED**.
2. **Player runtime API/WebSocket origin is unverified.** Host-loopback API and unauthenticated WebSocket endpoint reachability passed, but the app's runtime origin was not logged and the emulator-side HTTP probe yielded no status. Do not treat package identity or an ADB reverse mapping as destination proof.
3. **Device-level probe tooling is limited.** Android `toybox wget` is unavailable; `toybox nc` did not yield an HTTP status line. Appium is not installed. These are coverage blockers, not application defects.
4. **Financial, provider, and notification scenarios were not run.** No financial state was changed, no external service was contacted, and no Player push simulator was available.

No remediation is proposed without a reproducible defect and confirmed test-fixture validity.
