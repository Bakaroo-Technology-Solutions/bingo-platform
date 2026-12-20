# Historical win-claim reconciliation report

**Report date:** 2026-12-20
**Status:** Code-path assessment complete; database-level historical counts not assessed.

## Confirmed risk

`V112__track_automatic_win_claim_sweeps.sql` assigns a completion timestamp to every session that is `CLOSED`. That update does not compare the session's snapshotted patterns and draw history with claims, entitlements, or authorized dispositions. The normal automatic sweep treats a non-null timestamp as complete, so an eligible winning ticket without a claim can be skipped.

No values or historical financial records were read or changed for this report. The approved isolated MySQL test database is not configured in this environment, and production data was not accessed. Consequently, counts of affected sessions, winners, missing claims, and inconsistent records remain **unknown**; they must not be inferred from this code review.

## Corrective behavior

Forward-only migration `V113__stage_historical_win_claim_recovery.sql` stages the closed sessions present during upgrade in a recovery queue. It does not modify V112, session sweep timestamps, claims, entitlements, wallets, or ledger records. The regular scheduled sweep excludes staged sessions until explicit recovery marks them complete.

The Admin-only recovery workflow:

1. Creates a bounded assessment (1–50 sessions) from each session's stored pattern/prize snapshots and server-authoritative draw eligibility.
2. Persists an auditable report and SHA-256 digest without changing claim or financial records.
3. Classifies each eligible ticket/pattern as pending review, approved and credited, rejected, authorized expired, authorized void, missing, or inconsistent.
4. Allows processing only for a safe, latest assessment whose digest is supplied by the caller. A changed report must be assessed again.
5. Creates missing claims through the existing automatic claim validation and notification workflow. Recovered claims remain pending review; this path does not create entitlements or credit wallets.
6. Marks the sweep complete only after a fresh assessment contains no missing or inconsistent obligations. Inconsistent records remain staged for investigation.

Endpoints (Admin role only):

- `POST /api/v1/admin/historical-win-claim-recovery/assessments?afterSessionId=0&limit=20`
- `GET /api/v1/admin/historical-win-claim-recovery/assessments/{assessmentId}`
- `POST /api/v1/admin/historical-win-claim-recovery/assessments/{assessmentId}/process` with the reviewed `reportSha256`

Processing is transactional per session and may be resumed by reusing the persisted assessment after a rollback or backend restart. Replaying a completed assessment does not create additional claims.

## Historical data results

| Classification | Count |
| --- | ---: |
| Pending review claim | Not assessed |
| Approved and credited claim | Not assessed |
| Rejected claim | Not assessed |
| Authorized historical expired disposition | Not assessed |
| Authorized historical void disposition | Not assessed |
| Missing claim | Not assessed |
| Inconsistent records requiring investigation | Not assessed |

Run the Admin assessment against the approved target database and retain its per-session report before submitting any processing requests. Do not process sessions classified as inconsistent; investigate their source records and financial reconciliation first. The automated test database must be isolated and disposable and must never contain production players, credentials, or funds.
