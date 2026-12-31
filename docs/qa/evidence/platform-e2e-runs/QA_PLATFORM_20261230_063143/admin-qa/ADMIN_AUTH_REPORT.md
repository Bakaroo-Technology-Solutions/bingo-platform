# Admin local authentication smoke

- Generated: 2026-12-30T11:38:34.283Z
- Target: http://127.0.0.1:5174 (API http://127.0.0.1:8080)
- Status: PASS (6/6 checks)
- Checks: {"invalidCredentialRejected":true,"validCredentialAccepted":true,"dashboardRendered":true,"sessionPersistedOnReload":true,"logoutReturnedToLogin":true,"protectedRouteRedirected":true}
- Failure stage/type: none / none
- Credential handling: read from Git-ignored local file in-process; no credential or token values logged, passed to MCP, or written to evidence.
- Screenshot: admin-auth-logged-out.png (blank sign-in form; no credential values).
- Note: the first route assertion read the URL before the client redirect completed; the retest waits for the redirect and passes.
