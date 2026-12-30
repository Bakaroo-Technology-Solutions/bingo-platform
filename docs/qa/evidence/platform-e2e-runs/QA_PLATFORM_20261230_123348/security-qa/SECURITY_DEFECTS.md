# Security Defects — Unauthenticated Slice

**Run:** `QA_PLATFORM_20261230_123348` / `security-unauthenticated-01`

## Confirmed vulnerabilities

None confirmed by the bounded unauthenticated GET slice. Four OpenAPI-documented protected GET routes returned HTTP 401 without redirects. No unauthorized data response was observed or retained.

## Unverified security concerns (not confirmed defects)

- Authenticated role-to-permission enforcement, account/role assignment and removal, permission changes, and session behavior after changes were not tested. Requires approved role identities and safe in-process token handling.
- Invalid, expired, revoked and stale tokens; logout/password-change invalidation; disabled-account behavior; and auth throttling were not exercised.
- Gateway enrollment, device authentication, revocation, replay prevention, message source validation and duplicate transaction controls were not exercised.
- Financial-role denial, maker/checker separation, approval gates, settlement and audit integrity were not exercised. No financial request was sent.
- The historical gateway-device GET route used by an earlier scenario is not established by the current checked-in OpenAPI; it was not probed. This is a coverage blocker, not evidence of an authorization defect.
- Runtime audit-log completeness and masking of authenticated personal/financial data remain unverified. The four 401 error responses were JSON and the generic error writer was statically inspected; raw response bodies and logs were not retained.

No application or policy change was made. No defect should be opened or severity assigned from these unverified concerns alone.
