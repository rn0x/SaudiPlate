# Standalone engine (`saudiplate-engine`)

`saudiplate-engine` is a self-contained, one-file distribution of the existing
SaudiPlate reader. It bundles:

- the CPython runtime,
- ONNX Runtime CPU,
- OpenCV and NumPy,
- both model bundles (`models/production` and `models/accuracy`),
- the plate and character class files,
- the complete reading and analysis logic from `src/saudi_plate`,
- a generated manifest with versions, model checksums, and class order.

It does **not** include `data/full`, training checkpoints (`*.pt`), PyTorch,
Ultralytics, FastAPI, or Uvicorn. The engine does not reimplement detection,
character reading, ordering, or parsing; it calls `SaudiPlateReader` directly.

## Artifacts

| Target | Path | Builder |
|---|---|---|
| Windows x64 | `dist/saudiplate-engine.exe` | PyInstaller onefile |
| Linux x64 | `dist/saudiplate-engine` | PyInstaller onefile |
| Linux ARM64 | `dist/saudiplate-engine-arm64` | PyInstaller onefile, Nuitka fallback |

`dist/` and `build/` are local build outputs and are ignored by git. Build the
artifact on the target OS/CPU. PyInstaller and Nuitka do not cross-compile.

The engine uses the same reader as the Python API. On an Orange Pi Zero 2W
(4× Cortex-A53, 4 threads, passive cooling), the production INT8 bundle measured
**1442.76 ms** median for a full read (about **0.65 FPS**); the accuracy FP32
bundle measured **1908.85 ms**. See [benchmarks](benchmarks.md) for thread
scaling, p95, and thermal data.

Linux binaries inherit the build host's glibc and CPU baseline. Build on the
oldest distribution and architecture you need to support, or use a matching
container/VM for the build. The current artifacts were built on Windows 11
x64, Ubuntu 26.04 x64, and Armbian/Debian 13 aarch64; they are not guaranteed to
run on older glibc releases.

## Build locally (no Docker, no CI)

### Windows x64

```powershell
python -m pip install -e ".[engine]"
powershell -ExecutionPolicy Bypass -File scripts\engine\build_windows.ps1 -Smoke
```

### Linux x64

Linux builds need a Python with its shared library (`libpython3.X`), PyInstaller,
and `objdump` from `binutils`. On Debian/Ubuntu:

```bash
sudo apt-get install python3-venv python3-dev binutils libpython3.13
python3 -m venv .venv
. .venv/bin/activate
python -m pip install numpy opencv-python-headless onnxruntime "pyinstaller>=6.0"
bash scripts/engine/build_linux_x64.sh
```

`opencv-python-headless` is sufficient for the engine and avoids GUI
dependencies on servers. `python3-dev`/`libpython3.X` must match the Python
version used for the build; PyInstaller needs the shared `libpython` object.

### Linux ARM64

```bash
sudo apt-get install python3-venv python3-dev binutils libpython3.13
python3 -m venv .venv
. .venv/bin/activate
python -m pip install numpy opencv-python-headless onnxruntime "pyinstaller>=6.0"
bash scripts/engine/build_linux_arm64.sh
```

The ARM64 wrapper tries PyInstaller first. If PyInstaller cannot package the
ARM64 ONNX Runtime/OpenCV wheels, it retries with Nuitka onefile:

```bash
bash scripts/engine/build_linux_arm64_nuitka.sh
```

Both builders expose the same CLI and HTTP interfaces. Nuitka requires a C
compiler on the build machine.

### What the build does

1. Regenerates `models/engine_manifest.json` with SHA-256 checksums.
2. Freezes `scripts/engine/entrypoint.py` with `src/` on the analysis path.
3. Embeds `models/production`, `models/accuracy`, class files, the manifest,
   `LICENSE`, `NOTICE`, third-party notices, and this document.
4. Excludes torch, Ultralytics, FastAPI, Uvicorn, the full dataset, and `.pt`
   checkpoints.
5. Optionally runs `scripts/engine/smoke_test.py` (`-Smoke`).

The build scripts are intentionally local-only. There is no Dockerfile, no CI
workflow, and no GitHub Actions configuration.

## CLI

```powershell
saudiplate-engine read image.jpg --json
saudiplate-engine read data\samples\images\*.jpg --json --no-save
saudiplate-engine batch data\samples\images --json
saudiplate-engine info
saudiplate-engine doctor
saudiplate-engine serve --host 127.0.0.1 --port 8090
```

`read` and `batch` accept one or more files, directories, or glob patterns.
Directories are searched recursively and common image extensions are filtered.
The engine expands globs itself, so it works even when the shell does not.

### Options

