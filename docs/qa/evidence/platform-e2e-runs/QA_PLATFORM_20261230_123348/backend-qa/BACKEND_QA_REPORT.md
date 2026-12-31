# Backend QA — Read-only API slice

- **Run:** QA_PLATFORM_20261230_123348 — **attempt:** Backend-readonly-api-01
- **Execution time:** 2026-12-30T12:47:47-05:00 (local)
- **Source commit:** `e58d792cdad724f8dc8723b3d6c58360ae14073d`
- **Source fingerprint:** `2B5219C38B50F480480F911639E204E01F1A18777C5F303A5058D8740172AE0C`
- **Backend artifact:** SHA-256 `C47E1D0A9CD4F0E9C1D22A00DFD7DD32760B972F52475D9186080BECCF297D69` (parent manifest artifact `backend-sha256:C47E1D0A9CD4F0E9C1D22A00DFD7DD32760B972F52475D9186080BECCF297D69`)
- **Actual runtime:** `http://127.0.0.1:8080`, Spring profile `android-test`, schema `bingo_qa_test`, loopback MySQL port 3306, Flyway V172; Java 25.0.2.
- **Preflight:** Backend and FunctionalInfrastructure were `READY` at 12/30/2026 12:37:26; local database identity/isolation and notification routing checks passed. Draw scheduler and financial posting/simulation were disabled. No service was launched, restarted, or stopped by this slice.
- **OpenAPI baseline:** checked-in `bingo-backend/openapi.json`; live spec and comparison are linked below. Existing comparison status is `DRIFT`; it was not regenerated or modified.

## Result

**Limited unauthenticated GET slice: PASS (9/9 cases).** One health request returned HTTP 200 / `UP`; eight unauthenticated API GETs returned HTTP 401 and JSON `ApiErrorResponse` conforming to the checked-in schema, with matching status, path, and correlation echo. The eight paths are `/api/v1/rooms`, `/api/v1/me`, `/api/v1/wallet/balance`, `/api/v1/wallet/transactions`, `/api/v1/support/tickets`, `/api/v1/admin/dashboard/metrics`, `/api/v1/admin/players`, and `/api/v1/admin/deposits`. The checked-in OpenAPI declares global bearer security and a 401/403 `ApiErrorResponse` for these operations; `/api/v1/rooms` is not treated as public.

The initial local checker tentatively expected `/api/v1/rooms` to be a public 200 and parsed one ISO timestamp as a PowerShell `DateTime`. The original response evidence was preserved; these assumptions were corrected against the checked-in OpenAPI security and JSON schema, then all nine captured responses were validated from raw JSON without another network request. No server/API defect was found in the exercised slice.

The already captured live OpenAPI request returned HTTP 200 (see comparison evidence). No additional OpenAPI request was issued, no snapshot/assertion was regenerated, and no existing API evidence was altered. The 401 API response also independently confirms local routing to a real API operation.

## Safety and evidence

All nine requests were `GET` to exact documented/known loopback paths, used no Authorization header, cookie, or credential, did not follow redirects, and sent a bounded correlation ID. No POST/PUT/PATCH/DELETE, database mutation/query, Maven test, migration, scheduler action, notification dispatch, payment/SMS/provider call, or external/remote application request occurred. No identity session was opened; Admin/Player identity sessions remain owned by their active UI agents. Request/response bodies and full correlation details are retained **only** in ignored `test-results/qa-runs/QA_PLATFORM_20261230_123348/backend-qa/readonly-api-raw.json`; tracked reports contain redacted status/schema outcomes. Notification routing isolation was preflight-verified; this slice caused no notification delivery.

## Blocked coverage

Six connected scenarios remain **BLOCKED / not executed** pending completion of Admin and Mobile UI work and safe approved role fixtures: authenticated positive self access (`BE-AUTH-POS-001`), RBAC/ownership (`AUTHZ-01`), authorized pagination/filter (`OPS-02`), notification generation/delivery behavior (`BE-NOTIFY-001`), WebSocket authorization/recovery (`GAME-05`), and idempotency/concurrency (`CONC-01`). These require scenario-specific fixtures and, where applicable, database invariants. No tokens or role identities were requested or used.

Maven integration, schema migration/upgrade, scheduler execution/recovery, notification dispatch, authenticated role behavior, pagination/filter, and financial flows were not tested. The separate Maven lane remains blocked in parent evidence (V18 versus source requirement V172); it was not accessed.

## Overall assessment

This result is **not** a full backend or release acceptance. Full platform remains **NO-GO / incomplete** while authenticated authorization/business flows and connected UI workflows are blocked and the existing OpenAPI drift is unresolved. See `BACKEND_TEST_CASES.csv` for each case and its exactly-one status.

## Linked evidence

- Live OpenAPI capture: `../api-qa/openapi-live.json` (preserved; not regenerated).
- Existing OpenAPI drift report: `../api-qa/openapi-drift-openapi-20261230_123811_187.json` (HTTP 200, `DRIFT`; preserved).
- Parent runtime identity: `../backend-identity.json`.
- Post-start backend readiness: `../attempts/Backend-poststart-01/readiness.json`.
- Raw response details (ignored/local only): `test-results/qa-runs/QA_PLATFORM_20261230_123348/backend-qa/readonly-api-raw.json`.
- Redacted response validation record (ignored/local only): `test-results/qa-runs/QA_PLATFORM_20261230_123348/backend-qa/readonly-api-validation.json`.
