# Third-party notices — Android SDK

SaudiPlate for Android depends on open-source software and on the Ultralytics
YOLOv8 model lineage. This page is a notice, not a replacement for the upstream
license texts.

## Runtime and SDK

| Component | Version | License | Upstream |
|---|---:|---|---|
| ONNX Runtime Android | 1.20.0 | MIT | https://github.com/microsoft/onnxruntime |
| Kotlin standard library | 2.0.x | Apache-2.0 | https://github.com/JetBrains/kotlin |
| kotlinx-coroutines-android | 1.9.0 | Apache-2.0 | https://github.com/Kotlin/kotlinx.coroutines |
| AndroidX ExifInterface | 1.3.7 | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| AndroidX Annotation | 1.9.1 | Apache-2.0 | https://developer.android.com/jetpack/androidx |

## Sample application

| Component | Version | License | Upstream |
|---|---:|---|---|
| AndroidX Core KTX | 1.15.0 | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| AndroidX AppCompat | 1.7.0 | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| Material Components for Android | 1.12.0 | Apache-2.0 | https://github.com/material-components/material-components-android |
| AndroidX ConstraintLayout | 2.2.0 | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| AndroidX Lifecycle Runtime KTX | 2.8.7 | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| AndroidX Activity KTX | 1.10.0 | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| CameraX core / camera2 / lifecycle / view | 1.4.1 | Apache-2.0 | https://developer.android.com/jetpack/androidx |

## Models and model lineage

| Component | License | Upstream |
|---|---|---|
| Ultralytics YOLOv8 and export tooling | AGPL-3.0 or commercial | https://github.com/ultralytics/ultralytics |
| ONNX format and tooling | Apache-2.0 | https://github.com/onnx/onnx |

The bundled production plate and character models descend from the Ultralytics
YOLOv8 lineage. Ultralytics software and models are available under AGPL-3.0 or
a separate commercial license from Ultralytics. If you cannot comply with
AGPL-3.0, obtain an appropriate commercial license from Ultralytics before
redistributing or commercially deploying the model weights. This project does
not grant such a license.

The optional accuracy model bundle is not included in the AAR. If you add it,
the same model-lineage notice applies.

## Desktop/Python components (not in the Android AAR)

The desktop project also uses OpenCV, NumPy, CPython, FastAPI, Uvicorn,
PyInstaller/Nuitka, PyTorch, ONNX, Pillow, Matplotlib, and pytest. Those
components are documented in the repository root `NOTICE` and
`docs/third_party_notices.md`; they are not bundled in the Android AAR.

## AGPL notice

SaudiPlate is AGPL-3.0-only. The complete license text is in `LICENSE`. If you
distribute a modified version or operate it as a network service, comply with
the AGPL source-offer requirements.

## No vendored third-party source

This project does not vendor third-party source code. Dependencies are resolved
from their own packages and repositories. The Android AAR bundles the project's
model files and code; ONNX Runtime and AndroidX native/Java components are
resolved as Gradle dependencies.
