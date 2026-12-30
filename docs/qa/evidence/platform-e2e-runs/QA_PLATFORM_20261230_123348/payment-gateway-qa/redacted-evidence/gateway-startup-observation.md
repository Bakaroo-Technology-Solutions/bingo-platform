# Redacted Gateway Startup Observation

- **Run / attempt:** `QA_PLATFORM_20261230_123348` / `Gateway-nonenrollment-01`
- **Observed:** 2026-12-30, approximately 12:48 local time (UTC−05:00)
- **UI capture method:** Computer MCP, bound to the local emulator window
  `Android Emulator - Galaxy_A17:5556` (ADB serial `emulator-5556`)
- **Application:** `com.bakaroo.bingogateway.local`, version `0.1.0-local`
- **Evidence handling:** The Computer MCP returned a live screenshot in the
  tool result. Its API does not export the image to a caller-selected local
  path, so no raw screenshot file was retained. This file is a redacted
  transcription of visible UI, not a screenshot.

Visible startup state:

- Environment: **Local**
- Runtime diagnostic: **10.0.2.2**
- Registration: **NOT PROVISIONED**
- SMS permission: **Not granted**
- Provider configuration: **Unavailable**
- Receiving assignment: **Needs Admin**
- Connection label: **Online** (device/network state only; not proof of API
  connectivity)
- Candidate, review, delivered and queue counts: **0**
- Last successful synchronization, event delivery and heartbeat: **Never**
- No payment messages received.

No credential, invitation, token, account identifier, SMS body, or payment
reference was present. No control was tapped and no app/device state was
changed during this observation.
