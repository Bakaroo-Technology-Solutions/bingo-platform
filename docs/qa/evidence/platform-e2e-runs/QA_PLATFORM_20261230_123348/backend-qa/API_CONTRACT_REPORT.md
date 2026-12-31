# API Contract Report — backend read-only slice

- Run/attempt: `QA_PLATFORM_20261230_123348` / `Backend-readonly-api-01`; execution: 2026-12-30T12:47:47-05:00.
- Source: `e58d792cdad724f8dc8723b3d6c58360ae14073d`, fingerprint `2B5219C38B50F480480F911639E204E01F1A18777C5F303A5058D8740172AE0C`; backend artifact SHA-256 `C47E1D0A9CD4F0E9C1D22A00DFD7DD32760B972F52475D9186080BECCF297D69`.
- Target: loopback `127.0.0.1:8080`; profile `android-test`; `bingo_qa_test`, Flyway V172.
- Static contract source: checked-in `bingo-backend/openapi.json`. OpenAPI version 3.1.0; global bearer security scheme is HTTP Bearer/JWT. The declared unauthenticated error schema is `ApiErrorResponse` with timestamp, status, error, code, message, path, correlationId, and details fields.

## Executed HTTP results

Nine GETs were performed, without auth/cookie/credential and without following redirects: `GET /actuator/health` returned 200 / `UP`; eight documented protected REST operations returned 401 with JSON `ApiErrorResponse`, matching HTTP status, path, and echoed correlation. Exact case IDs, paths, and redacted statuses are in `BACKEND_TEST_CASES.csv`. Bodies and full correlation values are only in ignored local raw evidence. The `/api/v1/rooms` operation was included as a reachability check; OpenAPI's global security declaration means its unauthenticated 401 is expected, not a public 200 contract. Positive authenticated schemas, pagination/filter behavior, role-specific 403 cases, and authorized response compatibility remain BLOCKED.

## Existing OpenAPI drift

The existing comparison evidence records HTTP 200, status `DRIFT`, `globalSecurityChanged=false`, 44 added paths, 6 changed operations, component changes of 58 added / 76 changed / 2 removed, 76 schema-detail entries, and a changed `servers` section. This report does not infer a production impact or assign an unverified root cause; client-impact triage remains open. This slice did not regenerate, overwrite, or assert against the live spec or checked-in snapshot. Preserve the existing capture and resolve only through the approved contract workflow.

- Live spec: `../api-qa/openapi-live.json`.
- Existing comparison: `../api-qa/openapi-drift-openapi-20261230_123811_187.json`.
- Checked-in contract: repository `bingo-backend/openapi.json`.
- Raw response and validator details remain in ignored `test-results/qa-runs/QA_PLATFORM_20261230_123348/backend-qa/`.
