# SaudiPlate 1.0.0 — Android app, engine, and models

**Android assets:** `SaudiPlate-1.0.0.apk`, `SaudiPlate-1.0.0.aab`  
**Engine assets:** `saudiplate-engine.exe` (Windows x64), `saudiplate-engine` (Linux x64), `saudiplate-engine-arm64` (Linux ARM64)  
**Python package:** `saudi_plate-1.0.0-py3-none-any.whl` and the source archive  
**Models:** `SaudiPlate-models-1.0.0.zip`  
**Checksums:** `SHA256SUMS.txt` is generated for every release asset  
**Android package:** `com.rn0x.alpr`  
**Minimum Android:** 8.0 (API 26)  
**Release certificate SHA-256:** `69fe61ec593d601ad1ff584d9c82f0f20436c4de6ec9d99285c4a3514a9322c1`

SaudiPlate is a complete Arabic-first, fully offline Saudi license-plate reader.
It uses the same on-device ONNX engine on the phone, in the Python package, and
in the standalone engine binaries. A plate detector finds the plate, a character
detector reads the Latin transliteration, and a Saudi parser produces the Arabic
display form, confidence, and validity.

## Android app

- Live phone detection with CameraX and display-aware rotation.
- RTSP dash-cam preview through LibVLC, with full-frame safe-area display,
  portrait/landscape switching, and reload.
- MJPEG and HTTP-snapshot network cameras with full analysis.
- Offline Room history, duplicate tracking, search, and watchlist notifications.
- Real plate-crop images, full-frame images, and a 1080×1660 Arabic share card.
- Offline GeoNames city/country labels.
- One-file ZIP backup/restore for the database, images, settings, and camera
  preferences.
- Arabic RTL Material 3 UI, day/night/system themes, splash screen, and
  edge-to-edge layouts that respect the system bars everywhere.

Install on Android:

1. Download `SaudiPlate-1.0.0.apk`.
2. Allow installation from the source you downloaded it from if Android asks.
3. Open the APK and install it.
4. Grant camera, location, and notification permissions when the app asks.

The APK includes the production INT8 models and LibVLC native libraries. The
release is signed with the project release key; verify every asset against
`SHA256SUMS.txt`.

## Engine binaries

The standalone engine is a one-file executable that bundles CPython, ONNX
Runtime, OpenCV, the production/accuracy models, and the project notices. It
supports `read`, `batch`, `info`, `doctor`, and `serve`.

| Asset | Platform |
|---|---|
| `saudiplate-engine.exe` | Windows x64 |
| `saudiplate-engine` | Linux x64 |
| `saudiplate-engine-arm64` | Linux ARM64 |

## Models

`SaudiPlate-models-1.0.0.zip` contains the production INT8 bundle, the accuracy
FP32 bundle, the training checkpoints/base model, the class files, the engine
manifest, checksums, and the model documentation. The Android APK already
contains the production and accuracy models.

## Build provenance

The release is built by [`.github/workflows/release.yml`](../.github/workflows/release.yml)
on native GitHub Actions runners:

- Windows x64 for the Windows engine.
- Ubuntu x64 for the Linux engine and Python wheel/sdist.
- Ubuntu ARM64 for the Linux ARM64 engine.
- Ubuntu x64 with JDK 17 and the Android SDK for the APK/AAB.

The Android job reads the signing keystore from the repository secrets
`ANDROID_KEYSTORE_BASE64` and `ANDROID_KEYSTORE_PROPERTIES`. Without them the
workflow still builds an unsigned release for inspection; configure both secrets
before publishing a production APK.

## Screenshots and documentation

- [App screenshots](../docs/assets/app/)
- [Main README](../README.md)
- [App README, build, and signing](../android/README.md)

## Source and licensing

The Android source is in [`android/`](../android/), the Python runtime in
[`src/`](../src/), and the engine builder in [`scripts/engine/`](../scripts/engine/).
The project is **AGPL-3.0-only**; the bundled models descend from the
Ultralytics YOLOv8 lineage and carry the same AGPL/commercial-license obligations
described in the main [README](../README.md#license) and [NOTICE](../NOTICE).
