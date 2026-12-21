# bingo-payment-gateway

Private, company-managed Android application for collecting *candidate* Telebirr payment confirmation SMS events and forwarding them to Sunset Bingo. This is not a player app and has no wallet, deposit-approval, withdrawal, or financial mutation capability. A parsed or backend-acknowledged SMS remains **UNVERIFIED** and must never by itself authorize wallet credit.

## Build

This standalone Android project compiles and targets stable Android 16 (API 36), with minimum Android 8.0 (API 26), Java 17, Kotlin 2.4.0, Gradle 9.3.1, and Android Gradle Plugin 9.1.1. It uses Compose BOM 2026.06.01, Activity Compose 1.13.1, Core KTX 1.18.0, Lifecycle 2.10.0, Room 2.8.5, WorkManager 2.12.0, OkHttp 5.3.0, and coroutines 1.11.0. Android 17 (API 37) is currently preview; newer Compose/Core/Lifecycle/OkHttp artifacts require API 37, so the app intentionally stays on stable API 36-compatible dependencies. AGP 9.1.1 supports Gradle 9.3.1 and SDK Build Tools 36.0.0. Install Android SDK Platform 36, Build Tools 36.0.0, and JDK 17. See the [Android 16 SDK setup](https://developer.android.com/about/versions/16/setup-sdk) and [AGP 9.1 release compatibility notes](https://developer.android.com/build/releases/agp-9-1-0-release-notes).

From this directory, validate with `gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`. On an authorized Android 8.0+ test phone, also run `gradlew.bat :app:connectedDebugAndroidTest`. For a test-only debug install, build with `gradlew.bat :app:assembleDebug`, then install `app\build\outputs\apk\debug\app-debug.apk` through the approved device-management process. Debug signing is not a production release configuration. Production distribution must use the organization’s approved MDM/private channel and company-controlled release signing; Google Play distribution must separately satisfy its SMS permission policy. Do not publish this as a public consumer app.

## Provisioning and backend contract

An active Admin creates a ten-minute, single-use enrollment invitation for an active Telebirr receiving account through `POST /api/v1/admin/payment-gateway/enrollments`. The invitation token is returned once and must be transferred only through the approved company provisioning channel. The app creates a P-256 signing key in Android Keystore and enrolls with `POST /api/v1/payment-gateway/enrollments`; the private key never leaves the phone. The server binds the resulting device to the account in the invitation. Do not paste player/Admin credentials or use a manually shared bearer secret. Configure TLS on the server with a publicly trusted or organization-managed certificate; cleartext HTTP and redirects are disabled.

Device API calls use `X-Gateway-Device-Id`, `X-Gateway-Key-Id`, `X-Gateway-Timestamp`, `X-Gateway-Nonce`, and `X-Gateway-Signature` headers. The signature is ECDSA/SHA-256 over the method, encoded path, timestamp, nonce, key ID, and SHA-256 digest of the exact JSON request body. The backend enforces a five-minute clock window, single-use nonces, a 64 KiB request-body cap, batches of at most 50 events, and per-device/enrollment-attempt rate limits. Rotation is signed by the active key; the preceding key is accepted for a short five-minute recovery window so the client can safely retry if the rotation response is lost. Admins can list, suspend, reactivate, or revoke devices at `/api/v1/admin/payment-gateway/devices`. Health (`ONLINE`/`OFFLINE`) is derived separately from authorization status.

The private key is Android-Keystore-bound, but hardware-backed storage and hardware attestation are not guaranteed on every compatible handset. Company MDM custody, OS integrity, Play Integrity/attestation, enrollment-token distribution, and physical-device validation remain deployment controls and risks. Revoke the device in the backend and remove/wipe it through MDM when retired or compromised.

Provision the parser with provider-approved sender IDs in the registration screen. The exact sender allowlist is a local filtering aid, not proof of authenticity; changes to the provider's sender format require review and sanitized fixture tests before rollout. The credential is never prefilled into the screen after save. Clearing local credentials preserves queued events but does not revoke the server-side credential.

The implemented backend client contract is:

* `POST /api/v1/admin/payment-gateway/enrollments` — Admin-only invitation creation; `GET /api/v1/admin/payment-gateway/devices`; Admin-only `POST .../{deviceId}/suspend|activate|revoke`.
* `POST /api/v1/payment-gateway/enrollments` — one-time invitation token, device name, version and P-256 public key.
* `POST /api/v1/payment-gateway/devices/{deviceId}/events` accepts one event; `POST .../events:batch` accepts up to 50. A batch returns per-item `ACCEPTED`, `DUPLICATE`, `REJECTED`, or `CONFLICT` results, and `durablyAcceptedEventIds` only after each corresponding inbox transaction commits. Exact event-ID retries are idempotent. The backend derives provider/account scope from the enrolled device, and fixes the source to `TELEBIRR_SMS_UNTRUSTED` and verification to `UNVERIFIED`.
* `POST /api/v1/payment-gateway/devices/{deviceId}/heartbeat` — app version, queue size, connectivity, SMS permission, last sync; server time is authoritative for heartbeat age.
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

The only SMS permission declared is `RECEIVE_SMS`; there is no `READ_SMS`, default-SMS role, notification access, contacts, phone-state, or player-app SMS permission. Android delivers message segments from a multipart message through `Telephony.Sms.Intents.getMessagesFromIntent`; the receiver joins only the segments in that delivery. Production provider parsing is currently disabled because no business-verified, sanitized Telebirr templates were available. The app does not persist or forward message bodies; it records only a safe diagnostic that parsing is not configured. Test-only synthetic fixtures exercise the parser interfaces and validation rules, and are not claims about real provider formats. Sender IDs are not trusted as proof. `RECEIVE_SMS` is hard-restricted: the installer must allowlist it, and the device policy must grant it before the app can hold the permission. Google Play distribution is subject to its SMS permissions policy; do not make this app the default SMS handler as a workaround.

For matching messages, only a canonical structured payload is encrypted with AES-GCM and stored in private Room storage. The raw SMS body, sender address and unrelated messages are not persisted or logged. An Android Keystore HMAC generates a stable local deduplication fingerprint from provider, normalized transaction reference, and amount; the event UUID is generated once and reused for all retries. Delivered event history is removed locally after 30 days; queued events are not expired. Removing/reinstalling the app or clearing app data removes the queue and the local fingerprint key, so operators must drain the queue before replacement and rely on backend-side event/reference deduplication for already delivered events.

## Android execution limitations and operations

`RECEIVE_SMS` is a hard-restricted Android permission; a normal sideload may not grant it. The installer/enterprise deployment must allowlist it and the user/device policy must grant it. The app requests the runtime permission, but cannot grant or bypass the installer restriction. Confirm permission state on the actual managed handset and carrier SIM.

WorkManager persists eligible uploads and periodic heartbeat work across process death and reboot, with network constraints/backoff controlled by Android. Scheduling is deferrable, not real-time. Doze, battery saver, data saver, OEM autostart policies and vendor battery managers can delay work; MDM must configure the approved device/app battery policy and administrators must monitor last heartbeat and queue age. A force-stop from system Settings prevents the app from receiving broadcasts or running scheduled work until it is explicitly launched again. Android 13+'s notification-shade Task Manager stop action is different; scheduled jobs can still run. A reboot before first unlock, SIM changes, storage pressure, SMS delivery failures, or OS/firmware bugs can also delay or lose receipt. Do not represent this design as guaranteed SMS delivery.

Operational rollout requires physical-device tests with sanitized Telebirr-like fixtures, an approved test SIM/account, offline/online transitions, reboot, Doze, OEM battery settings, force-stop/relaunch and app upgrade. This checkout has not been exercised on a physical company phone. Emulator success alone is insufficient for acceptance.

Relevant platform guidance: [Android 16 SDK setup](https://developer.android.com/about/versions/16/setup-sdk), [SMS and default-handler permissions](https://developer.android.com/guide/topics/permissions/default-handlers), [`RECEIVE_SMS` permission restrictions](https://developer.android.com/reference/android/Manifest.permission), [persistent background work](https://developer.android.com/develop/background-work/background-tasks/persistent), and [Doze and App Standby](https://developer.android.com/training/monitoring-device-state/doze-standby).

## Security boundaries

The app only ingests, stores and forwards untrusted event evidence. The backend must enforce device authorization and role-based access; event ingestion must not expose deposit approval or wallet endpoints to device credentials. Matching must remain separate from independently trusted payment verification, deposit approval and existing ledger/wallet credit flows. Never use SMS parsing, sender identity, device signature, a match, or successful HTTP delivery as financial proof. Device compromise can fabricate SMS-like events; treat them as untrusted and allow staff verification/reconciliation only.
