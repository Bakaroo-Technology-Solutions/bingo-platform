# Backend Defect Register — Read-only Attempt

## Confirmed existing finding

| ID | Severity | Finding | Attempt outcome |
|---|---|---|---|
| `SBQA-API-20261230-001` | Medium (existing classification) | Checked-in OpenAPI snapshot is stale relative to live OpenAPI. | Reverified: 44 live-only paths, 0 snapshot-only paths, 58 live-only schemas, 2 snapshot-only schemas, and 58 common-schema type/required/property-name discrepancies. No source or contract file was changed. |

This attempt adds no new defect ID. The endpoint retrieval itself returned
HTTP 200; the failed assertion is snapshot parity, not a demonstrated runtime
failure of the listed API endpoints.

## No other confirmed defect

Authenticated pagination, filtering, sorting, response-schema behavior,
notification delivery, and WebSocket ordering/reconnection were not exercised.
Their status is BLOCKED or NOT_EXECUTED, not PASS or FAIL. No conclusion about
their runtime correctness is made.