| Option | Default | Meaning |
|---|---|---|
| `--models production\|accuracy\|PATH` | `production` | Bundled alias or external bundle directory |
| `--plate-imgsz N` | `640` | Plate detector input size |
| `--char-imgsz N` | `640` | Character detector input size |
| `--char-scales N[,N...]` | `640` | Character scales |
| `--plate-conf F` | `0.30` | Plate threshold |
| `--char-conf F` | `0.25` | Character threshold |
| `--char-top-crop F` | `0.0` | Top-crop fraction for strip plates |
| `--char-strategy fallback\|vote` | `fallback` | Character pass strategy |
| `--char-early-conf F` | `0.85` | Accept a confident primary reading early |
| `--char-tta` / `--no-char-tta` | off | OCR test-time augmentation |
| `--threads N` | `0` | ONNX Runtime intra-op threads; 0 = runtime default |
| `--assume-plate-crop` / `--no-assume-plate-crop` | off | Skip the plate detector |
| `--fallback-plate-model PATH` | empty | Higher-accuracy plate fallback |
| `--fallback-char-model PATH` | empty | Higher-accuracy character fallback |
| `--fallback-conf-threshold F` | `0.0` | Trigger fallback below this confidence |
| `--json` | off | Machine-readable output |
| `--out DIR` | `runs/read` | Annotated output directory |
| `--save` / `--no-save` | save | Write annotated images and plate crops |
| `--version` | — | Print engine and project versions |
| `--help` | — | Print help |

`--no-save` disables all writes. When saving is enabled, the engine writes
`<stem>_annotated.jpg` and `<stem>_plate_<n>.jpg` into `--out`, using the same
`annotate()` helper as the Python API.

### Environment variables

CLI/query values override environment variables. Environment variables override
built-in defaults. Existing `SAUDI_PLATE_*` names are preserved.

| Variable | Default |
|---|---|
| `SAUDI_PLATE_MODELS` | `production` |
| `SAUDI_PLATE_MODELS_ROOT` | bundled/checkout `models/` |
| `SAUDI_PLATE_PLATE_IMGSZ` | `640` |
| `SAUDI_PLATE_CHAR_IMGSZ` | `640` |
| `SAUDI_PLATE_CHAR_SCALES` | `640` |
| `SAUDI_PLATE_PLATE_CONF` | `0.30` |
| `SAUDI_PLATE_CHAR_CONF` | `0.25` |
| `SAUDI_PLATE_CHAR_TOP_CROP` | `0.0` |
| `SAUDI_PLATE_CHAR_STRATEGY` | `fallback` |
| `SAUDI_PLATE_CHAR_EARLY_CONF` | `0.85` |
| `SAUDI_PLATE_CHAR_TTA` | off |
| `SAUDI_PLATE_THREADS` | `0` |
| `SAUDI_PLATE_ASSUME_PLATE_CROP` | off |
| `SAUDI_PLATE_FALLBACK_PLATE_MODEL` | empty |
| `SAUDI_PLATE_FALLBACK_CHAR_MODEL` | empty |
| `SAUDI_PLATE_FALLBACK_CONF_THRESHOLD` | `0.0` |
| `SAUDI_PLATE_OUT` | `runs/read` |
| `SAUDI_PLATE_NO_SAVE` | off |
| `SAUDI_PLATE_HOST` | `127.0.0.1` |
| `SAUDI_PLATE_PORT` | `8090` |
| `SAUDI_PLATE_MAX_UPLOAD_MB` | `16` |

## JSON contract

### Read envelope (`CLI read/batch --json`)

```json
{
  "schema": "saudiplate-engine/read/v1",
  "engine": {
    "name": "saudiplate-engine",
    "version": "1.0.0",
    "schema_version": "1.0"
  },
  "ok": true,
  "results": [
    {
      "image": "data/samples/images/sample_03.jpg",
      "plates": [
        {
          "latin": "7685GLD",
          "digits": "7685",
          "letters": "GLD",
          "arabic": "ق ل د ٧٦٨٥",
          "valid": true,
          "confidence": 0.9329,
          "reason": "ok",
          "bbox": [382.81, 363.55, 532.03, 444.78],
          "plate_box": [382.81, 363.55, 532.03, 444.78],
          "plate_score": 0.8927,
          "char_count": 7
        }
      ],
      "saved": null
    }
  ],
  "errors": [],
  "summary": {
    "inputs": 1,
    "succeeded": 1,
    "failed": 0,
    "plates": 1
  },
  "exit_code": 0,
  "exit_name": "ok"
}
```

When saving is enabled, `saved` contains `annotated` and `crops` paths. The
`plates` array is the exact output of `PlateResult.to_dict()`, so it matches the
Python API and the existing FastAPI service.

### HTTP read response

`POST /read` returns the existing service contract:

```json
{
  "image": "sample_03.jpg",
  "plates": [
    {
      "latin": "7685GLD",
      "arabic": "ق ل د ٧٦٨٥",
      "valid": true,
      "confidence": 0.9329
    }
  ]
}
```

The CLI `results[i].plates` entry has the same plate objects. This is the
parity checked by `scripts/engine/acceptance_test.py`.

### Errors

CLI failures still print JSON when `--json` is present:

```json
{
  "schema": "saudiplate-engine/error/v1",
  "command": "read",
  "ok": false,
  "error": {
    "code": "not_found",
    "message": "input not found: missing.jpg"
  },
  "exit_code": 3,
  "exit_name": "input"
}
```

HTTP errors use `{"error": "message", "code": "code"}` with an appropriate
status (`400`, `413`, `415`, `500`, `503`).

### Exit codes

| Code | Name | Meaning |
|---:|---|---|
| 0 | ok | Success |
| 1 | error | Unclassified failure |
| 2 | usage | Invalid arguments |
| 3 | input | Missing input or a glob with no matches |
| 4 | image | One or more images could not be decoded |
| 5 | model | Missing/invalid model bundle or runtime |
| 6 | inference | Inference failed |
| 7 | output | Annotated output could not be written |
| 130 | interrupted | Ctrl+C |

A batch with a mix of successful and failed images returns a non-zero code and
reports per-image errors in `errors`.

## HTTP service

```powershell
saudiplate-engine serve --host 127.0.0.1 --port 8090 --models production
```

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/` | Optional upload UI |
| `GET` | `/health` | Readiness, model presence, uptime, upload limit |
| `GET` | `/info` | Engine, manifest, runtime, models, and effective config |
| `POST` | `/read` | Multipart `file` upload or raw `image/*` body |

The HTTP service uses the Python standard library only; it does not need
FastAPI or Uvicorn. It is threaded, caches readers by effective configuration,
and serializes inference per reader because the underlying reader mutates
detector state during retries.

Every `/read` option can be supplied as a query parameter or form field, using
the CLI name with `_` or `-` separators, for example:

```bash
curl -X POST "http://127.0.0.1:8090/read?models=accuracy&char_tta=1" \
  -F "file=@data/samples/images/sample_03.jpg"
```

`assume_plate_crop=1` is supported. The maximum request body is
`--max-upload-mb` (default 16 MiB). Oversized requests return `413`; unsupported
content types return `415`; invalid images return `400`.

## Resource resolution

| Context | Model root |
|---|---|
| Frozen one-file executable | `sys._MEIPASS/models` |
| Source checkout | repository `models/` |
| Explicit override | `--models PATH` or `SAUDI_PLATE_MODELS` |
| Root override | `SAUDI_PLATE_MODELS_ROOT` |

An external bundle must contain `plate_det.onnx`, `char_det.onnx`,
`plate_classes.txt`, and `char_classes.txt`. `--models` never changes the
embedded bundles; it only selects the bundle used for inference.

The frozen executable also embeds `models/engine_manifest.json`,
`licenses/LICENSE`, `licenses/NOTICE`, third-party notices, and this document.
`saudiplate-engine info --json` exposes the manifest, including SHA-256
checksums and the canonical class order:

```text
0 1 2 3 4 5 6 7 8 9 A B D E G H J K L N R S T U V X Z
```

## Verification

Run the existing test suite plus the engine tests:

```powershell
python -m pytest -q
```

Smoke-test a built artifact:

```powershell
python scripts\engine\smoke_test.py --engine dist\saudiplate-engine.exe
```

Full acceptance (CLI/HTTP parity, both bundles, external `--models`, batch,
JSON errors, `/health`, `/read`):

```powershell
python scripts\engine\acceptance_test.py --engine dist\saudiplate-engine.exe
```

To prove the executable does not use a Python installation, run it from a
directory with no source checkout and a minimal `PATH`:

```powershell
$env:PATH = "$env:SystemRoot\System32;$env:SystemRoot"
cd $env:TEMP
C:\path\to\dist\saudiplate-engine.exe info --json
C:\path\to\dist\saudiplate-engine.exe read C:\path\to\sample_03.jpg --json --no-save
```

On Linux:

```bash
env -i PATH=/usr/bin:/bin ./dist/saudiplate-engine info --json
env -i PATH=/usr/bin:/bin ./dist/saudiplate-engine-arm64 version
```

## Licensing

The engine and the released model weights remain **AGPL-3.0-only**. The
executable bundles third-party components under their own licenses; see
[`NOTICE`](../NOTICE) and [third-party notices](third_party_notices.md).
Distributing the executable or operating it as a network service triggers the
AGPL source-offer obligations. The full dataset under `data/full/` and the
training checkpoints are not included in the engine.
