# SaudiPlate Android SDK

On-device Saudi license-plate reading for Android, built with Kotlin, ONNX
Runtime Android, and pure Kotlin image processing. The SDK runs entirely on the
device. It does not invoke Python, an external executable, Termux, a server, or
a cloud API.

| Item | Value |
|---|---|
| Group / artifact / version | `com.saudiplate:saudiplate-sdk:1.0.0` |
| Release AAR | `saudiplate-sdk/build/outputs/aar/saudiplate-sdk-release.aar` |
| AAR size | 9,778,924 bytes (9.78 MB decimal; 9.33 MiB) |
| `minSdk` | 24 |
| `compileSdk` / `targetSdk` | 35 / 35 |
| Required production ABI | `arm64-v8a` |
| Emulator ABI | `x86_64` |
| Bundled models | Production INT8 plate and character ONNX models |
| Runtime dependency | `com.microsoft.onnxruntime:onnxruntime-android:1.20.0` |
| License | AGPL-3.0-only |

The Android SDK is an addition to the existing desktop/Python project. It does
not change the desktop reader, models, training files, or `data/full/`.

## What is included

| Path | Contents |
|---|---|
| `saudiplate-sdk/` | Android library module and release AAR |
| `sample-app/` | Functional gallery, CameraX live analysis, and CameraX ImageCapture demo |
| `maven-repo/` | Optional local Maven repository produced by publishing |
| `README.md` | Integration, API, build, and performance documentation |
| `NOTICE`, `THIRD_PARTY_NOTICES.md` | Android distribution notices |
| `LICENSE` | Complete AGPL-3.0-only text |

The AAR contains:

- `classes.jar` with the Kotlin API and parser;
- `assets/models/production/plate_det.onnx`;
- `assets/models/production/char_det.onnx`;
- `assets/models/production/plate_classes.txt`;
- `assets/models/production/char_classes.txt`;
- `assets/licenses/` with the project and third-party notices;
- consumer ProGuard rules in `proguard.txt`.

It contains no absolute build paths and no native ABI directories of its own.
ONNX Runtime's Android AAR supplies the native libraries (`arm64-v8a`,
`armeabi-v7a`, `x86`, and `x86_64`). Applications should package only the ABIs
they support; `arm64-v8a` is the required production ABI, and `x86_64` is useful
for emulators.

## Requirements

- Android `minSdk 24` or newer.
- `compileSdk 35` and `targetSdk 35` for the provided modules.
- Kotlin 2.0.x or a compatible Kotlin version.
- JDK 17 to build this repository.
- Android Gradle Plugin 8.7.3 and Gradle 8.9 are used by this project.
- A device or emulator with an ABI supplied by ONNX Runtime.

The SDK is Kotlin-first. Java callers can use the public classes, but the
`suspend` functions require a Kotlin coroutine bridge or `kotlinx-coroutines`
integration.

## Install the AAR

### Option 1: local AAR file

Copy `saudiplate-sdk-release.aar` into your application's `libs/` directory:

```kotlin
// app/build.gradle.kts
dependencies {
    implementation(files("libs/saudiplate-sdk-release.aar"))

    // The AAR does not embed its runtime dependencies. Add these when you use
    // the local AAR file instead of the Maven publication.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("androidx.annotation:annotation:1.9.1")
}
```

`onnxruntime-android` contains the native libraries and must not be removed.

### Option 2: Maven local

From the `android/` directory:

```bash
./gradlew :saudiplate-sdk:publishReleasePublicationToMavenLocal
```

Then add `mavenLocal()` to the consuming application's repositories and depend
on the coordinates:

```kotlin
repositories {
    google()
    mavenCentral()
    mavenLocal()
}

dependencies {
    implementation("com.saudiplate:saudiplate-sdk:1.0.0")
}
```

The generated POM declares the runtime dependencies, including ONNX Runtime and
coroutines, so this is the recommended integration path.

### Option 3: checked-in Maven repository

```bash
./gradlew :saudiplate-sdk:publishReleasePublicationToLocalRepo
```

The repository is written to `android/maven-repo/`. Consume it with:

