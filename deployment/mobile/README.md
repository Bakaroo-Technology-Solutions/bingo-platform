# Direct-share mobile packages

Direct-share Player builds use the checked-in `production.json` production
configuration. The canonical [deployment guide](../../deployment-guide.md)
defines the production API URL, REST/WebSocket paths, and the branch-specific
test/production URLs used by publishing workflows.

## Local backend installations

Start the local backend, then install to attached Android devices/emulators or
booted iOS simulators:

```bash
./deployment/deploy-local.sh
# In another terminal:
./localReleaseInstall.sh both local
```

The backend binds to `0.0.0.0` by default for local device access. The installer
detects the Mac's private LAN IPv4 address on each run and builds with
`http://<detected-ip>:8080`; set `LOCAL_API_BASE_URL` only to override it.
Keep the Mac and phones on a trusted LAN, allow local network access when
prompted, and allow inbound backend traffic through macOS Firewall. The
installer checks backend health before building; that check does not guarantee
that a phone can reach the Mac if the Wi-Fi blocks device-to-device traffic.
For VS Code simulator debugging, use the `Bingo Player — Android emulator`
launch profile (`10.0.2.2`) or `Bingo Player — iOS simulator` profile
(`127.0.0.1`). These simulator-specific addresses should not be used for
physical phones.

Android installs target every authorized connected emulator and physical
device. The local Android app uses the separate package ID
`com.bakaroo.bingo_app.local`, so its debug signing key cannot block installation
beside a production-signed app. Physical iPhones must be discoverable by Flutter
and require signing, device trust, and Developer Mode. Local Android and iOS
simulator builds use **debug** mode; physical iOS uses **profile** mode with the local-development
flag so it can launch from the home screen. Hosted `test` and `prod` builds
retain their release mode and configured URLs. The Admin frontend stays on
loopback port 3000, and MySQL stays on host port 3307. To restrict the backend
to this computer, set `LOCAL_BACKEND_BIND_ADDRESS=127.0.0.1` when starting it;
in that case, local installs need an explicit reachable URL or Android ADB
reverse forwarding.

## Android

To start the configured Pixel emulator set (Pixel 6, 7, 8, 8 Pro, 9, and 9 Pro XL):

```bash
bash deployment/mobile/boot-pixel-emulators.sh
```

The script skips AVDs that are already booted and waits for each requested
emulator to finish starting. Set `ANDROID_EMULATOR_BOOT_TIMEOUT_SECONDS` to
change the per-emulator startup timeout. Pixel 5 is intentionally not included.

From the repository root:

```bash
bash deployment/mobile/build-production-apk.sh
```

Output includes the stable `deployment/mobile/artifacts/bingo-player-android.apk`
and a versioned copy named
`bingo-player-android-v<version>+<build-number>.apk`; both have SHA-256 checksum
files alongside them. Upload the versioned copy; the server names the stored
release from the APK's verified manifest version and build number while keeping
the stable public download URL pointed at the current release. Downloads from
that URL use the exact versioned filename. The login screen displays that same
version and build number. It is a universal production release APK
suitable for file sharing, not a Play Store AAB. Recipients permit installation
from the app they use to open the APK. Each successful build increments the
local, Git-ignored `android-production-build-number` file and uses that value as
Android's version code; failed builds do not advance it. CI may reserve a unique
version code with `BINGO_BUILD_NUMBER`. A fresh checkout starts
from the build number in `bingo-player/pubspec.yaml` unless a previous build
report is available, so update the committed build number before building from
a fresh checkout to avoid reusing a production version code. When run locally,
the script only builds; upload that APK from **Admin → Player app → Android APK**.
On a release merge, the
production APK workflow passes the build number and app version from the
verified Android release provenance, so the APK and Play Store AAB share the
same version name and version code. It signs in to the production Admin API and
uploads the verified APK through the same endpoint and storage service used by
the Admin UI. Configure `APK_PUBLISH_ADMIN_EMAIL` and
`APK_PUBLISH_ADMIN_PASSWORD` as secrets in the `prod` GitHub Environment for a
dedicated active admin account used by the release workflow. A successful upload
backs up the previous APK under `/opt/bingo-apk/backups/` before replacing the
file served at <https://bingo.bakaroo.com/download-apk>; the backend calculates
the SHA-256 checksum and displays it with the current release details. On the
first production rollout, apply the updated Nginx
template on the Bingo host with
`sudo bash deployment/aws/setup-web-host.sh` so the public route and large
upload request limit are active. Before replacing the current release, the
backend also parses the binary Android manifest and verifies the Player package,
API 24 minimum, v2 APK signature, and pinned signing certificate from
`android-signing-certificates.json`.

