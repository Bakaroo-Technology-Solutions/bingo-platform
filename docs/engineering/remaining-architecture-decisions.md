# Remaining architecture decisions

This note records decisions exposed while comparing the current checkout with
the December 3 review categories supplied for follow-up. The review itself was
not present in this checkout, so this is a source-based status note rather than
a reproduction of its original finding IDs.

## Admin and Player authentication

Admin bearer tokens currently remain in browser local storage. A same-origin
Admin backend-for-frontend or Admin-only HttpOnly cookie boundary would reduce
token exposure to script access, but changes the authentication and deployment
boundary and requires CSRF, origin, cookie-scope, and session-expiry controls.
The current local-storage behavior and tradeoff are documented in
[`authentication-review.md`](../security/authentication-review.md). Decide
whether to retain that model with its XSS exposure or fund and operate the BFF /
cookie boundary before changing storage.

Player currently uses a bounded access-token session with no refresh token.
Seamless refresh needs product/security decisions on access and refresh
lifetimes, one versus multiple device sessions, family revocation, concurrent
refresh grace, persistent-login consent, offline logout, audit retention, and
client rollout. Keep the current expiry behavior until those decisions are
approved.

## Money JSON contract

Spring serializes response `BigDecimal` values as unquoted JSON numbers. The
backend Jackson test verifies the JSON token retains all decimal digits, but
Admin's JavaScript JSON parsing and Player's `num`/`double` models can round
large values. Several Admin response interfaces also currently declare these
fields inconsistently as `string`, `number`, or a union. A precision-safe change
needs an API contract decision: introduce decimal strings in a versioned
response contract, or adopt and support lossless JSON parsers in both clients.
Do not treat a TypeScript union alone as a precision fix.

## Receiving-account identity

Receiving account numbers are encrypted using randomized AES-GCM ciphertext,
so the ciphertext cannot provide duplicate detection. Before adding a unique
constraint or making account creation broadly available in Admin, approve the
canonical bank/provider identity and duplicate policy, then audit existing
accounts and migrate a keyed identity digest. No shared database was inspected
for this review.

## Schema inventory and API retirement

No live database schema was inspected. Migration files are retained history;
an object absent from current Java references is not by itself evidence that a
live table or column can be dropped. Produce a read-only schema and usage
inventory before proposing a forward cleanup migration.

`GET /api/v1/admin/dashboard/trends` has no current Admin page caller. The
Admin API helper and backend endpoint remain, and the endpoint is part of the
generated OpenAPI contract. Confirm external consumers and the API deprecation
policy before marking it deprecated or removing it.