```kotlin
repositories {
    google()
    mavenCentral()
    maven { url = uri("path/to/android/maven-repo") }
}

dependencies {
    implementation("com.saudiplate:saudiplate-sdk:1.0.0")
}
```

### ProGuard / R8

The AAR ships consumer rules (`proguard.txt`) that keep ONNX Runtime's JNI and
reflective factory entry points. No extra rules are normally required. If your
application uses aggressive class-name obfuscation around the public SDK
classes, keep `com.saudiplate.sdk.**` and `ai.onnxruntime.**`.

## Quick start

```kotlin
import android.graphics.Bitmap
import com.saudiplate.sdk.PlateResult
import com.saudiplate.sdk.ReadOptions
import com.saudiplate.sdk.SaudiPlateEngine

class Reader(private val engine: SaudiPlateEngine) {
    suspend fun read(bitmap: Bitmap): List<PlateResult> {
        return engine.read(
            bitmap,
            ReadOptions(
                maxPlates = 3,
                plateConf = 0.30f,
                charConf = 0.25f,
                iou = 0.5f,
                imgsz = 640,
            ),
        )
    }
}
```

Create one engine per application/reader scope and close it when the scope ends:

```kotlin
val engine = SaudiPlateEngine(context)
try {
    val results = engine.read(bitmap)
    results.forEach { result ->
        println("${result.latin} ${result.arabic} valid=${result.valid}")
    }
} finally {
    engine.close()
}
```

`read` and `readFile` are `suspend` functions and switch to a background
dispatcher. Do not call them from a tight loop without awaiting completion.
`close()` is idempotent and releases both ONNX sessions.

### Gallery / content URI

```kotlin
val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
    if (uri == null) return@registerForActivityResult
    lifecycleScope.launch {
        val results = engine.readFile(uri) // decodes, applies EXIF, recycles
        showResults(results)
    }
}

picker.launch("image/*")
```

No storage permission is required for the system photo picker or
`ACTION_GET_CONTENT`. `readFile` reads the URI through `ContentResolver`, applies
EXIF orientation, runs inference, and recycles its internal bitmap. The caller's
URI permission lifetime is still controlled by Android; persist it only if you
need to read the URI later.

### CameraX live analysis

The sample app uses `STRATEGY_KEEP_ONLY_LATEST`, processes every third frame,
serializes inference with an `AtomicBoolean`, and closes every `ImageProxy` in a
`finally` block. The essential pattern is:

```kotlin
val analysis = ImageAnalysis.Builder()
    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
    .build()

analysis.setAnalyzer(cameraExecutor) { proxy ->
    try {
        if (!ready.compareAndSet(false, true)) return@setAnalyzer
        if (++frameCount % 3 != 0) {
            ready.set(false)
            return@setAnalyzer
        }
        val bitmap = proxy.toArgbBitmap() // apply proxy.imageInfo.rotationDegrees
        scope.launch {
            try {
                val results = engine.read(bitmap)
                withContext(Dispatchers.Main) { showResults(results) }
            } finally {
                bitmap.recycle()
                ready.set(false)
            }
        }
    } finally {
        proxy.close() // always close, including every skipped frame
    }
}

cameraProvider.bindToLifecycle(
    this,
    CameraSelector.DEFAULT_BACK_CAMERA,
    Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) },
    analysis,
)
```

`proxy.toArgbBitmap()` is a helper, not an SDK API. The complete helper is in
`sample-app/src/main/java/com/saudiplate/sample/MainActivity.kt`; it handles
RGBA row stride, pixel stride, and CameraX rotation. If you use a different
output format, convert it yourself and always apply the reported rotation.

Do not queue frames. Do not launch one coroutine per frame. Do not claim a
measured FPS unless you have measured it on the target device with a defined
pipeline.

## API reference

### `SaudiPlateEngine`

```kotlin
class SaudiPlateEngine @JvmOverloads constructor(
    context: Context,
    model: Model = Model.PRODUCTION,
    source: ModelSource = ModelSource.Assets(),
)
```

