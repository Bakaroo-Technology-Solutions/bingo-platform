# Admin Defects and Blockers

## Confirmed application defects

None established. The Admin UI could not be reached, so no application
behavior was exercised from which to confirm a product defect.

## Execution blockers

1. **No local Admin listener** — Fresh Admin-scope preflight
   `QA_PLATFORM_20261230_072924` reports no listener on approved port `5174`.
   The Admin app was not started.
2. **No acceptable current-run backend identity** — Current-run backend
   evidence identifies PID `14368` as a prior-run process from
   `QA_PLATFORM_20261230_063028` with a different source commit. The source
   fingerprint match and prior health response do not satisfy current-run
   identity. Per request, the process was not stopped, replaced, or
   re-identified.
3. **Fresh DB verification gate unavailable in preflight process** — The
   fresh Admin preflight could not establish functional QA database isolation
   because process-scoped read-only verifier credentials were unavailable.
   The earlier same-run backend preflight evidence was preserved and not
   rewritten.
4. **No safe UI authentication route under current conditions** — The
   documented guarded Admin runner is the scheduling E2E and creates/cancels
   retained application state. The generic Admin Playwright specs are not an
   approved guarded runner for this current live listener. Neither was run.
5. **Explicitly excluded operations** — Invitations, application data
   changes, financial actions, settlement/posting, external provider calls,
   backend startup/restart, and process termination were out of scope and
   not performed.

These are environment/authorization blockers, not defect findings. Do not
assign severity or infer a root cause until the Admin UI and an accepted
current-run backend are safely available.
