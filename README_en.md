<p align="center">
  <img src="docs/app-icon.png" width="104" alt="chunithmd">
</p>

<h1 align="center">chunithmd</h1>

<p align="center">
  <strong>Your pocket scorebook for CHUNITHM.</strong><br>
  Scan a result, check your Best 50, and pick your next chart.
</p>

<p align="center">
  <b>English</b> · <a href="README.md">简体中文</a>
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/LICENSE-GPLNC--1.0-blue?style=flat-square" alt="License: GPLNC-1.0"></a>
  <a href="https://github.com/rhythmeta/chunithmd/actions/workflows/build-ipa.yml"><img src="https://github.com/rhythmeta/chunithmd/actions/workflows/build-ipa.yml/badge.svg?branch=main" alt="iOS build status"></a>
  <a href="https://github.com/rhythmeta/chunithmd/actions/workflows/build-apk.yml"><img src="https://github.com/rhythmeta/chunithmd/actions/workflows/build-apk.yml/badge.svg?branch=main" alt="Android build status"></a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/iOS-26.0%2B-000000?style=flat-square&logo=apple&logoColor=white" alt="iOS 26.0+">
  <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 10+">
  <img src="https://img.shields.io/badge/SwiftUI-000000?style=flat-square&logo=swift&logoColor=white" alt="SwiftUI">
  <img src="https://img.shields.io/badge/Kotlin%20Multiplatform-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin Multiplatform">
  <img src="https://img.shields.io/badge/Jetpack%20Compose-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose">
</p>

---

chunithmd is a Rhythmeta companion app for **CHUNITHM** players on iOS and Android. Look up charts while you wait, scan your results after a credit, and review your play history at home. Profiles and scores stay on your device. Sign in to Rhythmeta for optional manual cloud backups.

## ✨ Highlights

### 📊 Best 50 and Rating targets

- See how each chart contributes to your Rating across **B30 (older songs)** and **N20 (new songs)**. Export your Best 50 as an image to track your progress.
- Browse recommendations for new and older songs separately. Compare your current scores with the suggested targets to decide what to practice next.
- Compare chart constants within a level, export the table as an image, or check which songs you still need for a plate.

### 📷 Song lookup and score scanning

- Hold your phone **upright** at the song selection screen to identify a song and check chart constants and personal bests.
- Turn your phone **sideways** to scan a result screen, or pick a screenshot from your photo library. Check the song, difficulty, score, and FC / AJ / AJC status. The play enters your history only when you save it.
- You can also enter scores by hand. Open the song details to compare your past attempts on a chart.

### 🎵 Catalog and collections

- Search by title, community alias, or ID. Filter results, switch between list and grid views, or let the random picker choose a song.
- Favorite a song or collect individual charts in a practice list. Friends can import your collection from a link or a `CHMD1` code.
- Keep separate profiles for Japan, International, and China. The interface supports Simplified Chinese, Traditional Chinese, English, and Japanese.

## 📥 Download and install