| Member | Description |
|---|---|
| `suspend read(bitmap, options = ReadOptions())` | Detect and read all plates in a `Bitmap`; returns a list, empty on errors. Does not recycle the caller's bitmap. |
| `suspend readFile(uri, options = ReadOptions())` | Decode a content/file/document URI with EXIF orientation, read, and recycle the internal bitmap. |
| `close()` | Close both ORT sessions. Idempotent. Reads after close return an empty list. |
| `lastError` | Last initialization/inference error, or `null` after a clean operation. |
| `isClosed` | `true` after `close()`. |

The engine stores only the application context. Calls are serialized with a
mutex because ONNX sessions are not re-entrant. Cancellation is propagated for
coroutine cancellation; ordinary malformed input and inference failures return
an empty list and set `lastError`.

### `ReadOptions`

| Property | Default | Meaning |
|---|---:|---|
| `maxPlates` | `5` | Maximum plate crops to read. |
| `threads` | `0` | ONNX intra-op threads; `0` uses the runtime default. |
| `plateConf` | `0.30f` | Plate detector confidence threshold. |
| `charConf` | `0.25f` | Character detector confidence threshold. |
| `iou` | `0.5f` | NMS intersection-over-union threshold. |
| `imgsz` | `640` | Detector input size. Keep `640` for the bundled models. |
| `retryRotations` | `true` | Retry whole-image/crop rotations when no valid Saudi format is found. |

All thresholds are clamped to `0..1`, and `imgsz` is clamped to at least 32.
The bundled ONNX models have a fixed `1x3x640x640` input. A different `imgsz`
requires a compatible exported model; otherwise ONNX Runtime reports an input
shape error and the call returns an empty list.

### `PlateResult`

The data class has exactly seven fields:

| Field | Meaning |
|---|---|
| `latin` | Digits followed by letters, for example `7685GLD`. |
| `digits` | Detected digit part. |
| `letters` | Detected letter part. |
| `arabic` | Arabic display form; letters first, digits second. |
| `valid` | `true` only for 1-4 digits + 1-3 letters. |
| `confidence` | Mean character-box confidence in `0..1`. |
| `reason` | `ok`, `ok (non-standard format)`, or a rejection reason. |

Results can include invalid readings so an application can display partial OCR
and the rejection reason. Filter with `result.valid` when only Saudi-format
plates should be shown.

### Models and sources

`Model.PRODUCTION` is the default and is bundled in the AAR. It uses the INT8
plate and character models in `assets/models/production/`.

`Model.ACCURACY` is optional and is **not** bundled, keeping the AAR small. To
use it, provide an FP32 model bundle with the same four file names in your app's
assets:

```text
assets/models/accuracy/plate_det.onnx
assets/models/accuracy/char_det.onnx
assets/models/accuracy/plate_classes.txt
assets/models/accuracy/char_classes.txt
```

or use files:

```kotlin
val engine = SaudiPlateEngine(
    context = context,
    model = Model.ACCURACY,
    source = ModelSource.File(
        productionDir = File(filesDir, "production"), // required by the API
        accuracyDir = File(filesDir, "accuracy"),
    ),
)
```

`ModelSource.Assets` can also override the asset directories:

```kotlin
val source = ModelSource.Assets(
    productionDir = "models/production",
    accuracyDir = "models/accuracy",
)
```

All models are read as byte arrays. The SDK never assumes that an Android asset
has a filesystem path.

## Model classes and parser

The character detector has exactly 27 classes in this order:

```text
0 1 2 3 4 5 6 7 8 9 A B D E G H J K L N R S T U V X Z
```

The plate detector has exactly one class: `license_plate`.

The parser accepts 1-4 digits followed by 1-3 letters and preserves the detected
order. The Arabic mapping is identical to the desktop/Python project; see
`ArabicMapper.kt` and `PlateParser.kt`. There is no 36-class model, Gulf/country
fallback, layout classifier, or non-Saudi plate path.

## Permissions and privacy

- **No storage permission** is needed for gallery selection. Use the system
  photo picker or `ACTION_GET_CONTENT`.
- **Camera permission** is needed only for live camera analysis or capture. The
  sample requests it when the live button is pressed, not at startup.
