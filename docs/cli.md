# CLI and Python usage

## Install

```powershell
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -e ".[api]"
```

The `saudi-plate` command is installed by the package. You can also run the module directly:

```powershell
python -m saudi_plate.cli read data\samples\images\sample_03.jpg --no-save
```

## Read one image

```powershell
saudi-plate read data\samples\images\sample_03.jpg --no-save
```

```text
sample_03.jpg: OK 7685GLD  arabic=...  conf=0.933  ok
```

Save an annotated image and plate crop:

```powershell
saudi-plate read data\samples\images\sample_03.jpg --out runs\demo
```

Outputs:

```text
runs/demo/sample_03_annotated.jpg
runs/demo/sample_03_plate_0.jpg
```

JSON:

```powershell
saudi-plate read data\samples\images\sample_03.jpg --json --no-save
```

Several files:

```powershell
saudi-plate read data\samples\images\*.jpg --json --no-save
```

PowerShell expands the wildcard before the program sees it. On a shell that does not expand it, pass each file or use a loop.

## Read a plate crop

```powershell
saudi-plate read plate_crop.jpg --assume-plate-crop --no-save
```

This skips the plate detector and treats the whole image as the plate. It is faster, but you are responsible for the crop geometry.

## Choose a bundle

```powershell
# Default: INT8 production
saudi-plate read image.jpg --no-save

# FP32 higher-accuracy pair
saudi-plate read image.jpg --models models\accuracy --no-save
```

## Options

| Option | Default | Meaning |
|---|---|---|
| `images` | required | One or more image paths |
| `--models` | `models/production` | Bundle directory |
| `--fast` / `--fastest` | off | Compatibility aliases for the production bundle |
| `--plate-model` | `models/production/plate_det.onnx` | Explicit plate ONNX |
| `--char-model` | `models/production/char_det.onnx` | Explicit character ONNX |
| `--char-model-alt` | empty | Optional 512 fallback model |
| `--char-strategy` | `fallback` | `fallback` or `vote` |
| `--char-early-conf` | `0.85` | Accept high-confidence primary reading |
| `--threads` | `0` | ONNX Runtime intra-op threads; 0 = default |
| `--char-tta` | off | Enable OCR test-time augmentation/voting |
| `--fallback-plate-model` | empty | Higher-accuracy plate model on low confidence |
| `--fallback-char-model` | empty | Higher-accuracy character model on low confidence |
| `--fallback-conf-threshold` | `0.0` | Trigger fallback below this confidence |
| `--plate-imgsz` | `640` | Plate input; keep 640 for shipped models |
| `--char-imgsz` | `640` | Character input; keep 640 |
| `--plate-conf` | `0.30` | Plate detection threshold |
| `--char-conf` | `0.25` | Character detection threshold |
| `--char-top-crop` | `0.0` | Optional top-crop fraction |
| `--char-scales` | `640` | Comma-separated character scales |
| `--assume-plate-crop` | off | Skip plate detector |
| `--out` | `runs/read` | Output directory |
| `--json` | off | Print JSON instead of a line summary |
| `--no-save` | off | Do not write images |

## Python API

```python
import cv2
from saudi_plate.reader import SaudiPlateReader

reader = SaudiPlateReader.from_models("models/production")
image = cv2.imread("data/samples/images/sample_03.jpg")
results = reader.read(image)

for result in results:
    reading = result.reading
    print(reading.latin)
    print(reading.digits, reading.letters)
    print(reading.arabic)
    print(reading.valid, reading.reason)
    print(result.to_dict())
```

On Windows consoles that cannot render Arabic-Indic digits, call `sys.stdout.reconfigure(encoding="utf-8")` first or write JSON to a UTF-8 file.

### Reader options

```python
reader = SaudiPlateReader.from_models(
    "models/production",
    plate_imgsz=640,
    char_imgsz=640,
    plate_conf=0.30,
    char_conf=0.25,
    char_scales=(640,),
    char_strategy="fallback",
    threads=4,
)
```

### Single result

```python
if results:
    result = results[0]
    print(result.reading.latin)
    print(result.plate_box.as_tuple())
    print(result.crop.shape)
    print([(b.class_name, b.score) for b in result.char_boxes])
```

### Assume crop

```python
reader.assume_plate_crop = True
results = reader.read(plate_crop)
```

## Batch pattern

```python
from pathlib import Path
import cv2
from saudi_plate.reader import SaudiPlateReader

reader = SaudiPlateReader.from_models("models/production")
for path in sorted(Path("data/samples/images").glob("*.jpg")):
    image = cv2.imread(str(path))
    results = reader.read(image) if image is not None else []
    if not results:
        print(path.name, "no plate")
    for result in results:
        print(path.name, result.reading.latin, result.reading.confidence)
```

## Standalone engine

The packaged engine exposes a separate command with the same reading logic. It
does not need a Python installation:

```powershell
dist\saudiplate-engine.exe read data\samples\images\sample_03.jpg --json --no-save
dist\saudiplate-engine.exe batch data\samples\images --json
dist\saudiplate-engine.exe info
dist\saudiplate-engine.exe doctor
dist\saudiplate-engine.exe serve --port 8090
```

See [standalone engine](engine.md) for its JSON envelope, HTTP endpoints, build
scripts, and exit codes.

## Common pitfalls

- `cv2.imread` returns `None` for a bad path or an unreadable file. Check before calling the reader.
- The shipped ONNX models are static 640. `--plate-imgsz 768` fails with an ONNX dimension error.
- Run the CLI from the project root, or pass absolute model paths, so `models/production` resolves.
- Do not enable `--char-tta` unless you measured a benefit; it costs latency.
- Keep the shipped 27-class `char_classes.txt` with its model.