The production script requires the existing Player release keystore and refuses
to generate a replacement. Back up `deployment/mobile/signing/` securely and
keep the same key for future updates. Signing files and build outputs are
ignored by Git. The generic `build-packages.sh` helper remains available for
other local package builds.
The production Player Android application ID is `com.bakaroo.bingo_app`.
Previously installed debug/demo builds may need uninstalling if signing differs.

The Play Store helper (`playstoreBuild.sh`) never generates a signing key. For
the Player, it restores the ignored `bingo-player/android/key.properties` from
the existing `signing/bingo-app.jks` and `signing/bingo-app.json` upload key
pair. If that pair is unavailable, restore the registered Play upload key
instead of creating a replacement.

## iOS

An IPA is not generally installable simply by opening a Telegram attachment.
Direct sharing uses Apple Ad Hoc distribution, with a paid Apple Developer
team, an Apple Distribution identity/private key, and a matching profile that
includes every recipient's device UDID. Install using Apple
Configurator or an appropriate signed OTA distribution setup. TestFlight is
an alternative when enrolling recipients individually is impractical.

Configure the Player Runner target's bundle ID, team, certificate, and Ad Hoc
provisioning profile in Xcode. Use the checked-in Player ExportOptions example
as a starting point, with your Apple team ID and profile name. Export an Ad Hoc
ExportOptions.plist to `signing/bingo-player-ExportOptions.plist`. Then run:

```bash
bash deployment/mobile/build-packages.sh ios
```

The helper writes signed IPAs to `artifacts/`. No installable iOS IPA can be
produced until the signing identity and registered-device profiles are supplied.
Unsigned archives are not substitutes for installable packages.

## iOS encryption export compliance

The current Player dependency inventory is in
[`bingo-player/pubspec.yaml`](../../bingo-player/pubspec.yaml),
[`pubspec.lock`](../../bingo-player/pubspec.lock), and
[`ios/Podfile.lock`](../../bingo-player/ios/Podfile.lock):

- HTTPS uses Dio's native `IOHttpClientAdapter` and Dart `dart:io` `HttpClient`.
  WSS uses `web_socket_channel` and Dart `dart:io` `WebSocket.connect`. On iOS
  these use Dart/Flutter's TLS implementation backed by BoringSSL, not
  `URLSession` or `URLSessionWebSocketTask`.
- `flutter_secure_storage` uses the iOS Keychain through Apple's Security
  framework. This is OS-provided secure storage, not app-implemented AES.
- The transitive Dart `crypto` package provides standard hashes/HMAC (including
  SHA-1 for the WebSocket handshake and UUID v5 support); it is not an
  encryption library. No separate OpenSSL, CryptoKit, PointyCastle, or other
  encryption Pod/package, and no proprietary encryption implementation, was
  found. BoringSSL supports standard TLS cipher suites; whether AES or RSA is
  used on a particular connection depends on TLS negotiation and the server
  certificate, and the app does not directly invoke those primitives.