- The SDK does not request `INTERNET`. It performs no network requests,
  telemetry, or cloud inference.
- Images are processed in memory. The SDK does not write source images or crops
  to disk. `readFile` recycles its internally decoded bitmap.
- The sample app writes only temporary cache files if you add such behavior; the
  supplied sample does not persist captured images.
- Review local privacy law before processing plate images. A plate can identify
  a vehicle and may be personal data in some jurisdictions.

## ABIs, packaging, and size

The SDK's own AAR is Java/Kotlin plus models. ONNX Runtime supplies native
libraries. The sample app restricts packaging to:

```kotlin
android {
    defaultConfig {
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }
}
```

- `arm64-v8a`: required production ABI.
- `x86_64`: useful for emulators; tested here.
- `armeabi-v7a`: present in the ONNX Runtime AAR but not assumed or tested by
  this project. Add it only after testing your device and performance budget.
- `x86`: present in ONNX Runtime but not packaged by the sample.

Sizes observed in this build:

| Artifact | Size |
|---|---:|
| `saudiplate-sdk-release.aar` | 9,778,924 bytes |
| Production models uncompressed | 11,730,986 bytes |
| Sample app debug APK | 64,830,448 bytes |
| Sample app release unsigned APK | 57,270,209 bytes |

The application APK is much larger than the AAR because ONNX Runtime includes
native libraries. Use per-ABI APK splits or an App Bundle to avoid shipping
unused ABIs. The AAR itself is a compressed zip; the sample app marks ONNX
assets with `noCompress = "onnx"` while packaging the APK. The SDK reads model
bytes from assets and does not require a filesystem path.

## Performance

The following numbers were measured **on an emulator only**:

| Item | Measurement |
|---|---|
| Device reported | `Android SDK built for x86_64` |
| Hardware / product | `ranchu` / `sdk_phone64_x86_64` |
| Android / SDK | Android 15 / API 35 |
| ABI | `x86_64` |
| Emulator | `saudi_api35`, headless, WHPX acceleration, SwiftShader GPU |
| Cold start (first read) | 318.23 ms |
| Warm p50 | 198.66 ms |
| Warm p95 | 201.97 ms |
| Warm sample range | 195.67–201.97 ms |

These are emulator measurements and are **not** representative of a physical
phone or an ARM board. The SDK does not report FPS, and this document makes no
FPS claim. Measure on your target hardware with your own images, thermal state,
thread count, and camera pipeline before setting performance expectations.

## Verification status

Verified in this repository's Android build:

- 22 unit tests pass: parser (8), Arabic mapping (3), NMS (4), letterbox (7).
- 7 instrumentation tests pass on the API 35 x86_64 emulator.
- All eight primary sample images match their expected readings:

| Sample | Expected / actual |
|---|---|
| `sample_01` | `4311LRR` |
| `sample_02` | `5387KSR` |
| `sample_03` | `7685GLD` |
| `sample_04` | `5422KSD` |
| `sample_05` | `7009GHD` |
| `sample_06` | `6561TSS` |
| `sample_07` | `5105ZHA` |
| `sample_08` | `5297XZR` |

The instrumentation suite also covers empty, corrupt, and no-plate images,
repeated open/close, a leak smoke check, and latency recording. `sample_03`
returns at least `7685GLD` as required.

The tests use the eight images in
`saudiplate-sdk/src/androidTest/assets/` and their `expected.json` references.
The sample images are real source images and are **not** relicensed under the
AGPL; review redistribution rights before publishing them.

## Build from source

Requirements:

- JDK 17 at `JAVA_HOME`.
- Android SDK with `platforms;android-35` and `build-tools;35.0.0`.
- `ANDROID_HOME`/`ANDROID_SDK_ROOT`, or `android/local.properties` with
  `sdk.dir=...`.
- Gradle 8.9 wrapper, already checked in.

From `android/`:

