# Backend API Contract Report

**Run:** `QA_PLATFORM_20261230_085314`  
**Backend:** local `android-test`, PID `27048`, `bingo_qa_test` Flyway V172  
**Source commit:** `5aff9836d25baf86acba3db2dd2f2dfa7f50aec5`  
**Status:** Partial; read-only contract plus authorized Admin and unauthenticated
authorization checks executed. Full authenticated contract coverage remains
blocked.

## Executed evidence

All application requests used a redirect-disabled HTTP client with proxying
disabled and targeted only `http://127.0.0.1:8080`.

| Scenario | Expected | Actual | Result |
|---|---|---|---|
| `GET /v3/api-docs` | HTTP 200, OpenAPI document | HTTP 200, OpenAPI 3.1.0 | PASS |
| Unauthenticated `GET /api/v1/me` | HTTP 401, `UNAUTHORIZED`, matching response path | HTTP 401, `UNAUTHORIZED`, `/api/v1/me` | PASS |
| Unauthenticated `GET /api/v1/admin/roles` | HTTP 401, `UNAUTHORIZED`, matching response path | HTTP 401, `UNAUTHORIZED`, `/api/v1/admin/roles` | PASS |
| Unauthenticated `GET /api/v1/sessions` | HTTP 401; live OpenAPI declares global Bearer JWT security | HTTP 401 | PASS |
| Admin UI sign-in and authenticated `GET /api/v1/auth/me` | HTTP 200 for authorized STAFF identity | Login HTTP 200; `/api/v1/auth/me` HTTP 200 in the Admin run's redacted local result | PASS |
| One verified synthetic Player login attempt | Active account with matching credential should authenticate unless session policy rejects it | HTTP 409, `PLAYER_ALREADY_LOGGED_IN` | BLOCKED |
| Live OpenAPI versus `bingo-backend/openapi.json` | Route and schema inventory parity | 288 versus 244 paths; 44 live-only paths; 2 checked-in-only schemas and 58 live-only schemas | FAIL |

The checked-in contract contains every path found in the live document, but
does not describe 44 live routes, including current payment-gateway device,
enrollment, receiving-account, reconciliation, and staff-role endpoints. The
live schema inventory has 317 names versus 261 in the checked-in snapshot.
The checked-in-only schemas are `HistoricalClaimRecoveryStatus` and
`HistoricalWinClaimClassification`. No field-by-field schema comparison was
performed.

## Confirmed finding

**SBQA-API-20261230-001 — checked-in OpenAPI snapshot is stale** (medium).
The live API exposes 44 routes absent from the checked-in contract snapshot.
This is a contract-artifact discrepancy; these results do not establish that
the live endpoints themselves malfunction. The snapshot was left unchanged to
preserve the verified shared backend source baseline.

## Not executed

Authenticated response schemas, validation boundaries, pagination/filter/sort,
notification isolation, WebSocket authentication/order/reconnection, and
Player-owned resource checks remain unexecuted. The configured synthetic
Player account was verified active, its credential matched the stored hash,
and its account throttle bucket showed no active lockout. One current local
login attempt returned `PLAYER_ALREADY_LOGGED_IN`; it was not retried and no
session was invalidated. The exact response from the older rejected attempt
was not retained, so its historical reason cannot be proven. Financial
posting, provider calls, and mutating API operations were excluded.
Admin QA separately recorded an authorized STAFF login and authenticated
`GET /api/v1/auth/me` response as HTTP 200; that read did not exercise the
unavailable finance-role boundaries or the page, filter, and pagination
contracts listed above.
