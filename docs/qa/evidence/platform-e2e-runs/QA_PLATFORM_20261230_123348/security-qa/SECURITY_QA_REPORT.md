# Security QA Report — Unauthenticated API Slice

**Parent run:** `QA_PLATFORM_20261230_123348`  
**Module attempt:** `security-unauthenticated-01`  
**Execution:** 2026-12-30, approximately 12:44–12:45 ET  
**Source commit:** `e58d792cdad724f8dc8723b3d6c58360ae14073d`  
**Run source fingerprint:** `2B5219C38B50F480480F911639E204E01F1A18777C5F303A5058D8740172AE0C`  
**Backend source fingerprint:** `82ECAA2B3139627E13CD0090F2083DCFA582A61C9693EDC8A19DFE4A05B40F3D`  
**Backend artifact:** `C47E1D0A9CD4F0E9C1D22A00DFD7DD32760B972F52475D9186080BECCF297D69`  
**Target:** `http://127.0.0.1:8080` — `android-test`, `bingo_qa_test`, Flyway V172

## Result and scope

**PASS — bounded unauthenticated API boundary on four OpenAPI-documented GET routes.** The current backend health request returned HTTP 200. Four protected routes returned HTTP 401 with JSON responses and response correlation IDs; no redirects occurred. No credentials, tokens, cookies, browser, emulator, writes, or non-loopback application requests were used. The runtime response bodies were not retained; the implemented authentication entry point writes a generic `UNAUTHORIZED` error envelope (generic message, request path, timestamp, correlation ID, and empty error list), rather than account or financial records.

This is not authenticated RBAC coverage. Role-specific positive and negative API authorization, Admin navigation, role assignment/removal, permission changes, session behavior after changes, and financial authorization remain **BLOCKED** pending approved role identities and safe in-process token handling. No claim is made that hidden UI controls protect APIs.

## Gate evidence

- Parent `attempts/Backend-poststart-01/readiness.json` records requested scope `Backend` as **READY** at 12:37:26 ET. It reports backend runtime and functional DB isolation PASS, including source/artifact identity, loopback bind, runtime identity, health and V172 checksum validation.
- `backend-identity.json` matches the requested run commit/fingerprint, target profile/schema/host/version and current artifact. A local recheck confirmed the recorded PID was present, the Java 25 executable and `android-test` process identity matched, and the artifact file SHA-256 matched the recorded artifact SHA-256. Financial posting/simulation and the draw scheduler were disabled.
- A direct current health GET to the exact loopback origin returned 200; correlation ID: `sqa-20261230124443-health`.
- The checked-in `bingo-backend/openapi.json` documented GET and 401 responses for SQA-RUN-01 through SQA-RUN-04 before requests were sent. Redirect following and cookies were disabled. Each request contained only a generated `X-Correlation-Id`; no `Authorization` header was set.
- A previously retained SQA-RUN-05 route, `/api/v1/admin/payment-gateway/devices`, was not present as a documented GET in the current checked-in OpenAPI. It was not sent and is **BLOCKED** rather than inferred from historical evidence.
- A first local response-classification attempt required a correction; the bounded final verification reissued the same four routes. Stable IDs are retained and correlation IDs distinguish the final responses. No raw response body or application log was saved.

## Executed requests

| Stable case | GET path | Expected | Observed | Correlation ID | Status |
|---|---|---:|---|---|---|
| `SQA-RUN-01` | `/api/v1/auth/me` | 401 | 401; JSON; no redirect | `sqa-20261230124509-sqa-run-01-r3` | PASS |
| `SQA-RUN-02` | `/api/v1/admin/dashboard/metrics` | 401 | 401; JSON; no redirect | `sqa-20261230124509-sqa-run-02-r3` | PASS |
| `SQA-RUN-03` | `/api/v1/admin/players?page=0&size=1` | 401 | 401; JSON; no redirect | `sqa-20261230124509-sqa-run-03-r3` | PASS |
| `SQA-RUN-04` | `/api/v1/admin/finance/ledger/trial-balance` | 401 | 401; JSON; no redirect | `sqa-20261230124509-sqa-run-04-r3` | PASS |
| `SQA-RUN-05` | Historical gateway-device GET path not found in checked-in OpenAPI | safe documented GET required | no request sent | N/A | BLOCKED |

Responses in the final batch were 232, 248, 238 and 259 bytes respectively. Bodies were inspected only in-process for response classification and were not persisted or copied into this report. Source review confirms the configured authentication entry point returns a generic `UNAUTHORIZED` envelope. Health was checked separately and is not counted as a protected authorization case.

## Authorization model discovered — static only

`SecurityConfig` is stateless, disables form login and HTTP Basic, protects `/api/v1/me`, `/api/v1/auth/me` and Admin APIs with role/authority boundaries, and requires authentication for unmatched routes. `/api/v1/admin/**` requires `STAFF_IDENTITY`; `/api/v1/payment-gateway/devices/**` requires `ROLE_PAYMENT_GATEWAY`. Player self-service routes are principal/role gated. Current staff templates and their permission sets are recorded in `RBAC_PERMISSION_MATRIX.csv` from `StaffRoleTemplate` and `StaffPermission`. This is source-defined policy, not proof of live user assignments or runtime permission enforcement.

The permission templates are intentionally differentiated. In current source, `FINANCE_OFFICER` includes ledger-backfill execute but not deposit confirm/reject or adjustment approve; `FINANCE_MANAGER` includes deposit confirm/reject and adjustment approve/reject but not ledger-backfill execute. These source facts do not authorize any financial operation and were not exercised.

## Coverage and limitations

- Connected API coverage: four unique documented protected GET routes; each denied without credentials.
- Static authorization-model coverage: route-level SecurityConfig and role-template/permission inventory.
- Authenticated API/UI coverage: none. Invalid/expired/revoked tokens, logout, password changes, disabled accounts, rate limits, permission/role lifecycle, cross-player isolation, support/finance separation and Admin navigation were not tested.
- Gateway enrollment, signatures, revocation, replay and message-source validation were not tested.
- Financial authorization, ledger writes, approvals, settlement, data mutation and audit immutability were not tested.
- No database query was made by the HTTP slice; the already-completed guarded preflight performed its documented read-only verification.

**Release recommendation:** This limited result does not change the platform NO-GO disposition. Do not treat it as release authorization or full security acceptance. Authenticated RBAC and financial authorization remain unverified.

## Evidence files

- `redacted-evidence/backend-preflight-summary.json`
- `redacted-evidence/unauthenticated-get-results.json`
- `RBAC_PERMISSION_MATRIX.csv`
- `SECURITY_TEST_CASES.csv`
- `SECURITY_DEFECTS.md`
- `checkpoint.json`