```bash
# Unit tests
./gradlew :saudiplate-sdk:testDebugUnitTest

# Release AAR
./gradlew :saudiplate-sdk:assembleRelease

# Sample app (debug)
./gradlew :sample-app:assembleDebug

# Instrumentation tests (requires a connected device/emulator)
./gradlew :saudiplate-sdk:connectedDebugAndroidTest

# Maven local
./gradlew :saudiplate-sdk:publishReleasePublicationToMavenLocal

# Optional checked-in Maven repository
./gradlew :saudiplate-sdk:publishReleasePublicationToLocalRepo
```

On Windows use `gradlew.bat`. This repository sets
`kotlin.compiler.execution.strategy=in-process` in `gradle.properties` because
the Kotlin compile daemon is unreliable in the local Windows/OneDrive setup;
this does not change the produced AAR.

The instrumentation test expects an API 35 emulator or device. The local AVD
used for the measurements is `saudi_api35`.

### AAR integrity check

The release AAR contains no absolute paths. The AAR uses copies of the
production models whose ONNX `description` metadata had the absolute
training-path prefix redacted. Only description metadata bytes changed; the
inference graph and tensor data are unchanged. The desktop source models in
`models/production/` are untouched.

AAR model asset hashes:

```text
plate_det.onnx  3be34c05f90117cc6c07d0488428950edefd949e28eb663e1b4736c9c87385d7
char_det.onnx   658af74b10eaddcf87362ceb08802c92de53449859ba173943fbb6b00103ad85d7
```

Desktop source model hashes (not what the AAR contains):

```text
plate_det.onnx  ee6444e5bc26385052508fde26553f31b761fceb235e9cecf7d923f4cb275679
char_det.onnx   d115c7ed030d769a23f5c6146fcaf71e90e27de3dbf63a47ecd9bdf3a202ac36
```

## Troubleshooting

| Symptom | Likely cause / fix |
|---|---|
| Empty list with `lastError` mentioning an asset or file | Model files are missing, the wrong `Model`/`ModelSource` is selected, or the app's assets do not contain the optional accuracy bundle. |
| `UnsatisfiedLinkError` or missing ONNX Runtime class | Added the AAR without `onnxruntime-android`. Add the runtime dependency. |
| Unsatisfied link for the device ABI | The app excluded the device's ABI. Add `arm64-v8a` (production) or `x86_64` (emulator). |
| Shape/input error after changing `imgsz` | The bundled models are fixed at 640. Use `imgsz = 640` or export compatible models. |
| Empty results from live camera | The analyzer must apply rotation, close every `ImageProxy`, and avoid unbounded coroutine/frame queues. See the sample. |
| Read after `close()` | The engine returns an empty list and sets `lastError = "engine is closed"`. Create a new engine if needed. |
| No plate but no exception | A no-plate image is a normal empty result. Check `lastError` to distinguish an error from a clean no-detection result. |

## License and third-party notices

SaudiPlate is licensed under **GNU AGPL-3.0-only**. The complete license text
is in [`LICENSE`](LICENSE). If you distribute a modified version, or operate it
as a network service, comply with the AGPL source-offer requirements.

The production model weights descend from the Ultralytics YOLOv8 ecosystem.
Ultralytics software and models are available under AGPL-3.0 or a separate
commercial license from Ultralytics. **If you cannot comply with AGPL-3.0, you
must obtain an appropriate commercial license from Ultralytics before
redistributing or commercially deploying the model weights.** This project does
not grant such a license.

See [`NOTICE`](NOTICE) and [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)
for the Android distribution notice and component list. The AAR also carries
copies under `assets/licenses/`.

Key Android components:

- ONNX Runtime — MIT;
- Kotlin and kotlinx-coroutines — Apache-2.0;
- AndroidX, CameraX, AppCompat, Material Components, ConstraintLayout,
  Lifecycle, and Activity — Apache-2.0;
- Ultralytics YOLOv8 lineage — AGPL-3.0 or commercial.

The desktop/Python project also uses OpenCV, NumPy, CPython, FastAPI, Uvicorn,
PyInstaller/Nuitka, PyTorch, ONNX, Pillow, Matplotlib, and pytest. Those are
documented in the root `NOTICE` and `docs/third_party_notices.md`; they are not
bundled in the Android AAR.
