# Payment gateway and backend deployment guide

This guide covers local backend/Admin startup, building and enrolling the Android payment gateway, and the separate production release path.

The gateway is a private Android Telebirr SMS evidence collector. It is not a payment processor. Gateway events stay unverified evidence; matching an event to a deposit never approves the deposit or credits a wallet.

## Local setup

### Prerequisites

- Backend/Admin: Java 25+, Maven 3.9+, Node in the range required by `.node-version` (the local deployment script requires Node 22.13 or newer, but below 23), npm 10+, Python 3, and MySQL.
- Gateway Android build: Java 17, Android SDK Platform 36, Build Tools 36.0.0, and the Android SDK command-line tools or Android Studio.
- An Android emulator for local app enrollment. The gateway's local flavor uses the emulator-only host alias `10.0.2.2`.
- The existing local `bingo-backend/.env` with valid database credentials and a local JWT secret. Keep this file private and do not source it as shell code; Spring reads it as properties.

The local deploy script connects to **MySQL `localhost:3307`, schema `bingotest`**. It overrides any datasource URL in `.env`; the schema must already exist. Do not point the backend integration-test runner at this schema.

### Start backend and Admin

From the repository root:

```bash
./deployment/deploy-local.sh
```

The script packages the backend without running database-backed tests, starts the backend with the `dev` profile on port 8080, then starts Admin on port 3000. It stops existing listeners on ports 8080 and 3000 before building. Keep the terminal open; press Ctrl+C there to stop both services.

Confirm the backend is ready:

```bash
curl --fail --silent --show-error http://localhost:8080/actuator/health
```

Expected status is `UP`. Open Admin at <http://localhost:3000> and sign in with an authorized local staff account.

### Build and install the Android gateway

From the repository root, use the installer script:

```bash
./paymentGatewayLocalInstall.sh
```

By default, it runs the local flavor's unit tests and lint, builds `localDebug`, and installs and launches the APK on every booted Android emulator. To target one emulator:

```bash
./paymentGatewayLocalInstall.sh --device emulator-5554
```

To build and install the QA flavor against the hosted test backend:

```bash
./paymentGatewayLocalInstall.sh --environment test
```

You can choose one Android emulator or physical Android device with `--device SERIAL`, for example `./paymentGatewayLocalInstall.sh --environment test --device R5CX156MDTR`. Local flavor only supports emulators because `http://10.0.2.2:8080` routes from an emulator to the backend on the Mac. The test flavor targets `https://api.test.bingo.bakaroo.com` and supports physical Android devices. This script builds and installs Android APKs only. The gateway app is not started by `deploy-local.sh`.

### Enroll and verify the emulator

1. In local Admin, open **Payment Gateways → Devices → Register device**.
2. Select an active Telebirr receiving account that is enabled for gateway assignment. Enter a device name and generate an enrollment invitation. The invitation is single-use and expires after a short period; use it promptly.
3. Open the gateway app, confirm its environment is **Local**, then enter the device name and invitation.
4. Confirm Admin shows the enrolled device and a recent heartbeat.
5. Assign the correct receiving SIM subscription in Admin. Use single-SIM authorization only after confirming the device actually has one SIM. Set the provider sender identifier only from an approved, sanitized Telebirr template.

If enrollment or heartbeat fails, first confirm `curl http://localhost:8080/actuator/health` reports `UP`, the emulator is online, the invitation has not expired, and the emulator is running the `local` flavor. Do not clear app data to work around a credential/environment mismatch; queued events and device credentials are intentionally preserved.

## What can be tested locally

### Safe local checks

- Android parser and API behavior: `:app:testLocalDebugUnitTest`.
- Android static checks: `:app:lintLocalDebug`.
- Android install, enrollment, and heartbeat: use the local emulator steps above.
- Backend migration/startup, Admin screens, device enrollment, and health: use `deployment/deploy-local.sh` and the `bingotest` schema.

The Android app has no synthetic SMS injection control. Its synthetic parser is used by tests, not exposed as an in-app payment event generator. A normal emulator cannot receive the company's real Telebirr SMS. Do not fabricate or edit payment records directly in the database to simulate money movement.

