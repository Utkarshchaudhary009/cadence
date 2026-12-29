# cadence

Android audio-first book reader built with Kotlin, Jetpack Compose, Material 3, Room, and Firebase.

## Features

- Multi-format document import and open-content catalog lookup (`data/importer/`, `data/catalog/`).
- Text segmentation and audio playback engine (`audio/TextSegmenter.kt`, `audio/CadenceAudioEngine.kt`).
- Offline storage backed by Room (`data/local/OfflineDatabase.kt`).
- Cloud sync, Google sign-in, and App Check protection via Firebase Auth, Firestore, and Credential Manager.
- Gemini recommendations through Firebase AI Logic (`data/ai/GeminiCadenceService.kt`).
- In-app update checks and installer backed by GitHub Releases (`data/update/`).

## Requirements

- Android SDK targeting API 36 (`minSdk 24`, `targetSdk 36`).
- `app/google-services.json` from your Firebase project. Firebase AI Logic uses App Check and does not need a client-side `GEMINI_API_KEY`.

## Build and test

Run unit tests (including Robolectric and Compose UI tests) and build a debug APK:

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain
```

## Project layout

- `app/src/main/java/com/example/audio/` contains text segmentation and playback.
- `app/src/main/java/com/example/data/` contains local Room storage, importers, catalogs, Firestore repositories, PyBook API client, Gemini service, and updater code.
- `app/src/main/java/com/example/firebase/` contains Auth, App Check, and Firestore error handling.
- `app/src/main/java/com/example/ui/` contains Compose screens, components, theme, and ViewModels.
- `firestore.rules` and `firestore.test.js` define and test Firestore security rules.

## CI and releases

- `.github/workflows/ci.yml` runs `:app:testDebugUnitTest` and `:app:assembleDebug`.
- `.github/workflows/android-release.yml` builds signed APKs and publishes `update-manifest.json` on GitHub Releases.
