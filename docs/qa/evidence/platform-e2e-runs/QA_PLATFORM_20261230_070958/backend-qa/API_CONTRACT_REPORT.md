# API Contract Report

**Run:** `QA_PLATFORM_20261230_070958`  
**Status:** **NOT_EXECUTED** for business/API contract verification  
**Current target policy:** `http://127.0.0.1:8080` only

## Evidence collected

The only HTTP request made in this continuation was a bounded,
redirect-disabled `GET /actuator/health` to `127.0.0.1`. It returned HTTP 200,
health `UP`, and database health `UP`. The listener is a prior-run backend,
not a backend identity accepted for this run: its prior identity uses commit
`a86011a85523a2a59ba547b6cf0ac68dca4bb034`, while the assigned source commit
is `6be7dffd363ed872f4268292ca8292efe17bcc35`. Its backend source fingerprint
and artifact hash were checked against the prior run's identity; no current-run
business API requests were made.

No `/v3/api-docs`, authentication, registration, profile, wallet, game,
support, Admin, or WebSocket endpoint was exercised. The prior rejected login
was not retried. No status, schema, pagination, sorting/filter, authorization,
ownership, token invalidation, or error-contract assertion was performed.

## Contract disposition

| Area | Status | Reason |
|---|---|---|
| Actual endpoint inventory | NOT_EXECUTED | Current-run backend identity was not established |
| OpenAPI/live contract drift | NOT_EXECUTED | No OpenAPI or business endpoint request |
| Authentication and authorization contracts | BLOCKED | No login retry; no current-run test identity |
| Registration/request validation | BLOCKED | Fixture bootstrap not run; reward side-effect gate not proven |
| DB persistence/read-back | BLOCKED | No new account or business mutation performed |
| Response schema, status, pagination/filter/sort | NOT_EXECUTED | No business API calls |
| WebSocket auth/order/reconnect/isolation | NOT_EXECUTED | No WebSocket request or authenticated STOMP connection |

The backend README identifies `bingo-backend/openapi.json` as a checked-in
contract snapshot and documents live OpenAPI at `/v3/api-docs`; this report
does not claim that either was compared during this continuation.

## Next action

After resolving the run-ID/listener conflict and verifying a current-run
backend identity, inventory the actual controller/OpenAPI routes and execute
only the approved nonfinancial read-only and authorization cases. Keep
financial posting, provider calls, and all old-credential retries excluded.
