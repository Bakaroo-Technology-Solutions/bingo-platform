# Staff MFA implementation requirements

MFA is not currently supported by the authentication architecture. Treat this
as a separate, approved feature rather than an implicit part of the RBAC or
session changes.

## Required behavior

- Require MFA for all interactive STAFF identities, with phishing-resistant
  WebAuthn/passkeys preferred. If TOTP is offered as a compatibility fallback,
  require a separate recovery flow; do not use SMS or email codes as the second
  factor.
- Keep player authentication and payment-gateway machine credentials separate.
  Do not accept staff MFA challenges or staff sessions as machine credentials.
- Require recent step-up authentication for SYSTEM_ADMIN changes, role and
  delegation changes, sensitive financial approvals/execution, gateway
  credential operations, receiving-account activation, and account-security
  recovery.
- Bind step-up evidence to the authenticated user, session, action, target,
  and relevant expected-version/idempotency data. A generic recent MFA event
  must not authorize a different sensitive operation.
- Keep independent maker-checker authorization in addition to MFA. The
  requester must never approve their own sensitive operation.
- Record enrollment, factor removal, recovery, failed challenges, step-up
  use, and factor resets as sanitized security audit events. Never log factor
  secrets, recovery codes, challenge responses, or bearer tokens.
- Require strong identity verification and a separately audited authorized
  recovery action. Do not silently disable MFA or create a backdoor account.
- Revoke existing staff tokens and refresh any future session credentials
  after enrollment, factor removal, recovery, password change, or suspected
  compromise. Preserve the existing `securityTokenVersion` invalidation
  invariant.
- Apply rate limits, replay protection, challenge expiry, origin/RP validation
  for WebAuthn, secure secret storage, and recovery-code hashing/one-time use.
- Provide localization for enrollment, challenge, error, recovery, and
  step-up-confirmation UI.

## Separate delivery and validation gates

1. Approve an MFA protocol, supported authenticators, identity-proofing
   process, enrollment policy, step-up freshness window, recovery authority,
   and account-lockout behavior.
2. Design versioned persistence and key management; do not store plaintext
   TOTP seeds or recovery codes. Add migration and rollback/recovery procedures.
3. Add backend challenge/session binding and service-layer step-up checks for
   every privileged action. Reject stale, replayed, cross-user, or
   cross-operation proofs.
4. Add Admin enrollment, challenge, recovery, and step-up UX with localization;
   never rely on UI hiding as authorization.
5. Add regression tests for enrollment and removal, concurrent/replayed
   challenges, recovery abuse, token invalidation, cross-tab behavior, player
   and gateway isolation, and maker-checker independence.
6. Roll out with monitored enrollment and explicitly authorized recovery
   procedures. Do not weaken MFA or step-up requirements for UAT.
