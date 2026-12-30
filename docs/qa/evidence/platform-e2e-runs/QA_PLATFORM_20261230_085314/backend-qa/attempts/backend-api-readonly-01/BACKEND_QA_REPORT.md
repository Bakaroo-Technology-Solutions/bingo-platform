# Backend API QA — Read-only Contract Attempt

**Parent run:** `QA_PLATFORM_20261230_085314`  
**Attempt:** `backend-api-readonly-01`  
**Generated:** 2026-12-30  
**Source commit:** `5aff9836d25baf86acba3db2dd2f2dfa7f50aec5`  
**Source fingerprint:** `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`  
**Backend:** local `http://127.0.0.1:8080`, profile `android-test`  
**Evidence:** [API contract](API_CONTRACT_REPORT.md), [cases](BACKEND_TEST_CASES.csv), [migration/scheduler](MIGRATION_AND_SCHEDULER_REPORT.md), [defects](BACKEND_DEFECTS.md), [fresh readiness](readiness.json).

## Result

**PARTIAL / NO-GO for API contract parity.** The expected local backend was
reverified without starting, stopping, or restarting it. A public, read-only
GET to `/v3/api-docs` succeeded. The live document remains structurally
different from the checked-in OpenAPI snapshot. Authenticated pagination,
filtering, sorting, and response-schema behavior could not be exercised:
fresh preflight found no local Admin listener on port 5174 and blocked the
independent QA database-isolation verification because a run-specific Flyway
validation directory already existed. No authenticated GET was attempted.

No credential or token was read, submitted, or recorded. No POST, PUT, PATCH,
DELETE, financial operation, message send, fixture creation, provider call,
database mutation, or service lifecycle action was performed.

## Parent runtime/source identity re-verification

The parent `backend-identity.json` and `run-manifest.json` match the requested
source baseline. Fresh `Test-LocalQAEnvironment.ps1 -RequestedScope Backend`
evidence reports backend runtime **PASS**, notification routing **PASS**, and
QA health/bind policy **PASS**. The live listener is bound only to
`127.0.0.1:8080`; it is still parent PID `27048`, running Java 25. The artifact
hash matches the parent identity evidence. Effective profile/schema in the
parent identity are `android-test` / `bingo_qa_test`; parent Flyway is V172,
draw scheduling is disabled, and financial posting/simulation is disabled.

The fresh preflight's independent functional QA database isolation component
is **BLOCKED**, not promoted from the parent evidence: its exact detail is
“A run-specific Flyway validation directory already exists.” Therefore this
attempt does not claim a fresh successful read-only grant/Flyway-history
verification. Notification routing PASS is configuration/isolation evidence,
not proof that delivery or dispatch was exercised.

Preflight also reports **no local Admin listener on port 5174**. Although the
ignored synthetic Admin configuration is present, this attempt did not use it:
the available Admin browser runner performs sign-in and/or stateful workflows,
and no approved GET-only authenticated runner or current authenticated local
session was available. API sign-in would require a prohibited POST. The
scenario was therefore blocked rather than bypassing the constraint.

## Evidence and scenario summary

| Scenario | Status | Evidence level | Result |
|---|---|---|---|
| `API-CONTRACT-01` live OpenAPI GET and snapshot comparison | FAIL (parity assertion) | CONNECTED_API + STATIC | Live `/v3/api-docs` returned HTTP 200, OpenAPI 3.1.0. Comparison found 288 live paths vs 244 snapshot paths; 44 live-only paths; 317 vs 261 schemas; 58 live-only schemas, 2 snapshot-only schemas, and 58 common-schema differences in compared property names/type/required sets. |
| `OPS-02` safe Admin list pagination/filter/sort behavior | BLOCKED | NOT_EXECUTED | No authenticated GET sent. No local Admin listener on 5174; fresh database-isolation preflight is blocked; no GET-only authenticated runner/current session. |
| `API-RESP-01` authenticated GET response schemas | BLOCKED | NOT_EXECUTED | No authenticated GET sent for the same exact preflight/runner reasons. Live OpenAPI schema metadata is documentation evidence only, not endpoint response behavior. |
| `API-NOTIF-ISO-01` outbound notification isolation | PASS (configuration only) | STATIC / PREFLIGHT | Fresh preflight reports Android-test mail loopback-only and external/push delivery disabled. Delivery/dispatch was not invoked. |
| `API-NOTIF-DISPATCH-01` notification generation/delivery | NOT_EXECUTED | NOT_EXECUTED | No record or message was created/sent; no delivery behavior claimed. |
| `API-WS-ORDER-01` authenticated ordering/reconnect/recovery | BLOCKED | NOT_EXECUTED | No token or suitable authenticated client/session fixture was available; no session was created, invalidated, or changed. |

Unauthenticated endpoint probes were not repeated; they were previously
covered by the parent backend report and are outside this attempt's scope.
Database persistence and behavior were not inferred from OpenAPI metadata.

## Command outcomes

- Read-only local preflight: PowerShell process exit `0`; requested `Backend`
  scope **BLOCKED**. See `readiness.json` and `remediation-report.md`.
- Read-only `GET http://127.0.0.1:8080/v3/api-docs`: HTTP `200`, no redirect,
  JSON; command exit `0`.
- In-memory live/snapshot comparison: command exit `0`; parity assertion
  **FAIL**. The utility completed normally; the comparison result is not a
  successful parity assertion.
- No other API route, WebSocket, notification dispatch, database write, or
  service lifecycle command was executed.

## Recommendation

Do not treat this partial result as backend API acceptance or release
certification. Resolve the stale OpenAPI snapshot through the normal owner
workflow, clear the documented preflight blocker through an approved fresh
read-only verification path, and provide a safe authenticated GET-only runner
and known read-only fixtures before attempting `OPS-02`, response-schema
behavior, or WebSocket scenarios. No source, parent checkpoint, scenario
matrix, or prior report was changed.
