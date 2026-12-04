# Configuration

## Model bundles

The runtime accepts a directory containing:

```text
plate_det.onnx
char_det.onnx
plate_classes.txt
char_classes.txt
```

`SaudiPlateReader.from_models(path)` loads those files. The shipped bundles are:

| Directory | Plate | Character | Default |
|---|---|---|---|
| `models/production` | INT8 | INT8 | yes |
| `models/accuracy` | FP32 | FP32 | no |

Both use static 640×640 inputs. The plate input is trained for a full scene; the character input is a deskewed plate crop.

## API environment variables

Environment variables are read when `saudi_plate.api` is imported. Restart the process after changing them.

| Variable | Default | Meaning |
|---|---|---|
| `SAUDI_PLATE_MODELS` | `models/production` | Bundle directory |
| `SAUDI_PLATE_PLATE_IMGSZ` | `640` | Plate model input size |
| `SAUDI_PLATE_CHAR_IMGSZ` | `640` | Character model input size |
| `SAUDI_PLATE_PLATE_CONF` | `0.30` | Plate confidence threshold |
| `SAUDI_PLATE_CHAR_CONF` | `0.25` | Character confidence threshold |
| `SAUDI_PLATE_CHAR_TOP_CROP` | `0.0` | Optional top-crop fraction for crops with a colour strip |
| `SAUDI_PLATE_CHAR_SCALES` | `640` | Comma-separated character scales |
| `SAUDI_PLATE_CHAR_EARLY_CONF` | `0.85` | Accept the primary reading above this confidence |
| `SAUDI_PLATE_CHAR_TTA` | off | `1`, `true`, `yes`, or `on` enables OCR TTA/voting |
| `SAUDI_PLATE_THREADS` | `0` | ONNX Runtime intra-op threads; 0 = runtime default |

### Examples

PowerShell:

```powershell
$env:SAUDI_PLATE_MODELS = "models/accuracy"
$env:SAUDI_PLATE_THREADS = "4"
uvicorn saudi_plate.api:app --port 8090
```

Bash:

```bash
export SAUDI_PLATE_MODELS=models/production
export SAUDI_PLATE_THREADS=4
uvicorn saudi_plate.api:app --port 8090
```

## CLI configuration

The CLI does not read the API environment variables. Pass options directly:

```powershell
saudi-plate read image.jpg `
  --models models\accuracy `
  --plate-imgsz 640 `
  --char-imgsz 640 `
  --plate-conf 0.3 `
  --char-conf 0.25 `
  --threads 4 `
  --no-save
```

See [CLI](cli.md) for the full table.

## Python configuration

```python
reader = SaudiPlateReader.from_models(
    "models/production",
    plate_imgsz=640,
    char_imgsz=640,
    plate_conf=0.30,
    char_conf=0.25,
    char_scales=(640,),
    char_strategy="fallback",
    char_early_conf=0.85,
    threads=4,
)
```

## Defaults and rationale

| Setting | Value | Why |
|---|---:|---|
| Plate input | 640 | The shipped ONNX has a static 640 input |
| Character input | 640 | Matches the export and calibration path |
| Plate threshold | 0.30 | Keeps recall high for a single-plate use case |
| Character threshold | 0.25 | Character boxes are small; lower threshold, then dedupe |
| Character strategy | `fallback` | Uses a high-confidence primary pass before extra work |
| Threads | 0 | Let ONNX Runtime choose; set explicitly for repeatable benchmarks |

## Class order

The character class order is fixed:

```text
0 1 2 3 4 5 6 7 8 9 A B D E G H J K L N R S T U V X Z
```

`models/production/char_classes.txt` and `models/accuracy/char_classes.txt` contain this order. If you replace a model, replace its class file too. The reader validates that the file matches this 27-class Saudi order and rejects other alphabets.

## Optional fallback models

The reader can use a higher-accuracy pair when the fast pair is uncertain:

```powershell
saudi-plate read image.jpg `
  --fallback-plate-model models\accuracy\plate_det.onnx `
  --fallback-char-model models\accuracy\char_det.onnx `
  --fallback-conf-threshold 0.70 `
  --no-save
```

This doubles worst-case latency. Measure before enabling it in a service.

A `char_det_512.onnx` file in the bundle is also picked up automatically as a 512 fallback when the primary alphabet is the 27-class Saudi set. The shipped bundles do not include one.

## Path resolution

Relative paths resolve from the process working directory:

```powershell
cd "C:\path\to\SaudiPlate"
saudi-plate read data\samples\images\sample_03.jpg --no-save
```

If you start the API from another directory, use an absolute model path:

```powershell
$env:SAUDI_PLATE_MODELS = "C:\models\SaudiPlate\production"
```

## Validation checklist

- [ ] `plate_det.onnx` and `char_det.onnx` exist.
- [ ] `plate_classes.txt` and `char_classes.txt` match the models.
- [ ] Input size is 640.
- [ ] `char_scales` is `(640,)` unless you deliberately exported another size.
- [ ] Thresholds are recorded with your reported metrics.
- [ ] Model checksums match `models/checksums.sha256`.