| Platform | Minimum version | Download |
| --- | --- | --- |
| Android | Android 10 (API 29) | [Build chunithmd APK](https://github.com/rhythmeta/chunithmd/actions/workflows/build-apk.yml) |
| iOS | iOS 26.0 | [Build chunithmd IPA](https://github.com/rhythmeta/chunithmd/actions/workflows/build-ipa.yml) |

Open the latest successful run of the workflow for your platform. Download and extract the archive under **Artifacts** at the bottom of the page. See the [changelog](CHANGELOG.md) for release notes.

- **Android** · For most recent phones, choose `chunithmd-apk-arm64-v8a-…` and install the extracted APK. Builds for `armeabi-v7a`, `x86_64`, and `x86` are also available.
- **iOS** · Download `chunithmd-ipa-unsigned-…` and sign the IPA before installing it. You can also run the app from source in Xcode.

## 🚀 First steps

1. Follow the setup guide to download the catalog and jackets. You can then search songs and view scores offline.
2. Check your active profile and server in Settings. Chart availability and constants can vary by region.
3. Import existing scores, scan a result, or record your first play by hand. Check the destination profile before importing.
4. Open Best 50 to review your Rating, then add recommended charts to a practice collection.

## 🔄 Score imports and cloud backups

| Source | How to import and what to expect |
| --- | --- |
| Diving Fish | Authorize access in your browser to import personal bests. Higher local scores and existing play records are preserved. |
| LXNS | Sign in to LXNS, authorize access, and paste the authorization code into the app to import scores into the active profile. |
| Otogame | Switch to a Japan profile and sign in to import the latest four pages of play history. |
| Import from NET (Android, CN) | Start the temporary local VPN, copy the link and open it in WeChat File Transfer. After authorization, personal bests import automatically. Switch back to chunithmd manually if WeChat does not reopen it. |

Sign in to Rhythmeta to create a backup manually. The service keeps the three most recent backups. Anyone with a download link can read the backup, so keep the link private.

> **Check the backup date before restoring.** A restore replaces all local chunithmd profiles, scores, favorites, collections, and settings, including data outside the active profile.

## ❓ FAQ

<details>
<summary><b>Why does the scanner need another download after catalog setup?</b></summary>

The catalog stores song information. The scanner needs separate models to read the screen. To keep the app small, it downloads and verifies these models on first use. Recognition then works offline on your device. Scan images stay on the device.

</details>

<details>
<summary><b>Why do Diving Fish records show today's date and omit some statuses?</b></summary>

Diving Fish does not provide the original play time, Clear lamp, or Full Chain status. The app uses the import time for these records.

</details>

## 🛠 Technology and development

<details>
<summary><b>Show build instructions, repository layout, tests, and asset generation</b></summary>

Android uses Jetpack Compose and Miuix. iOS uses SwiftUI. Both clients share catalog, score, and Rating logic through Kotlin Multiplatform.

### Build from source

```sh
git clone https://github.com/rhythmeta/chunithmd.git
cd chunithmd
```

Both platforms use the Git commit count as the default build number, so a full Git history is recommended. To override it, set `CHUNITHMD_BUILD_NUMBER` to a positive integer.

#### Android

Install JDK 21, the Android SDK, and an Android Studio version compatible with the repository's Android Gradle Plugin. The project currently uses Kotlin 2.5.0, AGP 9.5.0-alpha07, and Gradle 9.8.0. Build with the included Gradle Wrapper.

Install the SDK components and configure the SDK path through `ANDROID_HOME` or `sdk.dir` in `android/local.properties`.

```sh
sdkmanager "platforms;android-37.0" "build-tools;37.0.0" "platform-tools"
cd android
./gradlew :app:assembleDebug
```

Debug and release builds share the package ID `org.rhythmeta.chunithmd` and app name `chunithmd`. They cannot be installed side by side. Replacing one with the other requires compatible signatures. The APK is written to `android/app/build/outputs/apk/debug/app-debug.apk`. Alternatively, open `android/` in Android Studio and run the `app` configuration.

For a release build, use `:app:assembleRelease`. Signing reads `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`, using a PKCS12 keystore. Add `-PCHUNITHMD_SPLIT_RELEASE_APKS=true` to generate separate APKs for each CPU architecture.

#### iOS

You need macOS, an Xcode version that supports this project and your iOS 26 or later target device, plus JDK 21 and the Android SDK described above. The iOS build also configures the shared module's Android target, so the Android build environment is required.

1. Open `ios/chunithmd.xcodeproj`.
2. Select the `chunithmd` scheme and a simulator or physical device. The shared module supports Apple Silicon simulators and ARM64 devices.
3. For a physical device, configure your signing team, then build and run.

An Xcode build phase automatically generates and embeds the KMP `Shared` framework. See the [iOS README](ios/README.md) for additional platform notes in Chinese.

### Repository layout

```text
android/
  app/                 Android app, Miuix interface, and platform adapters
  shared/              KMP domain models, calculations, data access, and shared state
ios/                   SwiftUI app, system integrations, and UI tests
shared/                Protobuf contracts for cross-platform backups and collection sharing
localization/          Shared translation source for all four languages
src/static-bundle/     Catalog merging, normalization, and static asset generation
static-worker/         Cloudflare publishing configuration for catalogs and covers
model-assets/          Scanner model sources and platform exports
models-worker/         Separate publishing configuration for scanner models
scripts/               Data, model, localization, and packaging tools
test/                  Static asset and iOS helper script tests
```

Platform-independent calculations, validation, network requests, and business state belong in `android/shared/src/commonMain`. Native layers handle UI, navigation, cameras, system permissions, and storage adapters. Android uses Room / DataStore. iOS uses protected snapshot files. Credential storage uses Keystore and Keychain adapters respectively.

### Development and validation

Run the following commands from the repository root. Static asset tooling uses Node.js 22 and pnpm 10.28.2. Localization tooling uses Python 3.

```sh
pnpm install --frozen-lockfile
pnpm typecheck
pnpm test
python3 scripts/generate-localization.py --check
```

From the repository root, switch to the Android project to test the shared logic and compile the app.

```sh
cd android
./gradlew :shared:testAndroidHostTest :app:compileDebugKotlin
```

Run iOS UI tests with Product → Test in Xcode. To update translations, edit `localization/strings.json`, then run `python3 scripts/generate-localization.py --check`. Gradle generates `Translations.kt` at build time. Commit only the source catalog.

#### Catalog and scanner models

The clients use published assets by default, so normal app builds do not require regenerating catalogs or models. The catalog build fetches upstream data and cover images, merges the LXNS Chinese catalog and aliases, and uses the Japanese and international OTOGE DB data to fill missing metadata, constants, note counts, and designers on existing songs across servers. Positive international flags enable listed standard charts and matching WORLD’S END charts. ULTIMA availability comes from the international chart list. LXNS supplies regional constants for China. The build command verifies the output.

```sh
pnpm build:static-bundle
```

The build reads the current OTOGE DB `main` commit and records its SHA and the file SHA-256 in the manifest. Set `CHUNITHMD_OTOGE_REVISION` to a full commit SHA to reproduce that input. The `otoge` section of the build report lists fill counts, ambiguous matches, field conflicts, and inconsistent note counts. [OTOGE DB data sources](https://github.com/zvuc/otoge-db#data-sources)

Generated assets go to `static-worker/public/`, with a report at `artifacts/static-bundle-report.json`. `pnpm verify:static-bundle` checks published remote assets. Set `CHUNITHMD_STATIC_BASE_URL` to configure the publication URL. See the [build entry point](scripts/build-static-bundle.ts) and [default sources](src/static-bundle/build.ts) for data sources and other environment variables.

Android recognition uses ONNX detection models and PaddleOCR. iOS uses Core ML detection models and system Vision. Models are published separately, with file size and SHA-256 verification during download. See the [model documentation](model-assets/README.md) for export, verification, and asset build instructions.

</details>

## 🙏 Acknowledgments

Thanks to LXNS for Chinese catalog data and aliases, [OTOGE DB](https://github.com/zvuc/otoge-db) for chart metadata, Diving Fish, LXNS, and Otogame for score and play history services, and [chusearchsong](https://github.com/k4641321/chusearchsong_flutter)'s wahlap_proxy (derived from MaiproberPlus) for the Wahlap authorization capture implementation.

## 📄 License

This project is released under **GPLNC-1.0**: GNU GPL v3.0 only plus the [No-Claude Clause](https://github.com/CodeOfMe/GPLNC). That additional term excludes Anthropic, PBC and its affiliates, so GPLNC-1.0 is not an OSI-approved open source license. The governing English text is in [LICENSE](LICENSE), with a Chinese translation in [LICENSE.zh-CN](LICENSE.zh-CN) and the full GPL-3.0 text in [docs/GPL-3.0.en.txt](docs/GPL-3.0.en.txt) and [docs/GPL-3.0.zh-CN.txt](docs/GPL-3.0.zh-CN.txt).

Third-party models and related assets include their own license notices, such as the [PaddleOCR license](android/app/src/main/assets/scanner/PaddleOCR-LICENSE.txt) and [source notice](android/app/src/main/assets/scanner/PaddleOCR-NOTICE.txt).

chunithmd is an independent community project with no official affiliation with SEGA. CHUNITHM trademarks and game assets belong to their respective owners.
