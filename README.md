# SaudiPlate

![SaudiPlate](docs/assets/hero.png)

**Saudi license plate detection and recognition — ONNX Runtime, CPU-first, private deployment.**

SaudiPlate is a complete, two-stage ALPR stack for Saudi plates:

1. a one-class **plate detector** finds the plate in a full scene;
2. a 27-class **character detector** reads the Latin transliteration;
3. a Saudi plate parser returns digits, letters, the Arabic display form, confidence, and a validity reason.

The release ships with the production INT8 models, a higher-accuracy FP32 bundle, training checkpoints, the full local training dataset, real sample images, a CLI, a Python API, a FastAPI service, and a **standalone one-file engine** that runs without a Python installation. Inference needs only ONNX Runtime and OpenCV — **no PyTorch or GPU at runtime**.

- **License:** GNU AGPL v3.0
- **Runtime:** Python 3.10+, ONNX Runtime CPU
- **Models:** YOLOv8n detector + YOLOv8n character detector, static 640 input
- **Target:** PC, ARM64 SBC (Orange Pi Zero 2W measured), and Android
- **Android:** complete on-device phone app — [download the APK](https://github.com/rn0x/SaudiPlate/releases/latest) · [docs](android/README.md)
- **Docs:** [Documentation hub](docs/index.md) · [Model card](docs/model_card.md) · [Dataset card](docs/dataset_card.md) · [Usage](docs/cli.md) · [API](docs/api.md) · [Standalone engine](docs/engine.md)

> **Android app - SaudiPlate.** The same engine packaged as a complete
> on-device phone app with an RTSP dash-cam viewer, offline history, watchlist,
> full backup/restore, and an Arabic share card.
> [Download the latest APK](https://github.com/rn0x/SaudiPlate/releases/latest)
> · [App source and build docs](android/README.md)

---

## Results at a glance

| Metric | Result |
|---|---:|
| Plate detector — precision / recall | **98.45% / 98.51%** |
| Plate detector — mAP50 / mAP50-95 | **98.67% / 76.75%** |
| Character detector — precision / recall | **98.50% / 98.59%** |
| Character detector — mAP50 / mAP50-95 | **99.33% / 90.25%** |
| Character reader — exact match on the character test split | **94.15%** |
| Character reader — CER on the character test split | **1.20%** |
| Full scene — exact match, all images | **72.71%** |
| Full scene — exact match, parse-valid only | **84.49%** |
| CPU end-to-end — INT8 median / p95 | **64.74 ms / 69.88 ms** |
| CPU end-to-end — INT8 throughput | **≈15.4 FPS** |
| CPU end-to-end — FP32 median | **99.12 ms** |
| Orange Pi Zero 2W — INT8 pipeline / full reader median | **1455 ms / 1443 ms** |
| Orange Pi Zero 2W — INT8 full reader throughput | **≈0.65 FPS** |
| Orange Pi Zero 2W — FP32 full reader median | **1909 ms** |

`Full scene — all images` counts every test image. `Full scene — parse-valid` reports accuracy only on images whose stored reference text forms a valid Saudi plate format. Full-scene text is pseudo-GT and is often truncated; the character-only test is the fair OCR comparison. See [evaluation](docs/evaluation.md) for definitions and caveats. The Orange Pi numbers are board-specific and were measured with passive cooling; see [benchmarks](docs/benchmarks.md) for thread scaling and thermals.

![Quality summary](docs/assets/metrics_summary.png)

## Strengths

- **Strong plate localisation** on the frozen test split: 98.67% mAP50.
- **Strong small-character reading** on tight crops: 99.33% character mAP50 and 94.15% exact on the character test.
- **Two inspectable stages.** You can see the plate box, the crop, and every character box instead of trusting one opaque string.
- **CPU-first deployment.** INT8 ONNX runs at about 15.4 FPS on the reference laptop without a GPU.
- **Static, simple shapes.** One 640 input per model; no dynamic-shape surprises on edge runtimes.
- **Saudi-only output.** Digits, letters, Latin transliteration, Arabic display form, confidence, validity, and a reason.
- **Text-safe training.** Horizontal and vertical flips are disabled; character identity is preserved.

## Android app - SaudiPlate

SaudiPlate is the complete Android application built on the same on-device
engine. It runs fully offline: CameraX or an RTSP dash camera feeds a
single-flight ONNX pipeline, the Arabic/Latin reading is drawn over the live
picture, and every sighting is stored in Room with its full image and plate
crop.

[**Download the latest APK**](https://github.com/rn0x/SaudiPlate/releases/latest)
· [App README, build and signing](android/README.md) · [1.0.0 release notes](docs/release-1.0.0.md)

<p align="center">
  <img src="docs/assets/app/records.png" width="240" alt="SaudiPlate records">
  <img src="docs/assets/app/detail-vw.png" width="240" alt="SaudiPlate detail with a real training car photo">
  <img src="docs/assets/app/watchlist.png" width="240" alt="SaudiPlate watchlist">
</p>
<p align="center"><em>
Records, plate detail, and watchlist. The blue Volkswagen and white Changan are
real photos from <code>data/samples/</code>, imported through the app; the plate
readings shown are the on-device engine's output.
</em></p>

<p align="center">
  <img src="docs/assets/app/import.png" width="240" alt="SaudiPlate gallery import">
  <img src="docs/assets/app/settings.png" width="240" alt="SaudiPlate settings">
  <img src="docs/assets/app/detail-changan.png" width="240" alt="SaudiPlate detail with a real Changan photo">
</p>

**Highlights**

- Live phone detection with display-aware rotation, so the phone can be held
  sideways.
- RTSP dash-cam preview through LibVLC: in landscape the full camera frame is
  stretched to the safe display area (no crop, no black borders); in portrait it
  fills the width and keeps its aspect ratio instead of stretching downwards.
  The view has portrait/landscape and reload controls, and the same frames feed
  the ALPR pipeline.
- MJPEG and HTTP-snapshot cameras with full analysis.
- Duplicate tracking, search (Arabic, Latin, Arabic-Indic/Persian digits),
  watchlist notifications, and a notification deep link.
- Offline GeoNames city/country labels; no geocoding requests.
- 1080x1660 share card with the real plate crop and the last five sightings.
- One-file ZIP backup/restore for the database, images, settings, and camera
  preferences.
- Arabic RTL Material 3 UI with day/night/system themes, splash screen, and
  edge-to-edge layouts that respect the system bars on every page.

The APK requires Android 8.0 (API 26) or newer. Enable installation from the
source you download it from, then open the file. The release is signed with the
project release key and published with a SHA-256 checksum.

Releases are built by [GitHub Actions](.github/workflows/release.yml) on native
Windows, Linux, Linux ARM64, and Android runners. One workflow publishes the
Android APK/AAB, the three engine binaries, the Python wheel/sdist, the models
ZIP, and `SHA256SUMS.txt`. Configure the Android signing secrets documented in
[`android/README.md`](android/README.md#github-actions-release) before tagging a
production release.

## What is included

| Path | Contents |
|---|---|
| `src/saudi_plate/` | Runtime package: detector, reader, parser, CLI, API |
| `src/saudiplate_engine/` | Standalone one-file engine: CLI, HTTP service, resource resolution |
| `models/production/` | INT8 plate + INT8 character ONNX models (recommended default) |
| `models/accuracy/` | FP32 plate + FP32 character ONNX models |
| `models/training/` | PyTorch checkpoints, base YOLOv8n, training summary |
| `data/full/` | Full local training data (excluded from git; see below) |
| `data/samples/` | Eight real source images, labels, expected readings, and the video example |
| `scripts/` | Training, export, quantization, evaluation, benchmark, docs tools |
| `examples/` | Minimal Python, batch, video, and API-client examples |
| `benchmarks/` | Machine-readable benchmark and evaluation summaries |
| `docs/` | Model card, dataset card, architecture, training, deployment, API, legal |
| `tests/` | 21-test unit suite (core + engine) |
| `android/` | Full SaudiPlate Android app (Compose, CameraX, LibVLC RTSP, Room, Hilt) |
| `android-sdk/` | Standalone Android SDK/AAR packaging and sample app |
| `dist/SaudiPlate-1.0.0.apk` | Signed Android release APK (GitHub release asset) |
| `dist/SaudiPlate-1.0.0.aab` | Signed Android App Bundle for Google Play (local) |
| `docs/assets/app/` | Android app screenshots used by this README |

The full data directory is **local-only**. It is intentionally excluded from git and must be reviewed before any redistribution. The full source data is approximately **1.64 GB / 27,784 files**, plus a **65 MB metadata database**. The `android/` app is built from the local source in this repository; the signed APK is attached to the GitHub release (the local copy is in `dist/`, which is git-ignored). The `data/samples/` images are real examples selected from that local dataset; see the [dataset card](docs/dataset_card.md) and [assets note](docs/assets/README.md).

---

## Quick start

### Windows PowerShell

```powershell
cd "C:\path\to\SaudiPlate"
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -e ".[api]"

# Read a real sample image
saudi-plate read data\samples\images\sample_03.jpg --no-save
```

### Linux / macOS

```bash
cd SaudiPlate
python3 -m venv .venv
source .venv/bin/activate
pip install -e ".[api]"

saudi-plate read data/samples/images/sample_03.jpg --no-save
```

The default command uses `models/production` and a fixed **640** plate input. Do not pass `768` to this release.

Expected style of output:

```text
sample_03.jpg: OK 7685GLD  arabic=...  conf=0.933  ok
```

For JSON:

```powershell
saudi-plate read data\samples\images\sample_03.jpg --json --no-save
```

---

## No Python? Standalone engine

`saudiplate-engine` is a one-file executable that bundles CPython, ONNX Runtime
CPU, OpenCV, NumPy, both model bundles, and the class files. It calls the same
`SaudiPlateReader` as the Python API, so readings and JSON plate objects match.
It is built locally per platform with PyInstaller; Nuitka is the Linux ARM64
fallback. No Python installation, virtual environment, or `pip install` is
needed on the machine that runs the engine.

| Target | Artifact | Build host |
|---|---|---|
| Windows x64 | `dist/saudiplate-engine.exe` | Windows x64 |
| Linux x64 | `dist/saudiplate-engine` | Linux x64, glibc-compatible |
| Linux ARM64 | `dist/saudiplate-engine-arm64` | Linux ARM64 |

### Use the prebuilt artifact

Windows PowerShell:

```powershell
dist\saudiplate-engine.exe read data\samples\images\sample_03.jpg --json --no-save
dist\saudiplate-engine.exe batch data\samples\images --models accuracy --json --no-save
dist\saudiplate-engine.exe info
dist\saudiplate-engine.exe doctor
dist\saudiplate-engine.exe serve --host 127.0.0.1 --port 8090
```

Linux x64:

```bash
chmod +x dist/saudiplate-engine
./dist/saudiplate-engine read data/samples/images/sample_03.jpg --json --no-save
./dist/saudiplate-engine batch data/samples/images --models accuracy --json --no-save
./dist/saudiplate-engine info
./dist/saudiplate-engine serve --host 0.0.0.0 --port 8090
```

Linux ARM64 (for example, an Orange Pi):

```bash
chmod +x dist/saudiplate-engine-arm64
./dist/saudiplate-engine-arm64 read data/samples/images/sample_03.jpg --json --no-save
./dist/saudiplate-engine-arm64 doctor
./dist/saudiplate-engine-arm64 serve --host 0.0.0.0 --port 8090
```

`chmod +x` is only needed when the file lost its executable bit during a
Windows transfer. The engine expands `*`, directories, and relative paths
itself, so the same commands work from `cmd.exe`, PowerShell, Bash, and a
service manager.

With `serve`, open `http://127.0.0.1:8090/` for the upload UI or call
`POST /read` with multipart form field `file`. `GET /health` and `GET /info`
are available for health checks. To use an external model bundle instead of the
embedded one:

```bash
./dist/saudiplate-engine read plate.jpg --models /srv/models/custom --json --no-save
```

The engine supports `read`, `batch`, `info`, `doctor`, and `serve`; the same
`SAUDI_PLATE_*` environment variables; `--models production|accuracy|PATH`;
machine-readable JSON; and stable exit codes. `POST /read` returns the existing
`{"image", "plates"}` contract. See [standalone engine](docs/engine.md) for the
full CLI, HTTP, JSON, build, and verification reference.

### Build the artifact locally

Build on the target OS/CPU; PyInstaller and Nuitka do not cross-compile.

```powershell
# Windows x64
python -m pip install -e ".[engine]"
powershell -ExecutionPolicy Bypass -File scripts\engine\build_windows.ps1 -Smoke
```

```bash
# Linux x64
bash scripts/engine/build_linux_x64.sh

# Linux ARM64
bash scripts/engine/build_linux_arm64.sh
```

The Linux scripts produce `dist/saudiplate-engine` and
`dist/saudiplate-engine-arm64` respectively. See the
[engine guide](docs/engine.md) for build prerequisites and glibc notes.

---

## Use the model

### 1. CLI — one image or many

```powershell
# One image, save an annotated copy and the plate crop
saudi-plate read data\samples\images\sample_03.jpg --out runs\demo

# Several images, JSON output only
saudi-plate read data\samples\images\*.jpg --json --no-save

# Higher-accuracy FP32 bundle
saudi-plate read data\samples\images\sample_03.jpg --models models\accuracy --no-save

# Input is already a tight plate crop
saudi-plate read plate_crop.jpg --assume-plate-crop --no-save
```

Useful options:

| Option | Meaning |
|---|---|
| `--models models/production` | INT8 default bundle |
| `--models models/accuracy` | FP32 higher-accuracy bundle |
| `--plate-imgsz 640` | Fixed input size for this release |
| `--char-scales 640` | Character detector scale |
| `--plate-conf 0.30` | Plate detection threshold |
| `--char-conf 0.25` | Character detection threshold |
| `--assume-plate-crop` | Skip the plate detector |
| `--json` | Print machine-readable results |
| `--no-save` | Do not write annotated images |

### 2. Python API

```python
import cv2
from saudi_plate.reader import SaudiPlateReader

reader = SaudiPlateReader.from_models("models/production")
image = cv2.imread("data/samples/images/sample_03.jpg")
results = reader.read(image)

for result in results:
    reading = result.reading
    print(reading.latin)       # 7685GLD
    print(reading.digits)      # 7685
    print(reading.letters)     # GLD
    print(reading.arabic)      # Arabic display form
    print(reading.valid, reading.reason)
    print(result.to_dict())
```

On Windows consoles that cannot render Arabic-Indic digits, add `sys.stdout.reconfigure(encoding="utf-8")` before printing or use JSON output.

Use the FP32 bundle when accuracy matters more than latency:

```python
reader = SaudiPlateReader.from_models("models/accuracy")
```

### 3. FastAPI service

```powershell
$env:SAUDI_PLATE_MODELS = "models/production"
uvicorn saudi_plate.api:app --host 0.0.0.0 --port 8090
```

Then open `http://127.0.0.1:8090/` or call:

```bash
curl -X POST http://127.0.0.1:8090/read \
  -F "file=@data/samples/images/sample_03.jpg"
```

Endpoints:

- `GET /` — small upload UI
- `GET /health` — model presence and model directory
- `POST /read` — multipart image upload, returns `{ "image": ..., "plates": [...] }`

See [API reference](docs/api.md).

### 4. Video

```powershell
python scripts\process_video.py `
  --input data\samples\video\street_clip.mp4 `
  --output runs\video_annotated.mp4 `
  --models models\production `
  --every 2
```

### 5. Batch evaluation

```powershell
# Character-only reader test on the included test split
python scripts\evaluate_reader.py `
  --data data\full\chars `
  --plate-data data\full\plate_det `
  --split test `
  --models models\production `
  --out runs\reader_eval

# Detector precision/recall at IoU 0.5
python scripts\evaluate_onnx_detector.py `
  --model models\production\plate_det.onnx `
  --data data\full\plate_det `
  --split test `
  --out runs\detector_eval.json

# End-to-end full scene
python scripts\evaluate_full_scene.py `
  --plate-model models\production\plate_det.onnx `
  --char-model models\production\char_det.onnx `
  --out runs\full_scene
```

---

## Output format

![Real sample demo](docs/assets/demo.gif)

![Sample detection](docs/assets/sample_detection.jpg)

A result contains:

| Field | Meaning |
|---|---|
| `latin` | Canonical Latin transliteration, e.g. `7685GLD` |
| `digits` / `letters` | Parsed parts |
| `arabic` | Arabic display string |
| `valid` / `reason` | Saudi format validity and explanation |
| `confidence` | Reading confidence |
| `bbox` / `plate_box` | Selected plate box in the original image |
| `plate_score` | Plate detector score |
| `char_boxes` | Character boxes (Python object; not serialized by default) |
| `char_count` | Number of character boxes used |

The full sample response is in [`docs/assets/sample_output.json`](docs/assets/sample_output.json).

![Character boxes](docs/assets/sample_characters.jpg)

---

## Video example

![Annotated street clip](docs/assets/video_example.gif)

This is a 12.3 s, 1920×876 street scene recorded at 30 FPS. The example script decodes the clip, runs the production INT8 reader every seventh frame, and draws the detected plate box with the single-frame reading. The source clip is included at [`data/samples/video/street_clip.mp4`](data/samples/video/street_clip.mp4), and the per-second results are in [`docs/assets/video_example.json`](docs/assets/video_example.json).

![Key video frames](docs/assets/video_example.jpg)

| Time | Model reading | Confidence | What the frame shows |
|---:|---|---:|---|
| 4.0 s | `8071ERJ` | 0.80 | parked white SUV at the right edge |
| 4.9 s | `3791AZB` | 0.80 | dark SUV in the right lane |
| 9.1 s | `3061ZKD` | 0.90 | clearest crop in the clip |
| 10.0 s | `3061ZED` | 0.81 | same vehicle one second later; K→E flip |

The detector produced a box in 12 of 13 one-second samples and in 41 of 53 processed frames. The readings above are single-frame OCR, not a tracked video benchmark: distant plates produce partial strings such as `6313ZH` and `61XD`, and the `3061ZKD` / `3061ZED` pair shows a typical small-text character flip. For production video, add tracking and multi-frame voting around `SaudiPlateReader.read()` rather than trusting each frame independently.

Rebuild the GIF, contact sheet, and JSON with:

```powershell
python scripts\make_video_example.py --input data\samples\video\street_clip.mp4
```

---

## Model bundles

| Bundle | Plate model | Character model | Use when |
|---|---|---|---|
| `models/production` | INT8 | INT8 | Default; best CPU speed |
| `models/accuracy` | FP32 | FP32 | Accuracy matters more than latency |

Both bundles use the same 27-class order:

```text
0 1 2 3 4 5 6 7 8 9 A B D E G H J K L N R S T U V X Z
```

The character model reads the **Latin transliteration**. Arabic-only plates are outside the supported class set. The parser accepts Saudi plates with 1-4 digits and 1-3 letters whose Latin reading uses the 27 symbols above.

Model files are checksummed in [`models/checksums.sha256`](models/checksums.sha256). Verify before deployment:

```powershell
Get-FileHash models\production\plate_det.onnx -Algorithm SHA256
```

Validate input/output shapes and class order without loading an image:

```powershell
python scripts\validate_bundle.py --models models\production
python scripts\validate_bundle.py --models models\accuracy
```

---

## Architecture

![Pipeline](docs/assets/pipeline.svg)

Both models are YOLOv8n-family, anchor-free detectors with a static 640×640 input:

| Property | Plate detector | Character detector |
|---|---:|---:|
| Parameters | 3,138,003 | 3,016,113 |
| Fused layers | 73 | 73 |
| Input | 1×3×640×640 | 1×3×640×640 |
| Output | 1×5×8400 | 1×31×8400 |
| Classes | 1 | 27 |
| INT8 ONNX size | 6.1 MB | 5.6 MB |
| FP32 ONNX size | 12.8 MB | 12.3 MB |

![Architecture](docs/assets/model_architecture.svg)

The detector finds the plate; the crop is deskewed and letterboxed; the character model returns boxes and class scores; the reader orders the boxes, resolves common confusions, and validates the Saudi digit/letter format. Horizontal character-image flipping is deliberately disabled because it changes text identity.

More detail: [architecture](docs/architecture.md) · [deployment](docs/deployment.md).

---

## Training and evaluation

The release was trained on the local source dataset with deterministic splits. The exact commands and hardware are in [training](docs/training.md). The short version:

```powershell
# Detector + character detector
python scripts\train.py --stage all --device 0
```

The training script uses text-safe augmentation (`fliplr=0.0`, `flipud=0.0`), AdamW, cosine LR, and a frozen test split. ONNX export and static INT8 quantization are separate, reproducible steps:

```powershell
python scripts\export_onnx.py --model models\training\plate_detector.pt --imgsz 640 --out models\accuracy\plate_det.onnx
python scripts\export_onnx.py --model models\training\char_detector.pt --imgsz 640 --out models\accuracy\char_det.onnx
python scripts\quantize_onnx.py --input models\accuracy\plate_det.onnx --output models\production\plate_det.onnx --mode static --calib data\full\plate_det\images\train --per-channel --exclude-output-concat
python scripts\quantize_onnx.py --input models\accuracy\char_det.onnx --output models\production\char_det.onnx --mode static --calib data\full\chars\images\train --per-channel --exclude-output-concat
```

Full evaluation definitions, per-split tables, and the GT-valid/all-image distinction are in [evaluation](docs/evaluation.md).

---

## Data

The full Haraj-sourced training set is included **locally** under `data/full/`:

```text
data/full/
  plate_det/       full-scene plate detection data (1 class)
  chars/           27-class character crops
  metadata.db      source metadata and stored plate text
  stats.json       split counts and class counts
```

It is **not** part of the public source release. Character crops were pseudo-labelled from stored plate text plus a detector; they are not a fully human-audited OCR benchmark. Exact reproduction of the production checkpoint also requires the original mixed-replay corpus, which is not included. See [dataset card](docs/dataset_card.md) and [training limitations](docs/training.md).

`data/samples/` contains eight real source images selected from the local dataset. Review source rights and privacy before public redistribution. The images have been chosen without people as the main subject, but they are still real marketplace photographs.

---

## Limitations

- **Latin transliteration only.** The 27-class reader does not OCR Arabic script directly. `arabic` is a display transliteration produced by the parser.
- **Saudi plates only.** The parser validates the Saudi 1-4 digit / 1-3 letter format; it is not a general OCR engine and does not infer administrative or vehicle categories.
- **Small or motion-blurred plates.** The detector is strong on the frozen test split, but tiny, occluded, or heavily blurred plates remain hard.
- **Pseudo-GT full-scene text.** Full-scene exact match is lower than character-only exact match because source text is often truncated. Report both.
- **No face recognition, no identity resolution.** This project is a plate reader, not a person tracker.
- **Surveillance law.** Deployment may be regulated. See [legal](docs/legal.md).
- **ARM boards are much slower than the laptop.** The 15.4 FPS figure is for the reference laptop CPU. An Orange Pi Zero 2W measured about **0.65 FPS** for the full INT8 reader at 4 threads and reached **91.3 °C** with passive cooling, so use a heatsink/fan for sustained runs. See [benchmarks](docs/benchmarks.md).

---

## Documentation

- [Documentation hub](docs/index.md)
- [Model card](docs/model_card.md)
- [Dataset card](docs/dataset_card.md)
- [Architecture](docs/architecture.md)
- [Training](docs/training.md)
- [Evaluation](docs/evaluation.md)
- [Benchmarks](docs/benchmarks.md)
- [Deployment](docs/deployment.md)
- [API](docs/api.md)
- [Standalone engine](docs/engine.md)
- [CLI](docs/cli.md)
- [Configuration](docs/configuration.md)
- [FAQ](docs/faq.md)
- [Troubleshooting](docs/troubleshooting.md)
- [Roadmap](docs/roadmap.md)
- [Legal](docs/legal.md)
- [Third-party notices](docs/third_party_notices.md)

---

## Development

```powershell
pip install -e ".[dev]"
pytest -q
```

The test suite covers Saudi parsing, geometry, model class ordering, and CLI/API smoke paths.

---

## License

SaudiPlate code, documentation, and released model weights are licensed under the **GNU Affero General Public License v3.0**. See [LICENSE](LICENSE) and [NOTICE](NOTICE).

The models were trained with the Ultralytics YOLOv8 lineage, which is AGPL-3.0. If you need a non-AGPL deployment, obtain an appropriate commercial license from Ultralytics and review every dependency.

The full source dataset is **not** redistributed under AGPL. It remains local-only.

---

## Citation

If you use this project, cite it with the metadata in [`CITATION.cff`](CITATION.cff).

```text
SaudiPlate Contributors. SaudiPlate: Saudi license plate detection and
recognition with ONNX Runtime on CPU. Version 1.0.0. 2026.
```
