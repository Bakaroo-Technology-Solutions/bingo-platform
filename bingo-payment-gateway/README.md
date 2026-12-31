# bingo-payment-gateway

Private, company-managed Android application for collecting *candidate* Telebirr payment confirmation SMS events and forwarding them to Sunset Bingo. This is not a player app and has no wallet, deposit-approval, withdrawal, or financial mutation capability. A parsed or backend-acknowledged SMS remains **UNVERIFIED** and must never by itself authorize wallet credit.

## Build

This standalone Android project compiles and targets stable Android 16 (API 36), with minimum Android 8.0 (API 26), Java and Kotlin bytecode targets 17, Kotlin 2.4.0, Gradle 9.3.1, and Android Gradle Plugin 9.1.1. It uses Compose BOM 2026.06.01, Activity Compose 1.13.1, Core KTX 1.18.0, Lifecycle 2.10.0, Room 2.8.5, WorkManager 2.12.0, OkHttp 5.3.0, and coroutines 1.11.0. Android 17 (API 37) is currently preview; newer Compose/Core/Lifecycle/OkHttp artifacts require API 37, so the app intentionally stays on stable API 36-compatible dependencies. AGP 9.1.1 supports Gradle 9.3.1 and SDK Build Tools 36.0.0. Install Android SDK Platform 36 and Build Tools 36.0.0. Use JDK 17 or 25 for Gradle; CI uses JDK 17. Java source/target compatibility and the Kotlin JVM target remain 17. See the [Android 16 SDK setup](https://developer.android.com/about/versions/16/setup-sdk) and [AGP 9.1 release compatibility notes](https://developer.android.com/build/releases/agp-9-1-0-release-notes).

Installable development/QA debug builds are signed only with the local Android debug key. Production distribution must use organization-approved private device management and company-controlled release signing; Google Play distribution must separately satisfy its SMS permission policy. Do not publish this as a public consumer app.

### Environment variants and release signing

The backend origin is compiled into each Android product flavor and shared by enrollment, heartbeat, event ingestion, provider-configuration synchronization, credential rotation, and retry. There is no runtime URL override or editable backend URL.

| Flavor | Displayed environment | Application ID | Backend origin | Cleartext |
| --- | --- | --- | --- | --- |
| `dev` | Development | `com.bakaroo.bingogateway.dev` | `http://10.0.2.2:8080` by default | Emulator debug only |
| `qa` | QA | `com.bakaroo.bingogateway.qa` | Explicitly configured | Emulator debug only |
| `prod` | Production | `com.bakaroo.bingogateway` | `https://api.bingo.bakaroo.com` | No |

Dev and QA have separate application IDs and app data. Dev accepts only the
emulator host and a configured local port via `-PgatewayDevBackendUrl`.
QA builds require an explicit `-PgatewayQaBackendUrl=http://10.0.2.2:8080`
for local emulators and must use a verified guarded QA backend, not DEV. An
`-PgatewayQaBackendUrl=https://api.test.bingo.bakaroo.com` selects the isolated
HTTPS test origin for a separately authorized non-local workflow. Existing
local QA automation must never use that remote origin. Emulator endpoints
cannot be packaged as release APKs. Remote QA and production require HTTPS;
redirects remain disabled.

On upgrade, an older saved backend URL is used only to verify that the existing device configuration belongs to this flavor. A matching legacy configuration is migrated to the profile marker and the saved URL is discarded. A mismatch or unverifiable saved configuration pauses synchronization and prevents re-enrollment from the screen. Credentials and queued events are retained for authorized recovery; do not clear app data or install another environment build over an active installation to resolve a conflict. Newly generated signing-key aliases include the environment ID; existing aliases are retained so upgrades do not invalidate enrolled keys.

Saved device configuration is also bound to the compiled backend origin. Existing
profile-only records migrate only when the current origin matches that profile's
original pinned origin; a changed or unverifiable origin fails closed without
discarding credentials or queued events.
The former `com.bakaroo.bingogateway.local` package is a separate Android app
from the new dev and QA packages; its data does not transfer automatically.
Keep that installation and its queued evidence until an authorized recovery
procedure is complete. A prior QA or dev installation bound to the hosted
test origin likewise requires authorized recovery if its new build targets
the emulator.

Use JDK 17 or JDK 25 for the Gradle runtime, Android SDK Platform 36, and the checked-in Gradle wrapper (Gradle 9.3.1). From this directory:

```powershell
.\gradlew.bat -PgatewayQaBackendUrl=http://10.0.2.2:8080 :app:testDevDebugUnitTest :app:testQaDebugUnitTest :app:testProdDebugUnitTest
.\gradlew.bat -PgatewayQaBackendUrl=http://10.0.2.2:8080 :app:lintDevDebug :app:lintQaDebug :app:lintProdDebug
.\gradlew.bat -PgatewayQaBackendUrl=http://10.0.2.2:8080 :app:assembleDevDebug :app:assembleQaDebug :app:assembleProdDebug
```

Debug APKs use the developer debug key and are for development/isolated QA only. No production APK is built or distributed by CI. Production gateway APKs reuse the established Player release signing configuration at `../bingo-player/android/key.properties`, including its existing keystore, alias, and credentials. The production Gradle task fails closed if that configuration or keystore is missing. Do not create or substitute a gateway signing key. From the repository root, build and publish through:

```bash
./deployment/mobile/build-production-payment-gateway-apk.sh
```

The release script verifies that the APK certificate matches the Player production release certificate, uploads it to the production download directory, and confirms the public HTTPS download checksum. Never print or copy signing credentials into logs or source control.

The `Bingo Payment Gateway Android CI` workflow runs flavor debug unit tests and lint, builds debug variants, and runs QA startup, Keystore, and Room instrumentation tests on an API 36 emulator. It does not upload APKs. OSV scans the gateway dependency tree. GitHub Actions test reports are retained for 14 days and are not an APK distribution channel.

## Company phone installation and enrollment runbook

Use a company-owned, MDM-enrolled phone running Android 8.0/API 26 or later with current security updates. Keep device encryption, screen lock, and the company lost-device wipe policy enabled. Do not use a personal phone or copy player/Admin credentials to the gateway. The app stores its device signing key in Android Keystore; hardware-backed storage is handset-dependent.

1. Confirm that MDM/private app distribution supports this APK’s required `RECEIVE_SMS` permission. Android treats this permission as hard-restricted: an ordinary browser/download sideload may install the APK but still leave SMS reception unavailable. Have the managed installer allowlist the permission and the device policy grant it. Never make this app the default SMS app to work around policy.
2. Install the organization-issued Telebirr SIM in the designated phone and confirm with the authorized account owner that it is the SIM receiving payments for the intended company Telebirr account. Record only the approved device/account assignment in Admin; do not put account secrets or PINs in the app.
3. Obtain the QA APK only through the approved private QA distribution channel. Use QA with an isolated QA backend/account and synthetic events. Production APKs must be distributed privately by the release owner through the approved MDM channel after signature verification. Do not send APKs through public links or public stores.
4. Open the gateway app, confirm the displayed build environment, then enter the exact company device name and single-use, short-lived invitation created by an active Admin. The app enrolls only with the backend pinned to that build. The invitation and pending signing-key reference are encrypted with Android Keystore-backed AES before the request is sent. If connectivity fails after the backend consumes the invitation, retry the same saved enrollment; the backend returns the original device only when the invitation, exact name, and original public key match. Confirm enrollment succeeds and a heartbeat appears in Admin before configuring payments.
5. In Admin, assign provider `TELEBIRR`, the verified receiving account, and the authorized receiving SIM subscription ID. Use explicit single-SIM authorization only after confirming the handset has one SIM and the device configuration supports it. Never authorize single-SIM mode on multi-SIM hardware.
6. Confirm the exact SMS originating sender identifier from sanitized, provider-approved evidence for the company’s Telebirr service. Configure it through Admin’s provider settings. Do not infer it from an unsanitized personal SMS, and do not treat the sender identifier as proof that a message is authentic.
7. Validate parser compatibility with synthetic fixtures derived from a provider-approved sanitized template. Check a legitimate incoming-payment format, malformed amount/reference, outgoing transfer, fee/VAT/balance text, OTP, reversal, and unexpected sender. Do not paste a complete real SMS or personal identifiers into tickets, CI, logs, or documentation.
8. Verify the phone has `RECEIVE_SMS` granted, the app shows the Admin-assigned account/SIM configuration, and the Admin heartbeat becomes online. Use only a controlled synthetic QA event for upload checks; do not transfer actual money without a separately authorized controlled test procedure.
9. In isolated QA, test a synthetic event upload and confirm the Admin event record is marked unverified. Disable internet, queue a synthetic event, restore internet, and confirm retry/upload. Restart the phone and confirm heartbeat/work scheduling resumes and persisted events retry. Confirm a multi-SIM event with missing or mismatched subscription metadata becomes review-required and is not uploaded as an assigned payment.
10. Connect the phone to reliable power and managed Wi-Fi or mobile data. Apply the organization’s approved battery/background policy. WorkManager scheduling is persistent but deferrable; Doze, battery saver, data saver, OEM autostart controls, and network policy can delay work. Routine operation is designed not to require an active screen, but this must be verified on each approved physical handset/firmware. A force-stop blocks broadcasts and scheduled work until the user launches the app again; do not claim recovery from force-stop or guaranteed delivery after shutdown. Android cannot guarantee replay of an SMS broadcast missed while permission was absent or the phone was off.

## Operations and incident handling

- **Updates:** build and test the intended flavor, verify the company release signature and checksum, and distribute through private MDM. Preserve the production application ID and signing key. Check heartbeat, permission state, and queue size after upgrade. If rollout causes failures, use MDM to install the prior compatible APK signed with the same key; do not clear app data or uninstall while events are queued.
- **Credential renewal:** have an authorized Admin initiate device credential rotation from the device-management workflow. The app signs rotation with the current Android Keystore key and retains retry state if connectivity fails. Confirm the new key ID/heartbeat in Admin before removing the prior key’s recovery window. Never export or manually copy the private key.
- **Suspension/revocation:** suspend a device to stop normal gateway use while preserving its identity for investigation. Revoke when compromise, retirement, or credential exposure is suspected. Verify the server reports the expected state; remove or wipe the app through MDM after preserving authorized evidence.
- **Phone replacement, loss, or theft:** promptly suspend/revoke the old device in Admin and issue a new invitation for the replacement phone. Use MDM lock/wipe procedures. Do not attempt to clone the old app data or signing key. Investigate queued/missed events through the approved provider statement and reconciliation process.
- **SIM replacement or account reassignment:** stop ingestion, confirm the new SIM and receiving account with the account owner, update Admin assignment and sender settings, and verify a new heartbeat/version. Review queued events against their original assignment; never silently attach old events to the new account.
- **Internet or backend outage:** leave the app installed and powered; monitor heartbeat age and queue growth. After recovery, verify event IDs are durably acknowledged and queue counts fall. If events remain, use the app’s safe retry and reconcile provider records. SMS evidence alone does not establish settlement or wallet credit.
- **Reboot:** verify network, SIM, SMS permission, and a fresh heartbeat after boot. Check event queue and last sync. Android/MDM may defer work until first unlock or until connectivity/power policy permits it.
- **Missed event:** do not fabricate an SMS or edit local/database evidence. Search authorized provider records, open a reconciliation exception, and follow the existing financial verification and approval controls. Do not create a wallet credit to clear a gateway discrepancy.

All functional QA uses synthetic messages and isolated QA accounts. Automatic production financial approval must remain disabled; gateway events are untrusted support evidence and do not authorize wallet credit. Physical-device acceptance, including SMS permission grant behavior and vendor-specific background restrictions, has not been performed by this repository build and must be recorded by the release owner before rollout.

## Provisioning and backend contract

An active Admin creates a ten-minute, single-use enrollment invitation for an active Telebirr receiving account through `POST /api/v1/admin/payment-gateway/enrollments`, including either an authorized SIM subscription ID or explicit single-SIM authorization. The invitation token is returned once and must be transferred only through the approved company provisioning channel. The app creates a P-256 signing key in Android Keystore and enrolls with `POST /api/v1/payment-gateway/enrollments`; the private key never leaves the phone. The server binds the resulting device to the account and versioned SIM assignment in the invitation. Admins can change that assignment through `POST /api/v1/admin/payment-gateway/devices/{deviceId}/assignment`; prior versions remain available for validating already-queued events. Do not paste player/Admin credentials or use a manually shared bearer secret. Configure TLS on remote servers with a publicly trusted or organization-managed certificate; remote cleartext HTTP and redirects are disabled. Only dev/QA debug variants configured for the emulator permit local HTTP.

An enrollment retry is idempotent only after the invitation was consumed and only when its original device is still active and the submitted exact display name, P-256 public key, and invitation all match. Recovery returns the current server assignment and never creates a second device. The client keeps the invitation encrypted until the server response and local device configuration are committed together; it removes the pending request and key reference atomically with the enrolled configuration. An unused invitation still expires after ten minutes. If the device key is lost or the invitation was consumed by a different key, stop retrying and have an Admin inspect/revoke any orphan device before resetting the local pending enrollment and issuing a new invitation. Do not clear application data to recover enrollment; queued payment events are preserved separately.

Device API calls use `X-Gateway-Device-Id`, `X-Gateway-Key-Id`, `X-Gateway-Timestamp`, `X-Gateway-Nonce`, and `X-Gateway-Signature` headers. The signature is ECDSA/SHA-256 over the method, encoded path, timestamp, nonce, key ID, and SHA-256 digest of the exact JSON request body. The backend enforces a five-minute clock window, single-use nonces, a 64 KiB request-body cap, batches of at most 50 events, and per-device/enrollment-attempt rate limits. Rotation is signed by the active key; the preceding key is accepted for a short five-minute recovery window so the client can safely retry if the rotation response is lost. Admins can list, suspend, reactivate, or revoke devices at `/api/v1/admin/payment-gateway/devices`. Health (`ONLINE`/`OFFLINE`) is derived separately from authorization status.

The private key is Android-Keystore-bound, but hardware-backed storage and hardware attestation are not guaranteed on every compatible handset. Company MDM custody, OS integrity, Play Integrity/attestation, enrollment-token distribution, and physical-device validation remain deployment controls and risks. Revoke the device in the backend and remove/wipe it through MDM when retired or compromised.

Configure provider-approved sender IDs through Admin’s provider settings. The exact sender allowlist is a local filtering aid, not proof of authenticity; changes to the provider's sender format require review and sanitized fixture tests before rollout. The enrollment credential is never prefilled into the screen after save. Clearing local credentials preserves queued events but does not revoke the server-side credential.

The implemented backend client contract is:

* `POST /api/v1/admin/payment-gateway/enrollments` — Admin-only invitation creation; `GET /api/v1/admin/payment-gateway/devices`; Admin-only `POST .../{deviceId}/assignment` and `POST .../{deviceId}/suspend|activate|revoke`.
* `POST /api/v1/payment-gateway/enrollments` — one-time invitation token, device name, version and P-256 public key; response includes assignment version and authorized receiving SIM mode.
* `POST /api/v1/payment-gateway/devices/{deviceId}/events` accepts one event; `POST .../events:batch` accepts up to 50. Each event includes assignment version and the Android-provided subscription ID when available. The backend validates them against immutable, time-bounded assignment history and derives provider/account scope server-side. A batch returns per-item `ACCEPTED`, `DUPLICATE`, `REJECTED`, or `CONFLICT` results, and `durablyAcceptedEventIds` only after each corresponding inbox transaction commits. Exact event-ID retries are idempotent. The backend fixes the source to `TELEBIRR_SMS_UNTRUSTED` and verification to `UNVERIFIED`.
* `POST /api/v1/payment-gateway/devices/{deviceId}/heartbeat` — app version, queue size, connectivity, SMS permission, last sync; response returns the current Admin-assigned receiving account/SIM version. Server time is authoritative for heartbeat age.
* `POST /api/v1/payment-gateway/devices/{deviceId}/credential:rotate` — current-key-signed P-256 key replacement.

For batch responses, `results` contains one item per request entry: `eventId`, `status`, and nullable `errorCode`. Item outcomes are `ACCEPTED`, `DUPLICATE`, `REJECTED`, `CONFLICT`, or `RETRY`; retryable storage failures are explicit and never acknowledged as durable. Stable item error codes include `INVALID_EVENT`, `GATEWAY_EVENT_IDENTIFIER_CONFLICT`, and `GATEWAY_TRANSACTION_REFERENCE_DUPLICATE`; authentication, replay, request-size, and rate-limit failures use the existing API error response. An identical event-ID retry is `DUPLICATE` and remains in `durablyAcceptedEventIds`, so the Android queue may safely remove it.

Accepted events and a matching-outbox row are committed in the same transaction. A matcher runs after either a deposit claim or a payment event commits, and a recovery job retries unfinished work after restart. Candidate selection requires exact normalized reference, account, amount, currency, payer-phone fingerprint, incoming direction, and eligible timestamps. Conflicting claims, reversals, or missing/mismatched data are routed to review. A match remains an unverified candidate: it does not write verification attempts, approve deposits, or credit wallets. Raw payer phone numbers are not stored; the server stores expiring HMAC fingerprints.

Backend Micrometer metrics include `bingo.payment_gateway.events.accepted`, `.duplicate`, `.rejected`, `.conflicting`, `.parsing.failures`, `.retryable.failures`, `bingo.payment_gateway.ingestion.latency`, and `bingo.payment_gateway.processing.backlog`.

```mermaid
sequenceDiagram
    actor Admin
    participant API as Spring Boot API
    participant DB as MySQL
    participant App as Managed gateway app
    participant KS as Android Keystore
    Admin->>API: Create account-scoped enrollment invitation
    API->>DB: Store token hash, expiry and Admin actor
    API-->>Admin: One-time token
    App->>KS: Generate P-256 signing key
    App->>API: Enroll with token and public key over HTTPS
    API->>DB: Lock and consume invitation; bind device/account/key
    API-->>App: Device ID and public-key fingerprint
    App->>KS: Sign method/path/time/nonce/key ID/body digest
    App->>API: Signed heartbeat or payment-event batch
    API->>DB: Verify active device; consume nonce; commit event
    API-->>App: Durable accepted event IDs
```

These server endpoints are implemented in the current Spring Boot checkout, including forward-only migrations through V120, but the MySQL-backed integration suite has not been verified against the isolated MySQL 8 test database in this environment. Device lifecycle changes are recorded in an append-only, database-protected audit table. The backend creates exact-match candidates and stores durable matching work in an outbox; this is evidence association only, never payment verification or financial action. The app shows enrollment only after the server returns a valid device/key ID response; saving local configuration alone is not treated as registration. Do not enable live use until the isolated migration/integration tests, Admin operations, company MDM rollout, and physical-device tests pass. Staff exception review is limited to listing masked open cases; resolution UI, independent payment verification, and financial actions remain unimplemented.

The client sends a payer phone number only when a configured parser extracts it from a recognized payment message; the structured payload is encrypted at rest on-device and transmitted only over the authenticated, signed HTTPS API. The backend normalizes it and stores only an expiring HMAC fingerprint. The player deposit request likewise accepts an optional payer phone and stores only its server-keyed fingerprint. Full SMS text, sender address, and unrelated personal messages are not retained or transmitted. Fingerprint key management and the configured retention period must be approved and operationally managed before production use.

## SMS and privacy behavior

The only SMS permission declared is `RECEIVE_SMS`; there is no `READ_SMS`, default-SMS role, notification access, contacts, phone-state, or player-app SMS permission. Android delivers message segments from a multipart message through `Telephony.Sms.Intents.getMessagesFromIntent`; the receiver joins only the segments in that delivery. The Telebirr parser recognizes the supplied incoming-payment templates, with or without a numeric merchant identifier after the sender phone, and extracts amount, sender phone, transaction reference and timestamp. It does not retain the merchant identifier, recipient name, sender name, balance, receipt URL, or original SMS body, and never opens receipt links. Outgoing transfers, OTPs, balance notifications and unrelated messages are ignored. Tests use synthetic names, numbers, references and dates; validate the parser against a provider-approved sanitized fixture before live rollout. Provider sender IDs are configured by an administrator and used only as a local filter, not as proof of authenticity. `RECEIVE_SMS` is hard-restricted: the installer must allowlist it, and the device policy must grant it before the app can hold the permission. Google Play distribution is subject to its SMS permissions policy; do not make this app the default SMS handler as a workaround.

The backend enrollment response supplies the administrator-assigned Telebirr account and SIM assignment; the app displays it read-only and refreshes it only from an authenticated heartbeat. SMS subscription IDs are taken only from the optional `subscription` extra on Android's SMS-received broadcast, when present. Since Android may omit this extra, a device must have a matching Admin-assigned subscription ID or explicit single-SIM authorization. Otherwise the event is encrypted locally as `REVIEW_REQUIRED` and is not uploaded. Admin reassignment increments an immutable version; queued events retain the version and observed subscription ID and are accepted only if their SMS-received time falls within that assignment's validity window. Old queued payloads without an assignment version are quarantined, never silently attached to the latest account. Do not authorize single-SIM mode on multi-SIM hardware. Review-required events must be reconciled through the authorized operational process.

For matching messages, only a canonical structured payload is encrypted with AES-GCM and stored in private Room storage. The raw SMS body, sender address and unrelated messages are not persisted or logged. An Android Keystore HMAC generates a stable local deduplication fingerprint from provider, normalized transaction reference, and amount; the event UUID is generated once and reused for all retries. Delivered event history is removed locally after 30 days; queued events are not expired. Removing/reinstalling the app or clearing app data removes the queue and the local fingerprint key, so operators must drain the queue before replacement and rely on backend-side event/reference deduplication for already delivered events.

## Android execution limitations and operations

`RECEIVE_SMS` is a hard-restricted Android permission; a normal sideload may not grant it. The installer/enterprise deployment must allowlist it and the user/device policy must grant it. The app requests the runtime permission, but cannot grant or bypass the installer restriction. Confirm permission state on the actual managed handset and carrier SIM.

WorkManager persists eligible uploads and periodic heartbeat work across process death and reboot, with network constraints/backoff controlled by Android. Scheduling is deferrable, not real-time. Doze, battery saver, data saver, OEM autostart policies and vendor battery managers can delay work; MDM must configure the approved device/app battery policy and administrators must monitor last heartbeat and queue age. A force-stop from system Settings prevents the app from receiving broadcasts or running scheduled work until it is explicitly launched again. Android 13+'s notification-shade Task Manager stop action is different; scheduled jobs can still run. A reboot before first unlock, SIM changes, storage pressure, SMS delivery failures, or OS/firmware bugs can also delay or lose receipt. Do not represent this design as guaranteed SMS delivery.

Manual sync/retry resends only locally persisted events. Android does not guarantee replay of missed SMS broadcasts, and this app intentionally has no inbox-reading permission or complete-inbox scan. If permission was absent or the operating system did not deliver a message, the app cannot safely recover it from inbox history; use the authorized Admin/provider-report reconciliation process rather than guessing or granting broader SMS access.

Operational rollout requires physical-device tests with sanitized Telebirr-like fixtures, an approved test SIM/account, offline/online transitions, reboot, Doze, OEM battery settings, force-stop/relaunch and app upgrade. This checkout has not been exercised on a physical company phone. Emulator success alone is insufficient for acceptance.

Relevant platform guidance: [Android 16 SDK setup](https://developer.android.com/about/versions/16/setup-sdk), [SMS and default-handler permissions](https://developer.android.com/guide/topics/permissions/default-handlers), [`RECEIVE_SMS` permission restrictions](https://developer.android.com/reference/android/Manifest.permission), [persistent background work](https://developer.android.com/develop/background-work/background-tasks/persistent), and [Doze and App Standby](https://developer.android.com/training/monitoring-device-state/doze-standby).

## Security boundaries

The app only ingests, stores and forwards untrusted event evidence. The backend must enforce device authorization and role-based access; event ingestion must not expose deposit approval or wallet endpoints to device credentials. Matching must remain separate from independently trusted payment verification, deposit approval and existing ledger/wallet credit flows. Never use SMS parsing, sender identity, device signature, a match, or successful HTTP delivery as financial proof. Device compromise can fabricate SMS-like events; treat them as untrusted and allow staff verification/reconciliation only.
