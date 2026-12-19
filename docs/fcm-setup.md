# Sunset Bingo Firebase Cloud Messaging setup

FCM is an optional PUSH provider behind the existing notification delivery worker. In-app history is stored first and remains available if Firebase, Google Play Services, the network, or Android notification permission is unavailable. No Firebase service-account key belongs in source control, the APK, a database, or logs.

## Firebase projects

Create separate Firebase projects for QA/test and production. Register the Android application in each project with the exact package name used by that environment. Enable Firebase Cloud Messaging. The Android app configuration values below are client identifiers; they are not service-account credentials. Use environment-scoped GitHub `test` and `prod` variables so the two builds cannot share a sender/project configuration.

Set these GitHub environment variables for Android internal-testing builds:

| Variable | Firebase Console value |
| --- | --- |
| `FIREBASE_PROJECT_ID` | Project ID |
| `FIREBASE_MESSAGING_SENDER_ID` | Project number |
| `FIREBASE_ANDROID_APP_ID` | Android app ID (`1:...:android:...`) |
| `FIREBASE_ANDROID_API_KEY` | Android app API key |
| `FIREBASE_STORAGE_BUCKET` | Storage bucket, if configured |

The Android workflow generates an ignored `google-services.json` from these values for the build, and passes the matching public options to Flutter. It fails if only part of the configuration is provided. Without these values the app builds with FCM disabled. Do not put a service-account JSON file in these variables.

For local Android development, put the appropriate Firebase Android app config in `bingo-player/android/app/google-services.json` and provide the same four Dart options as `--dart-define` values (`FIREBASE_API_KEY`, `FIREBASE_APP_ID`, `FIREBASE_PROJECT_ID`, `FIREBASE_MESSAGING_SENDER_ID`). The file is gitignored. Development builds without these values use no remote push and continue to support local bingo sounds and alerts.

## Backend credentials and environment

For each backend environment, create a dedicated Firebase service account with only the Firebase Cloud Messaging send permission. Provision its JSON file directly on the corresponding host using the environment's secret-management procedure. A recommended location is `/etc/bingo/fcm/test-service-account.json` or `/etc/bingo/fcm/prod-service-account.json`, owned by `root:bingo` with mode `0640`. Do not transfer it through GitHub Actions artifacts, the application jar, or the database. `GOOGLE_APPLICATION_CREDENTIALS` points to the protected file; the Firebase Admin SDK uses Application Default Credentials.

Configure environment-specific GitHub variables/secrets:

| Setting | Purpose |
| --- | --- |
| `APP_NOTIFICATIONS_FCM_ENABLED=true` | Enables Firebase provider initialization |
| `APP_NOTIFICATIONS_FCM_PROJECT_ID` | Must match that environment's Firebase project |
| `GOOGLE_APPLICATION_CREDENTIALS` | Host path to the provisioned service-account file |
| `APP_NOTIFICATIONS_FCM_TOKEN_ENCRYPTION_KEY` | Secret Base64 encoding of 32 random bytes |
| `APP_NOTIFICATIONS_FCM_TOKEN_FINGERPRINT_KEY` | Distinct secret Base64 key of at least 32 random bytes |
| `APP_NOTIFICATIONS_EXTERNAL_DELIVERY_ENABLED=true` | Enables the existing external-delivery worker |

Generate distinct per-environment keys, for example with `openssl rand -base64 32`, and store the results only in the protected environment secret store. Never reuse test keys in production. Rotating the token encryption key requires a controlled token re-registration or migration; existing ciphertext cannot be decrypted with a replacement key. Keep the fingerprint key stable while token rows exist or re-register tokens after a planned rotation.

All FCM properties default to disabled. Development, automated tests and local MySQL integration tests do not need Firebase credentials. Enabling FCM without a matching project and usable ADC credential intentionally prevents backend startup rather than silently using another environment's project.

## Runtime behavior

- The authenticated device endpoint is `POST /api/v1/me/notifications/devices` with `{ "token": "…", "platform": "ANDROID" }`. Player and active session IDs come from the authenticated principal; clients cannot register a token for another player.
- Token fingerprints use a keyed HMAC and token values use AES-GCM encryption with separate environment keys. The backend only sends to active Android tokens bound to the player's current, unexpired session.
- Logout, expired/replaced sessions and Android permission revocation disassociate device tokens. FCM token refresh registers the new value under the current authenticated session.
- Notification delivery uses the existing durable `notification_deliveries` row, isolated scheduled worker and bounded retry policy. Expiry is translated to an FCM TTL. `UNREGISTERED` and sender-mismatch tokens are deactivated; provider timeouts and transient provider errors retry; opt-outs and missing device tokens are marked skipped.
- Push content comes only from the notification's safe localized push snapshot, never the detailed in-app financial text. Taps enter authenticated app navigation; the REST inbox and protected detail APIs remain authoritative. No public topics are used.
- Android notification channels: Financial updates, Win claims and prizes, Account and security, Game reminders, Support, and Announcements. The existing `bingo_game_alerts` channel is preserved for local live-game sounds and winning alerts.

## Operational checks

Watch notification delivery status/error codes and the existing scheduled-process health data. A `SKIPPED` delivery due to `NO_REGISTERED_DEVICE` is expected for players without permission or a registered token. For repeated `FCM_*` failures, check project separation, service-account permissions, host file access, outbound connectivity and Firebase service health. Re-registering from an authenticated Android client repairs expired tokens. Do not log token values or service-account contents.

Automated tests use no Firebase project and never target a real device. End-to-end delivery requires separately provisioned test Firebase credentials and an enrolled QA Android device; that external integration was not exercised in this environment.
