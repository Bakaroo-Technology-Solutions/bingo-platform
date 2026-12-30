# Sanitized browser-attempt evidence

**Attempt:** `admin-ui-02-readonly`  
**Source:** `5aff9836d25baf86acba3db2dd2fdfa7f50aec5` / `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`

- Post-start local Admin preflight: READY. Backend PID `27048` was reused; Vite PID `34128` listened on `127.0.0.1:5174` and was stopped by this attempt.
- Headless browser opened `http://127.0.0.1:5174/login`; sign-in heading, one email text input, one password input, and a Sign in button were observed. No credential-entry screenshot was captured.
- The local runner read only the approved ignored `bingo-admin/.env.qa` in-process and returned `SAFE_LOCAL_RUNNER_ERROR=Error` with process exit code 1. Its result JSON was not written. No credential values, token, raw browser trace, or raw application log line is retained here.
- A sanitized log query found Admin-auth status events at `09:38:29` (401) and `09:40:28` (200) local time. There was no retained correlation ID linking either event to this browser attempt. Consequently, the browser runner's authenticated state and any automatically loaded dashboard response are **unverified**. No additional login was attempted.
- No browser navigation to player, dashboard, campaign, report, notification, operations, or Gateway views was confirmed. No user/financial/game/provider/notification mutation, export, job execution, or fixture creation was invoked.
- Read-only DB query 1: `SELECT COUNT(*), COALESCE(SUM(status='ACTIVE'),0), COALESCE(SUM(status='SUSPENDED'),0) FROM users WHERE identity_type='PLAYER'` → `1, 1, 0`.
- Read-only DB query 2: `SELECT COUNT(*) FROM bingo_sessions WHERE state IN ('STARTED','DRAWING') AND started_at IS NOT NULL AND ended_at IS NULL` → `0`.
- These are after-attempt aggregate counts; no before/after database comparison or dashboard/API reconciliation was captured.

