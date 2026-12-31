# API Contract Report — Read-only Attempt

**Run:** `QA_PLATFORM_20261230_085314`  
**Attempt:** `backend-api-readonly-01`  
**Backend:** `http://127.0.0.1:8080`, profile `android-test`  
**Source:** `5aff9836d25baf86acba3db2dd2f2dfa7f50aec5`  
**Fingerprint:** `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`

## Executed: live OpenAPI retrieval and comparison

One unauthenticated, read-only request was made to the documentation endpoint
only. The redirect-disabled, proxy-disabled local HTTP client returned HTTP
200, `application/json`, OpenAPI 3.1.0, with no redirect. It did not send an
authorization header.

| Measure | Live | Checked-in `bingo-backend/openapi.json` |
|---|---:|---:|
| Paths | 288 | 244 |
| HTTP operations | 335 | — |
| GET operations | 177 | — |
| Schema names | 317 | 261 |
| Live-only paths | 44 | — |
| Snapshot-only paths | — | 0 |
| Live-only schemas | 58 | — |
| Snapshot-only schemas | — | 2 |
| Common schemas with compared differences | 58 | — |
| GET operations with page/size/sort/filter/search/limit/offset/status/state-style query names | 54 | — |

The 58 common-schema comparison counts differences in top-level `type`,
required-property set, or property-name set. It is not a complete semantic
JSON Schema equivalence test: it does not compare every property’s format,
constraints, nullability, composition, or every response use-site. The count
is therefore a bounded structural discrepancy signal.

Representative live-only paths include current Admin payment-gateway device,
enrollment, receiving-account, reconciliation, and deposit-evidence routes.
These are documentation inventory examples only; this attempt did not call
them. The live-only and snapshot-only schema names are detailed in the
parent-run contract report:
`../../API_CONTRACT_REPORT.md` (the report at the parent `backend-qa/` level).
The parent report records the two snapshot-only names as
`HistoricalClaimRecoveryStatus` and `HistoricalWinClaimClassification`.

**Parity assertion: FAIL.** This re-verifies and extends the parent finding
`SBQA-API-20261230-001`; it is not a newly created defect ID. The GET itself
passed, while the checked-in snapshot does not match the live contract.

## Authenticated GET behavior: blocked

No authenticated list/detail route was requested. The live document identifies
54 GET operations with pagination/filter/search-style parameter names; this
does not establish how a server applies those parameters or whether actual
responses match their schemas.

The stable Admin scenario `OPS-02` (search, filters, sorting, pagination, and
list states) remains **BLOCKED** for this attempt. Fresh readiness evidence at
`readiness.json` records:

- Backend runtime, loopback bind/health policy, and notification-routing
  configuration as PASS.
- No local Admin listener on `127.0.0.1:5174`.
- Functional QA DB isolation as BLOCKED because a run-specific Flyway
  validation directory already exists.
- No approved GET-only authenticated runner/current local session.

No sign-in was attempted because it would require a POST, which is prohibited
for this attempt. No credential/token was used or exposed. Thus actual
pagination, filtering, sorting, response-schema conformance, authorization,
and database-backed result consistency remain unverified.

## Notification and WebSocket boundaries

- **Isolation configuration:** PASS at preflight/configuration evidence level;
  Android-test mail is loopback-only and external/push delivery is disabled.
- **Notification send/dispatch:** NOT_EXECUTED; no event or message was
  generated or sent. Configuration evidence is not delivery evidence.
- **WebSocket sequence/reconnect:** BLOCKED; no current authenticated client,
  token, or safe pre-existing session fixture was available. No session or
  account state was changed.

No unauthenticated access scenarios were repeated; those are documented in the
parent report and owned by the Security QA scope.
