# Third-party notices

SaudiPlate depends on open-source software and on the Ultralytics YOLOv8 lineage. This page lists the main components. It is a notice, not a replacement for the upstream licenses.

## Runtime

| Component | License | Upstream |
|---|---|---|
| ONNX Runtime | MIT | https://github.com/microsoft/onnxruntime |
| OpenCV | Apache-2.0 | https://github.com/opencv/opencv |
| NumPy | BSD-3-Clause | https://github.com/numpy/numpy |
| CPython | PSF-2.0 | https://github.com/python/cpython |
| FastAPI | MIT | https://github.com/fastapi/fastapi |
| Uvicorn | BSD-3-Clause | https://github.com/encode/uvicorn |
| python-multipart | Apache-2.0 | https://github.com/Kludex/python-multipart |

## Standalone engine build

| Component | License | Upstream |
|---|---|---|
| PyInstaller | GPL-2.0-or-later with bootloader exception | https://github.com/pyinstaller/pyinstaller |
| Nuitka (ARM64 fallback) | Apache-2.0 | https://github.com/Nuitka/Nuitka |

The one-file executable is built locally with PyInstaller; the Linux ARM64
script can fall back to Nuitka. PyInstaller's bootloader exception permits
packaging this AGPL-3.0 application. The resulting binary is still AGPL-3.0-only
and embeds CPython, ONNX Runtime, OpenCV, NumPy, and the model files. The bundled
OpenCV and NumPy wheels include their own third-party libraries (for example
zlib, libjpeg-turbo, libpng, and libtiff); those licenses are distributed with
the wheels and remain in force.

## Training and export

| Component | License | Upstream |
|---|---|---|
| Ultralytics YOLOv8 | AGPL-3.0 (or commercial) | https://github.com/ultralytics/ultralytics |
| PyTorch | BSD-3-Clause | https://github.com/pytorch/pytorch |
| torchvision | BSD-3-Clause | https://github.com/pytorch/vision |
| ONNX | Apache-2.0 | https://github.com/onnx/onnx |

The `models/training/yolov8n.pt` base checkpoint is part of the Ultralytics ecosystem and is distributed under its AGPL terms. The trained detectors inherit that lineage.

## Documentation tooling

| Component | License | Upstream |
|---|---|---|
| Pillow | HPND | https://github.com/python-pillow/Pillow |
| Matplotlib | PSF-based | https://github.com/matplotlib/matplotlib |
| pytest | MIT | https://github.com/pytest-dev/pytest |

## Data and images

The full training data and the real sample images are **not** third-party open-source assets and are **not** relicensed under the AGPL. See [legal](legal.md) and the [dataset card](dataset_card.md).

## AGPL notice

SaudiPlate itself is AGPL-3.0-only. The complete license text is in [`LICENSE`](../LICENSE). If you distribute a modified version or operate it as a network service, comply with the AGPL source-offer requirements.

## No vendored source

This project does not vendor third-party source code. Dependencies are installed from their own packages. The license texts above are available from the upstream projects. A built standalone engine embeds the installed runtime and wheels as a binary distribution; it does not add third-party source to this repository.
