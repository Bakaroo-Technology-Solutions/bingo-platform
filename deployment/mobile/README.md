# Direct-share mobile packages

The Player app builds against `https://api.bingo.bakaroo.com` using the checked-in
`production.json`. The URL is an origin: existing REST endpoints include
`/api/v1`, and player WebSockets use `/ws` with WSS. No HTTP exceptions are
needed on Android or iOS.

## Android

From the repository root:

```bash
bash deployment/mobile/build-packages.sh android
```

Output is `artifacts/bingo-player-android.apk`, with a SHA-256 checksum file.
It is a universal release APK suitable for file sharing, not a Play Store AAB.
Recipients permit installation from the app they use to open the APK.

The helper creates or reuses the Player release keystore if no
`android/key.properties` exists. Back up `signing/` securely and keep the same
key for future updates. Signing files and build outputs are ignored by Git.
The Player Android application ID is `com.bakaroo.bingo_app`. Previously
installed debug/demo builds may need uninstalling if signing differs.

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

## CORS

Native Android/iOS networking is not subject to browser CORS. Do not add `*`,
Telegram URLs, `file://`, or arbitrary `null` origins. Browser REST/WebSocket
allowlists use exact HTTPS origins such as `https://admin.bingo.bakaroo.com`
and `https://bingo.bakaroo.com`; they never contain API paths. JWT and role
checks apply to native requests as well as browser requests.

Production device validation remains separate from local analysis/widget tests.
Do not run financial integration scenarios against the production database
merely to test a package build.

The checked-in Player iOS bundle ID is `com.bakaroo.bingo.bingoApp`. Keep its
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

The [deployment configuration inventory](../../deploymentVariables.txt) is
the source of truth for all GitHub Environment variable/secret names, required
values, generation guidance, and known missing settings. The `prod`
Environment currently has no reviewer/protection rules configured, so it will
not pause for approval until those rules are added in GitHub Settings.

### One-time store and GitHub setup

The publishing workflows use the repository's existing `test` and `prod`
GitHub Environments. Configure their deployment branch restrictions as
`develop` and `release`, respectively. Require an independent reviewer and
prevent self-review for `prod`; do not require approval for `test` if test
uploads should run automatically. The `release` candidate workflow waits for
`prod` approval, but does not publish to the Android production track or submit
the iOS build for App Store review.

Set these variables in **both** Environments:

| Variable | Value |
|---|---|
| `ANDROID_PACKAGE_NAME` | `com.bakaroo.bingo_app` |
| `IOS_BUNDLE_ID` | `com.bakaroo.bingo.bingoApp` |
| `MOBILE_BUILD_NUMBER_BASE` | The highest version code/build number already uploaded to either store; use at least `24` if no builds have been uploaded |

`IOS_BUNDLE_ID` and `MOBILE_BUILD_NUMBER_BASE` were missing by name in both
Environment variable listings when checked. Add them before the next store
upload. `ANDROID_PACKAGE_NAME` is present by name; verify its value. Do not
assume the example build base is current; check the build histories in both
stores and set one consistent base in `test` and `prod`.

Build numbers are generated as `MOBILE_BUILD_NUMBER_BASE + GitHub run number`.
Use the same base in both Environments so each app's sequence remains
increasing across `develop` and `release`. The resulting Android version code
must not exceed Play's 2,100,000,000 limit. If the `pubspec.yaml` build
suffix is increased above the base, raise the base in both Environments too.

Set the environment variables from the repository root (choose a base at least
as high as the latest Android version code and iOS build number in the store):

```bash
for environment in test prod; do
  gh variable set ANDROID_PACKAGE_NAME --repo Bakaroo-Technology-Solutions/bingo-platform --env "$environment" --body com.bakaroo.bingo_app
  gh variable set IOS_BUNDLE_ID --repo Bakaroo-Technology-Solutions/bingo-platform --env "$environment" --body com.bakaroo.bingo.bingoApp
  gh variable set MOBILE_BUILD_NUMBER_BASE --repo Bakaroo-Technology-Solutions/bingo-platform --env "$environment" --body 100
done
```

Replace `100` with the actual current maximum; do not copy this example value
without checking both store records.

**Google Play**

1. Enroll in a Google Play developer account and create the Play Console app
   with package name `com.bakaroo.bingo_app`. It must match the app's Android
   `applicationId`; package name cannot be changed after the app is created.
2. Enroll the app in Play App Signing. Keep the existing upload keystore; its
   certificate must match the upload key registered for this app. Google signs
   the APKs delivered to users with the app-signing key.