For the stated Ethiopia-only App Store availability, this inventory is standard
TLS rather than proprietary encryption. Apple's current
[export-compliance documentation matrix](https://developer.apple.com/help/app-store-connect/reference/app-information/export-compliance-documentation-for-encryption)
requires the French encryption declaration for standard encryption outside
Apple's OS only when the app is distributed in France; no such declaration is
needed for Ethiopia-only availability. The Info.plist therefore sets
`ITSAppUsesNonExemptEncryption` to `false`. This means the app has no
non-exempt encryption for this declared distribution; it does **not** mean the
app makes no encrypted connections. Answer any App Store Connect export
questions accurately and revisit this setting if territories or cryptographic
dependencies change.

This Apple App Store Connect assessment is not a legal classification under
the U.S. Export Administration Regulations. The exporter should retain this
inventory and determine whether the mass-market ENC rules in
[BIS section 740.17](https://media.bis.gov/learn-support/encryption-controls/mass-market)
apply. If self-classifying under 740.17(b)(1), check whether an annual
self-classification report is required; Ethiopia-only availability does not by
itself remove any applicable U.S. export-reporting obligations.

## CORS

Native Android/iOS networking is not subject to browser CORS. Do not add `*`,
Telegram URLs, `file://`, or arbitrary `null` origins. Use the exact
environment-specific browser origins in the canonical
[deployment guide](../../deployment-guide.md); allowlists never contain API
paths. JWT and role checks apply to native requests as well as browser
requests.

Production device validation remains separate from local analysis/widget tests.
Do not run financial integration scenarios against the production database
merely to test a package build.

The production Player iOS bundle ID is `com.bakaroo.bingo.bingoApp`. Keep its
Apple profile and Xcode bundle ID aligned.
The local Xcode installation currently requires its licence to be reviewed
and accepted before iOS compilation and native macOS-hosted widget tests work.

## Device compatibility and failed installs

The shared Player Android APK requires **Android 7.0 (API 24) or newer**. It includes
`armeabi-v7a` (32-bit ARM), `arm64-v8a` (64-bit ARM) and `x86_64`. One universal
APK is the default so recipients do not need to choose a CPU variant. Legacy
32-bit Intel Android phones are unsupported. Android 6 and older are unsupported
by the current Flutter runtime; lowering `minSdk` alone cannot add support.
Country does not determine APK compatibility: Android version, CPU, available
storage, signing identity and installer policy do. Low-end devices still need
real-device performance checks; universal ABI support does not guarantee speed.

Each Android build now verifies:

- Application ID and minimum Android version.
- Valid v2 APK signature and the original per-app release certificate, pinned in
  `android-signing-certificates.json` (public fingerprints, not private keys).
- All three supported CPU architectures.
- 16 KB ZIP alignment and ELF segment alignment for native libraries.
- A strictly greater version code than the previous shared APK, when present.

Version `0.1.1+2` follows the previously shared `0.1.0+1`. For the next release,
increase `version:` in both app pubspec files, or supply a unique increasing build
number, for example:

```bash
BINGO_BUILD_NUMBER=3 bash deployment/mobile/build-packages.sh android all
```

Do not delete old artifacts to bypass the version check. Retain release records
when building on another machine. Never regenerate signing keys for an update;
restore the existing private keys securely. Release Gradle builds no longer fall
back to a debug key. Debug builds still use their normal debug configuration.
The helper saves a `.compatibility.json` report next to each shared APK. These
checks inspect the artifact; they do not substitute for device installation tests.

For a failed installation, record the phone model, Android version, exact error,
APK filename, and whether Bingo was already installed. Use the actual APK file
rather than an AAB, partial download, ZIP, or link preview. Verify the provided
SHA-256 checksum after downloading when possible. Allow installation from the
specific trusted file-sharing/file-manager app in Android settings and ensure
there is enough free storage for the package and its extracted app data.

If an older demo/debug app has a different signing certificate, Android will
reject an update. Preserve any needed local data before considering removal;
uninstalling deletes local app data and should not be the first troubleshooting
step. The normal release-to-release path retains the original key and installs
as an update. ADB can identify the exact cause without guessing:

```bash
adb shell getprop ro.build.version.sdk
adb shell getprop ro.product.cpu.abilist
adb install -r deployment/mobile/artifacts/bingo-player-android.apk
```

Common ADB errors: `INSTALL_FAILED_OLDER_SDK` means unsupported Android version;
`INSTALL_FAILED_NO_MATCHING_ABIS` means unsupported CPU/package combination;
`INSTALL_FAILED_UPDATE_INCOMPATIBLE` indicates a conflicting existing signing
identity; `INSTALL_FAILED_VERSION_DOWNGRADE` indicates an older build number;
`INSTALL_FAILED_INSUFFICIENT_STORAGE` means more space is needed. Installer or
organization policy may also prevent sideloading; package changes cannot override
those restrictions.

Before wide distribution, test clean installation, release-to-release update,
launch/login, Amharic text, slow networks, and low-memory behavior on a physical
32-bit ARM Android 7-era device and a modern ARM64 device, including a 16 KB device
if available. No physical phones were connected during this review, so the
reported failures cannot yet be attributed to a particular cause.

The Player iOS app targets iOS 15+. Installable IPA distribution still requires
valid Apple signing and a matching App Store profile. A Telegram IPA is not
universally installable on iPhones. Apple signing and actual iPhone
compatibility remain unverified until that configuration is supplied.

References: [Flutter Android releases](https://docs.flutter.dev/deployment/android),
[Android page-size compatibility](https://developer.android.com/guide/practices/page-sizes),
[Android app signing](https://developer.android.com/studio/publish/app-signing).

## Google Play and Apple store releases

The store workflows publish separately from the direct-share APK/Ad Hoc
workflow above. Mobile app or publishing-tool changes merged to `develop`
upload test-backend builds automatically; changes merged to `release` upload
production-backend candidates after configured `prod` Environment approval. Production
promotion and App Store review submission remain manual. Repository files
cannot verify store account setup, listing metadata, signing profiles,
Environment settings, or legal approval.

The [deployment guide](../../deployment-guide.md) is the source of truth for
GitHub Environment names, required values, generation guidance, and the
configuration snapshot. Configure production Environment reviewers before
relying on a release workflow to pause for approval.

### One-time store and GitHub setup

The publishing workflows use the repository's existing `test` and `prod`
GitHub Environments. Set branch restrictions, store app IDs, build-number
base, and `prod` reviewer protection as documented in the canonical
[deployment guide](../../deployment-guide.md). Do not rely on an example build
number; check both stores before selecting the shared base.

**Google Play**

1. Keep the existing production Play app with package ID
   `com.bakaroo.bingo_app`; create a separate test Play app with package ID
   `test.com.bakaroo.bingo_app`. Each must match its Environment's
   `ANDROID_PACKAGE_NAME`. Package IDs cannot be changed after app creation.
2. Enroll both apps in Play App Signing and register the upload certificate
   for each listing. The existing upload keystore can sign both; do not
   generate a replacement for the production app. Google signs APKs delivered
   to users with each app's app-signing key.
3. Create a service account with the required Play Console permissions.
   Enable the Google Play Android Developer API in its Cloud project, then
   invite the service account email under Play Console **Users and
   permissions**. Grant only the app-level permissions needed to manage
   internal testing releases; the production account also needs release
   management permission.
4. Save service-account JSON as `GOOGLE_PLAY_JSON` in each Environment. Give
   each account access to its app listing; use separately scoped test and
   production accounts where possible:

   ```bash
   gh secret set GOOGLE_PLAY_JSON --repo Bakaroo-Technology-Solutions/bingo-platform --env test < /path/to/google-play-test-service-account.json
   gh secret set GOOGLE_PLAY_JSON --repo Bakaroo-Technology-Solutions/bingo-platform --env prod < /path/to/google-play-prod-service-account.json
   ```

5. In Play Console, create an **Internal testing** track for each app and add
   tester email addresses or configure opt-in links. Complete each app listing, privacy
   policy, Data safety, app access, ads, target audience, content rating, and
   any permission declarations before submitting releases. The app currently
   targets API 36 and supports Android 7.0/API 24 and newer; verify Play's
   target API requirement again before each release.

**Apple**

1. Keep the existing production App ID and App Store Connect app
   `com.bakaroo.bingo.bingoApp`. Register the separate test App ID
   `test.com.bakaroo.bingo.bingoApp` and create a second App Store Connect app
   with that bundle ID. Each must match its Environment's `IOS_BUNDLE_ID`.
2. In App Store Connect **Users and Access → Integrations**, create an API key
   with the App Manager role (or the narrowest role that can upload TestFlight
   builds and submit releases). Download the `.p8` private key once. Store a
   JSON credential bundle as `APPSTORE_DEPLOYER_KEY` in each Environment.
   The test key must access the test app record; the production key must
   access the production record. Use separate API keys where practical:

   ```json
   {
     "key_id": "KEY_ID_FROM_APP_STORE_CONNECT",
     "issuer_id": "ISSUER_ID_FROM_APP_STORE_CONNECT",
     "private_key": "-----BEGIN PRIVATE KEY-----\\n...\\n-----END PRIVATE KEY-----"
   }
   ```

   Save it as a local, ignored file and upload it without printing it:

   ```bash
   gh secret set APPSTORE_DEPLOYER_KEY --repo Bakaroo-Technology-Solutions/bingo-platform --env test < /path/to/appstore-test-key.json
   gh secret set APPSTORE_DEPLOYER_KEY --repo Bakaroo-Technology-Solutions/bingo-platform --env prod < /path/to/appstore-prod-key.json
   ```
3. Use an Apple Distribution certificate for both apps, and create a separate
   App Store provisioning profile for each bundle ID. Export the certificate
   and private key together as a password-protected `.p12`; configure the
   matching profile secret in each Environment. TestFlight does not need
   tester device UDIDs. Verify the Xcode `DEVELOPMENT_TEAM` setting belongs to
   your enrolled Apple Developer team. The project currently sets
   `DEVELOPMENT_TEAM=5YW3888543`; replace it in the Xcode project if that is
   not the team that owns the app record and signing assets.
4. In App Store Connect, create an internal TestFlight group and add users who
   have App Store Connect access. External TestFlight groups require Beta App
   Review before distribution. Complete the App Store listing, privacy
   disclosures, age rating, pricing/availability, support/privacy URLs, review
   contact, demo account, and reviewer instructions before production
   submission.

### Upload signing credentials

Run these commands from the repository root. They pipe file contents directly
to `gh` instead of displaying Base64 credentials. The Android values come from
the existing, ignored `deployment/mobile/signing/bingo-app.jks` and
`bingo-app.json`; do not regenerate or replace the registered Play upload key.
Set signing secrets in both Environments; use separately scoped Play and
App Store Connect API credentials for `test` and `prod` when possible.

```bash
for environment in test prod; do
  base64 -i deployment/mobile/signing/bingo-app.jks | tr -d '\n' | gh secret set BINGO_ANDROID_KEYSTORE_BASE64 --repo Bakaroo-Technology-Solutions/bingo-platform --env "$environment"
  python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))[sys.argv[2]], end="")' deployment/mobile/signing/bingo-app.json storePassword | gh secret set BINGO_ANDROID_KEYSTORE_PASSWORD --repo Bakaroo-Technology-Solutions/bingo-platform --env "$environment"
  python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))[sys.argv[2]], end="")' deployment/mobile/signing/bingo-app.json keyAlias | gh secret set BINGO_ANDROID_KEY_ALIAS --repo Bakaroo-Technology-Solutions/bingo-platform --env "$environment"
  python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))[sys.argv[2]], end="")' deployment/mobile/signing/bingo-app.json keyPassword | gh secret set BINGO_ANDROID_KEY_PASSWORD --repo Bakaroo-Technology-Solutions/bingo-platform --env "$environment"
done
gh secret set GOOGLE_PLAY_JSON --repo Bakaroo-Technology-Solutions/bingo-platform --env test < /path/to/google-play-test-service-account.json
gh secret set GOOGLE_PLAY_JSON --repo Bakaroo-Technology-Solutions/bingo-platform --env prod < /path/to/google-play-prod-service-account.json
```

Upload the iOS signing assets created from Apple Developer/App Store Connect.
The profile must match `IOS_BUNDLE_ID`. Enter the `.p12` password without
echoing it; set the CI keychain password to a random value:

```bash
for environment in test prod; do
  base64 -i /path/to/bingo-distribution-certificate.p12 | tr -d '\n' | gh secret set BINGO_IOS_DISTRIBUTION_CERTIFICATE_BASE64 --repo Bakaroo-Technology-Solutions/bingo-platform --env "$environment"
done
base64 -i /path/to/test-bingo-app-store.mobileprovision | tr -d '\n' | gh secret set BINGO_IOS_PROVISIONING_PROFILE_BASE64 --repo Bakaroo-Technology-Solutions/bingo-platform --env test
base64 -i /path/to/prod-bingo-app-store.mobileprovision | tr -d '\n' | gh secret set BINGO_IOS_PROVISIONING_PROFILE_BASE64 --repo Bakaroo-Technology-Solutions/bingo-platform --env prod
printf 'Distribution certificate password: '
IFS= read -r -s IOS_CERT_P12_PASSWORD
printf '\n'
for environment in test prod; do
  printf '%s' "$IOS_CERT_P12_PASSWORD" | gh secret set BINGO_IOS_DISTRIBUTION_CERTIFICATE_PASSWORD --repo Bakaroo-Technology-Solutions/bingo-platform --env "$environment"
done
unset IOS_CERT_P12_PASSWORD
openssl rand -hex 32 | tr -d '\n' | gh secret set BINGO_IOS_KEYCHAIN_PASSWORD --repo Bakaroo-Technology-Solutions/bingo-platform --env test
openssl rand -hex 32 | tr -d '\n' | gh secret set BINGO_IOS_KEYCHAIN_PASSWORD --repo Bakaroo-Technology-Solutions/bingo-platform --env prod
```

`GOOGLE_PLAY_JSON` and `APPSTORE_DEPLOYER_KEY` are raw JSON values, not
Base64. `APPSTORE_DEPLOYER_KEY` must have `key_id`, `issuer_id`, and
`private_key` fields; keep its local file ignored and pipe it directly to `gh`.
The workflows use the selected `test` or `prod` Environment, so store
credentials are not made available to pull-request jobs:

```bash
gh secret set APPSTORE_DEPLOYER_KEY --repo Bakaroo-Technology-Solutions/bingo-platform --env test < /path/to/appstore-test-key.json
gh secret set APPSTORE_DEPLOYER_KEY --repo Bakaroo-Technology-Solutions/bingo-platform --env prod < /path/to/appstore-prod-key.json
```

### Store workflow map

- `bingo-player-mobile-ci.yml` validates Flutter, runs tests, and builds a release
  bundle without publishing.
- `bingo-player-android-internal-testing.yml` builds/signs an Android App Bundle
  on `develop`/`release` pushes and uploads it to Play internal testing with
  the backend URL selected from the branch.
- The release job in `bingo-player-android-internal-testing.yml` builds and
  uploads the production Android App Bundle, then a dependent job reuses its
  verified version code to build the production APK, verifies the package and
  pinned signing certificate, and uploads it through the same authenticated
  Admin API endpoint used by the Admin UI. The backend validates and publishes
  the versioned APK, backs up the previous release, and updates the stable
  download link. Before publication, the workflow saves the APK files as a
  30-day GitHub Actions artifact named with the workflow run and attempt. If
  server publication fails, download that artifact from the run's **Artifacts**
  section. Keeping both jobs in this active workflow ensures the APK job runs
  after each successful release upload.
- `bingo-player-android-production.yml` promotes the previously tested version
  code without rebuilding.
- `bingo-player-ios-testflight.yml` builds/signs an IPA with the iOS 27 SDK or
  later on the `xcode-27` runner for `develop`/`release` pushes and uploads it
  to TestFlight with the backend URL selected from the branch.
- `bingo-player-ios-app-store.yml` submits a processed build for App Review after
  manual approval.

The canonical [deployment guide](../../deployment-guide.md) lists all mobile
Environment variables/secrets and defines the backend URL selected for each
branch. `APPSTORE_DEPLOYER_KEY` and `GOOGLE_PLAY_JSON` are read from the
selected Environment; GitHub does not expose their contents. There is no API
URL workflow input to override the branch mapping. Both test and production
store builds require HTTPS API URLs; the build flag
`BINGO_TEST_ALLOW_INSECURE_HTTP` is set to `false` for uploads.

The `release` upload waits for `prod` Environment approval once a reviewer is
configured, and uploads production-backend candidates to the production Play
listing and TestFlight app record. `develop` uploads to separate test listings.
Both environments use distinct app IDs, so test and production apps can remain
installed on a tester's device together.

### Production build provenance

1. Merge Player or publishing-tool changes to `develop`. Android internal
   testing and TestFlight uploads start automatically using the test backend
   and `test` Environment.
2. Merge the approved release to `release`. After configured `prod` approval, the same
   workflows upload candidates using the production backend. The workflow
   records the backend URL, application ID, build number, commit, and run ID
   in a provenance artifact after the store upload succeeds.
3. In the corresponding production promotion/submission workflow, provide the
   exact Android version code or iOS app version and build number, plus the
   source workflow run ID (the numeric ID in the source run's URL). The
   workflow verifies the successful `release`-branch upload, matching build
   and app ID, and production API provenance before it can promote or submit
   the build.

Test-backend builds are rejected by the production workflows even if the
production workflow is given a production API URL. For iOS, the verified build
number is explicitly passed to Fastlane App Store submission.

### Release flow and recovery

1. From the successful `release` Android upload, note the version code and
   source workflow run ID. Manually dispatch
   `bingo-player-android-production.yml` from `release`, confirm production,
   and promote that exact candidate. The default rollout is 10%; change it
   only when you intend a different staged rollout.
2. From the successful `release` TestFlight upload, note the app version,
   build number, and source workflow run ID. Manually dispatch
   `bingo-player-ios-app-store.yml` from `release`, confirm production, and
   submit that exact build for App Review. Automatic release after review is
   disabled by default.
5. If an upload failed before store acceptance, fix the workflow and rerun with
   the same release inputs. If a wrong build reached a store, verify store
   state first; do not rebuild blindly. Rotate signing material in the store
   console before changing GitHub secrets.

Before submission, assess whether the app's bingo, wallet, deposits, prizes,
or payouts fall under real-money gaming rules. Apple and Google have strict country-specific licensing, age, geographic
availability, payment, and disclosure requirements. Obtain legal/Product
approval for the target markets; the automation does not establish
store-policy or legal compliance.

Official references: [Apple App Store Connect](https://developer.apple.com/help/app-store-connect/),
[TestFlight overview](https://developer.apple.com/help/app-store-connect/test-a-beta-version/testflight-overview),
[App Store provisioning profiles](https://developer.apple.com/help/account/provisioning-profiles/create-an-app-store-provisioning-profile),
[App Store Connect API](https://developer.apple.com/documentation/appstoreconnectapi/),
[App Review Guidelines](https://developer.apple.com/app-store/review/guidelines/),
[Google Play Developer API setup](https://developers.google.com/android-publisher/getting_started),
[Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756?hl=en),
[Real-Money Gambling, Games, and Contests policy](https://support.google.com/googleplay/android-developer/answer/9877032?hl=en),
[Google Play target API requirements](https://developer.android.com/google/play/requirements/target-sdk),
and [GitHub Environments](https://docs.github.com/en/actions/reference/workflows-and-actions/deployments-and-environments).