For backend security, signed-device ingestion, nonce replay protection, idempotent event handling, and matching-outbox recovery, the Maven integration suite requires the dedicated isolated `bingo_qa_maven_test` database and restricted `bingo_qa_maven_runner` account. Configure the approved `BINGO_MAVEN_MYSQL_URL`, `BINGO_MAVEN_MYSQL_USERNAME`, and `BINGO_MAVEN_MYSQL_PASSWORD` process variables, then run from the repository root:

```bash
node scripts/ci/run-component-checks.mjs backend
```

The test runner may create or clean objects in that dedicated test schema. Never point it at `bingotest`, `bingo`, QA, or production. The runner accepts MySQL on port 3306 by default, or port 3307 only when `BINGO_MAVEN_ISOLATED_MYSQL_INSTANCE=true` and the isolated test schema/account meet its checks. Without the approved test database, the runner packages the backend and reports that DB-backed tests were skipped.

### Full SMS ingestion testing

Actual SMS capture requires an approved company-managed Android device, managed installation that allowlists and grants Android's restricted `RECEIVE_SMS` permission, the authorized SIM, and a controlled provider-approved test payment/account. An ordinary sideload may install the app without granting SMS reception. Do not make this app the default SMS app to bypass that restriction. Use a private QA build and isolated QA account for an authorized end-to-end transfer; verify that the resulting event is still marked **UNVERIFIED** in Admin.

## Production release path

### Backend

Deploy the backend through the repository's approved production release workflow and AWS deployment process. Do not run the local deploy script against production or apply ad-hoc Flyway repairs. Use production database credentials, reviewed migrations, the normal backup/rollout checks, and confirm backend health after deployment.

### Android gateway

The production gateway flavor is pinned to `https://api.bingo.bakaroo.com`; remote flavors require HTTPS. Its production APK reuses the established Player release signing configuration from `bingo-player/android/key.properties`; the build verifies the certificate fingerprint against the Player release key before upload. Run this from the repository root:

```bash
./deployment/mobile/build-production-payment-gateway-apk.sh
```

This builds and verifies `:app:assembleProdRelease`, saves a versioned APK and SHA-256 under `deployment/mobile/artifacts/payment-gateway/`, uploads it over pinned SSH to `/opt/bakaroo/payment-gateway/`, and verifies that the public HTTPS download serves the same bytes. Set `SERVER` and `SSH_KEY` directly, or put `prod-host=<user@host>` and `ssh-key=<private-key-path>` in `bingo-backend/.env`; a host without a username uses the Lightsail default `ubuntu` account. The script checks `~/.ssh/known_hosts` by default; set `DEPLOY_SSH_KNOWN_HOSTS_FILE` when the host entry is elsewhere. The deployment SSH account must be permitted to use `sudo -n install` for the staging and public APK directory operations. Use `--build-only` to produce the signed APK without uploading it. The public direct-download link is `https://bingo.bakaroo.com/download-payment-gateway-apk`; Nginx serves the APK with an attachment filename and does not require a player or admin login. Run `sudo ./deployment/aws/setup-web-host.sh` on the production web host once to install the Nginx route and create the readable destination directory before the first upload.

```bash
./gradlew :app:assembleProdRelease
```

The production task fails if the authorized keystore or credentials are absent. Do not put signing secrets in the repository, Gradle files, shell history, or build logs. Verify the signature and checksum, then distribute privately through the company MDM channel. Preserve the production application ID and signing key on upgrades.

In production Admin, configure the receiving account, authorized device/SIM assignment, and provider sender identifier; issue a new short-lived enrollment invitation and enroll the managed device. Confirm heartbeat, permission state, queue behavior, and event visibility before operational use. Gateway evidence remains unverified and cannot approve deposits or credit wallets.

## Operational limits

- Android WorkManager retries and heartbeats are persistent but deferrable; Doze, battery settings, network policy, force-stop, reboot state, and OEM behavior can delay them.
- Android does not guarantee delivery of SMS broadcasts while the device is off or permission is unavailable. The gateway does not read the SMS inbox to recover missed messages.
- Never uninstall or clear gateway app data while events are queued. Drain/reconcile the queue and follow the device recovery process first.
- A matched SMS event is evidence only. Use the existing independent payment verification and deposit approval process for all financial actions.