3. Create a service account with the required Play Console permissions.
   Enable the Google Play Android Developer API in its Cloud project, then
   invite the service account email under Play Console **Users and
   permissions**. Grant only the app-level permissions needed to manage
   internal testing releases; the production account also needs release
   management permission.
4. Save the service-account JSON as the `GOOGLE_PLAY_JSON` secret in both the
   `test` and `prod` Environments. Use a test-only service account for `test`
   and a separately scoped account for `prod` when possible:

   ```bash
   gh secret set GOOGLE_PLAY_JSON --repo Bakaroo-Technology-Solutions/bingo-platform --env test < /path/to/google-play-test-service-account.json
   gh secret set GOOGLE_PLAY_JSON --repo Bakaroo-Technology-Solutions/bingo-platform --env prod < /path/to/google-play-prod-service-account.json
   ```

5. In Play Console, create the **Internal testing** track and add tester email
   addresses or configure the opt-in link. Complete the app listing, privacy
   policy, Data safety, app access, ads, target audience, content rating, and
   any permission declarations before submitting releases. The app currently
   targets API 36 and supports Android 7.0/API 24 and newer; verify Play's
   target API requirement again before each release.

**Apple**

1. Enroll in the Apple Developer Program. Register an explicit App ID for
   `com.bakaroo.bingo.bingoApp`, then create the App Store Connect app using
   that exact bundle ID. The current workflow uses one app record for both
   test and production builds.
2. In App Store Connect **Users and Access → Integrations**, create an API key
   with the App Manager role (or the narrowest role that can upload TestFlight
   builds and submit releases). Download the `.p8` private key once. Store a
   JSON credential bundle as `APPSTORE_DEPLOYER_KEY` in both Environments,
   using separate API keys if you want to limit test credentials:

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
3. In the Apple Developer portal, create an Apple Distribution certificate and
   an App Store provisioning profile for the bundle ID. Export the certificate
   and private key together as a password-protected `.p12`; TestFlight does not
   need tester device UDIDs. Verify the Xcode `DEVELOPMENT_TEAM` setting
   belongs to your enrolled Apple Developer team. The project currently sets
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
  base64 -i /path/to/bingo-app-store.mobileprovision | tr -d '\n' | gh secret set BINGO_IOS_PROVISIONING_PROFILE_BASE64 --repo Bakaroo-Technology-Solutions/bingo-platform --env "$environment"
done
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
- `bingo-player-android-production.yml` promotes the previously tested version
  code without rebuilding.
- `bingo-player-ios-testflight.yml` builds/signs an IPA on `develop`/`release`
  pushes and uploads it to TestFlight with the backend URL selected from the
  branch.
- `bingo-player-ios-app-store.yml` submits a processed build for App Review after
  manual approval.

Environment variables (set the same values in `test` and `prod`):

- `ANDROID_PACKAGE_NAME`
- `IOS_BUNDLE_ID`
- `MOBILE_BUILD_NUMBER_BASE`

Environment secrets (set the appropriate credentials in both `test` and `prod`):

- `BINGO_ANDROID_KEYSTORE_BASE64`
- `BINGO_ANDROID_KEYSTORE_PASSWORD`
- `BINGO_ANDROID_KEY_ALIAS`
- `BINGO_ANDROID_KEY_PASSWORD`
- `GOOGLE_PLAY_JSON`
- `APPSTORE_DEPLOYER_KEY`
- `BINGO_IOS_DISTRIBUTION_CERTIFICATE_BASE64`
- `BINGO_IOS_DISTRIBUTION_CERTIFICATE_PASSWORD`
- `BINGO_IOS_PROVISIONING_PROFILE_BASE64`
- `BINGO_IOS_KEYCHAIN_PASSWORD`

`APPSTORE_DEPLOYER_KEY` and `GOOGLE_PLAY_JSON` are read from the selected
Environment; GitHub does not expose their contents. The branch determines the
API URL: `develop` uses `http://api.test.bingo.bakaroo.com`, while `release`
uses `https://api.bingo.bakaroo.com`. There is no API URL workflow input to
override this mapping. The test HTTP exception is enabled only on `develop`
builds.

The `release` upload waits for `prod` Environment approval once a reviewer is
configured, and uploads
production-backend candidates to the same Play internal track and TestFlight
app record used by `develop`. A test build can replace the production app on a
tester device because both lanes use the same app IDs.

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
