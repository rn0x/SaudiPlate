# SaudiPlate — Android ALPR

On-device Arabic-first license-plate recognition for Saudi plates. SaudiPlate
reads plates from the phone camera or a network dash camera, draws the plate box
with the Arabic and Latin readings over the live image, stores every sighting
locally, and raises watchlist notifications.

Everything runs on the device: no cloud API, no upload, and no Python runtime.

[**Download the latest APK**](https://github.com/rn0x/SaudiPlate/releases/latest)
· [1.0.0 release notes](../docs/release-1.0.0.md)
· [Main project documentation](../README.md) · [SDK packaging](../android-sdk/README.md)

## Screenshots

The screenshots below were captured from the app on Android 15. The detail and
history images use real photos from the training sample set
(`../data/samples/images/sample_03.jpg`, `sample_06.jpg`), imported through the
app; the displayed plate readings are the ones produced by the on-device engine.

| Records | Plate detail |
|---|---|
| ![Records](docs/screenshots/records.png) | ![Plate detail](docs/screenshots/detail-vw.png) |

| Import | Watchlist | Settings |
|---|---|---|
| ![Import](docs/screenshots/import.png) | ![Watchlist](docs/screenshots/watchlist.png) | ![Settings](docs/screenshots/settings.png) |

The canonical copies live in [`../docs/assets/app`](../docs/assets/app).

## Features

- **Live phone detection** with CameraX, a single-flight inference pipeline, and
  short-lived tracking so unstable OCR readings are not saved. The analysis
  rotation follows the display, so the phone can be held sideways.
- **RTSP dash cameras** through LibVLC: software decoding, a wide safe-area
  preview. In landscape it stretches the full camera frame to the screen (no
  crop, no black borders); in portrait it fills the width and keeps the camera's
  aspect ratio instead of stretching downwards. Portrait/landscape switching and
  a reload action are available; captured frames are analysed by the same
  on-device engine.
- **MJPEG and HTTP-snapshot cameras** decoded and analysed in-app with the full
  pipeline (boxes, OCR, image saving, watchlist, duplicate tracking).
- **Dual-language overlay** with the plate box, Arabic text, Latin text, and
  confidence. The overlay turns green once a reading is stable.
- **Full-frame and plate-crop images** saved in app-private external storage.
  Sharing uses `FileProvider`; no storage permission is needed for normal use.
- **Local history** in Room/SQLite: plate, Arabic/Latin forms, confidence, GPS,
  timestamp, camera source, repeat count, best and latest images.
- **Duplicate tracking** with a configurable cooldown per plate/camera. Repeated
  sightings increment the count and update “last seen” without duplicating the
  stored row.
- **Search** by Arabic letters, Latin letters, Arabic-Indic/Persian digits, or a
  mix. Input is normalized to one canonical key.
- **Watchlist** with per-plate notification toggle, unread count, in-app banner,
  and a system notification that deep-links to the plate.
- **Offline location labels** from a bundled GeoNames extract: city and country
  names are resolved on the device, with no geocoding request.
- **Share card** (1080 x 1660 PNG) with the real plate crop, clean data cells,
  the last five sightings, and the SaudiPlate footer. No generated plate image.
- **Full backup / restore**: a single ZIP contains the database, every image,
  DataStore settings, and camera orientation/fill preferences. Restoring
  replaces the local data and restarts the process.
- **Arabic RTL UI** with Jetpack Compose Material 3, day/night/system theme,
  Tajawal typography, a splash screen, and edge-to-edge layouts that respect the
  system bars on every screen, including the dash-camera view.

## Module layout

```
android/
├── app/      Compose application, CameraX, Room, Hilt, LibVLC, share card
├── engine/   Vendored SaudiPlate SDK (Kotlin + ONNX Runtime)
├── docs/screenshots/  App screenshots used by the docs
├── keystore.properties (local, git-ignored)
└── keystore/ (local, git-ignored)
```

The engine exposes `readDetailed()` in addition to the original `read()` API. It
returns plate boxes, crop bitmaps, character boxes, and timing information.

| Package | Responsibility |
|---|---|
| `data.local` | Room entities, DAOs, database (WAL) |
| `data.repo` | sighting/plate/watchlist/camera repositories, image store, credentials |
| `data.settings` | DataStore-backed settings |
| `data.location` | offline GeoNames lookup and last-known GPS |
| `data.backup` | full ZIP backup/restore |
| `domain` | `PlateNormalizer`, `PlateTracker` |
| `engine` | process-wide `EngineManager`; recreates sessions on model/provider change |
| `camera` | MJPEG and HTTP-snapshot readers, RTSP/network discovery |
| `ui.*` | Compose screens and view models |
| `report` | share-card renderer |
| `notifications` | channels, watchlist notifications, service |

## Requirements

- Android 8.0 (API 26) or newer.
- JDK 17, Android SDK platform 35, build-tools 35.0.0.
- A device or emulator with `arm64-v8a` (production) or `x86_64` (emulator).
- The release APK includes the production INT8 models and LibVLC native
  libraries; no separate download is required.

## Build

```powershell
cd android
$env:JAVA_HOME='C:\Android\jdk-17'
.\gradlew.bat :app:assembleRelease
```

The signed APK is written to:

```
app/build/outputs/apk/release/app-release.apk
```

Install on a connected device/emulator:

```powershell
adb install -r app\build\outputs\apk\release\app-release.apk
```

Unit tests:

```powershell
.\gradlew.bat :app:testDebugUnitTest :engine:testDebugUnitTest
```

On-device engine tests (golden plate images, requires a device/emulator):

```powershell
.\gradlew.bat :engine:connectedDebugAndroidTest
```

## Release signing

Release signing is intentionally local and is **not committed**:

- `keystore/saudiplate-release.jks` — the release keystore.
- `keystore.properties` — store/key passwords, alias, and relative keystore path.

Both entries are in `android/.gitignore`. `app/build.gradle.kts` reads
`keystore.properties` when it exists and falls back to an unsigned release build
otherwise. **Back up the keystore and its passwords** before publishing; without
them you cannot sign updates for an existing installation.

The release APK attached to a GitHub release is built with this keystore and a
SHA-256 file is published next to it (`SHA256SUMS.txt`).

### GitHub Actions release

`.github/workflows/release.yml` builds the engine on native Windows/Linux/ARM64
runners, the Python wheel/sdist, the Android APK/AAB, and the models ZIP, then
publishes them as one GitHub release. The Android job reads the release key from
two repository secrets:

- `ANDROID_KEYSTORE_BASE64` — base64 of `keystore/saudplate-release.jks`.
- `ANDROID_KEYSTORE_PROPERTIES` — the complete `keystore.properties` content.

For convenience, the local, git-ignored `release-secrets/` folder contains the
two values ready to paste into **Settings → Secrets and variables → Actions**.
Without the secrets the workflow still builds an unsigned APK/AAB; configure the
secrets before publishing a production release. Trigger a release by pushing a
tag such as `v1.0.0` or by running the workflow manually.

## Models

- Default: `models/production` — INT8, 640×640 input, best speed/accuracy
  balance for live camera use.
- Optional: `models/accuracy` — FP32, 640×640, higher accuracy and slower.
- The models are fixed at 640×640. Do not pass another input size.

Change the model and execution provider from Settings. Switching recreates the
ONNX sessions on the next frame; NNAPI falls back to CPU when unavailable.

## Network cameras

- **RTSP** is played through LibVLC and sampled with `TextureView.getBitmap()`
  every 180 ms for ALPR. The safe-area preview stretches the complete frame to
  the phone display; it never crops the camera image.
- **MJPEG** and **HTTP snapshot** sources are decoded in-app and get boxes, OCR,
  image saving, watchlist alerts, and duplicate tracking.
- Credentials are kept in `EncryptedSharedPreferences`. Network discovery
  supports IPv4 and IPv6; the camera can be on a Wi-Fi network that is not the
  phone's default internet connection.

## Data and privacy

- The database and images stay in the app sandbox (`filesDir`,
  `getExternalFilesDir`). Uninstalling the app removes them.
- Source passwords are kept in `EncryptedSharedPreferences`.
- The backup ZIP is written wherever the user chooses with the system file
  picker. Restoring replaces local data and restarts the app.
- Sharing an image or an exported file leaves the app sandbox and is subject to
  the receiving app. Plate data can be personal data; use it lawfully.
- Retention runs when records are opened and on cleanup actions. It removes old
  sightings, their images, and unreferenced image files.

## Validation

Checked on an Android 15 emulator and a Xiaomi 14 Ultra (Android 15):

- Phone UI, permissions, RTL layout, theme, and system-bar insets on all pages.
- HTTP snapshot and MJPEG streams end-to-end: live overlay, detection,
  full-frame + crop saving, duplicate cooldown, Room history, detail view,
  share, and search by Latin/digit text.
- RTSP dash-cam preview and frame capture on an AZDOME M660; portrait/landscape
  switching, safe-area insets, reload, and full-frame stretching.
- Import of real training photos through the gallery picker; the detail screen
  shows the imported full image and the detected plate crop.
- Watchlist match counter, in-app banner, system notification with the plate
  crop, and notification deep link into the plate detail screen.
- Full ZIP backup/restore (database, images, settings, camera preferences).
- Engine golden-image tests and the normalizer unit tests.

## Licensing

This project is AGPL-3.0-only. The bundled plate/character models descend from
the Ultralytics YOLOv8 lineage, which is AGPL-3.0 or available under a separate
commercial license from Ultralytics. Distributing this app or its models
requires AGPL compliance (including source-offer obligations for network use) or
an appropriate commercial license. This repository does not grant such a
license. See `../LICENSE`, `../NOTICE`, and `../THIRD_PARTY_NOTICES.md`.

ONNX Runtime, Kotlin, AndroidX, CameraX, LibVLC, Room, Hilt, OkHttp, Coil,
DataStore, WorkManager, Timber, ProcessPhoenix, and LeakCanary are third-party
components under their respective licenses.
