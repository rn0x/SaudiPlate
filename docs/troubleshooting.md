# Troubleshooting

## `Got invalid dimensions for input: images ... 768 Expected: 640`

The shipped ONNX models are static 640.

```text
Got: 768 Expected: 640
```

Fix:

```powershell
saudi-plate read image.jpg --plate-imgsz 640 --char-imgsz 640 --char-scales 640 --no-save
```

Do not pass `--plate-imgsz 768` to this release.

## `FileNotFoundError: models/production/plate_det.onnx`

The process is not running from the project root, or the model path is relative to another working directory.

```powershell
cd "C:\path\to\SaudiPlate"
Get-ChildItem models\production
```

Or pass absolute paths:

```powershell
$env:SAUDI_PLATE_MODELS = "C:\models\SaudiPlate\production"
```

## The package loads from a different project

An older editable install may be earlier on `sys.path`:

```powershell
python -c "import saudi_plate; print(saudi_plate.__file__)"
```

If it points somewhere else:

```powershell
pip uninstall saudi-plate
pip install -e ".[api]"
```

Also run repository scripts from the project root. The shipped scripts insert `src/` at the front of `sys.path`, so they use the checkout directly.

## `cv2.imread` returns `None`

Causes:

- wrong path,
- unsupported/corrupt image,
- non-ASCII path on an older OpenCV build,
- permissions.

Check:

```python
import cv2
image = cv2.imread(path)
print(image is None)
```

For difficult paths, read bytes and decode:

```python
import cv2
import numpy as np

data = np.fromfile(path, dtype=np.uint8)
image = cv2.imdecode(data, cv2.IMREAD_COLOR)
```

## No plate detected

Try, in order:

1. Confirm the image contains a visible plate.
2. Lower the plate threshold: `--plate-conf 0.20`.
3. Use a larger/clearer source image.
4. Crop around the vehicle and retry.
5. If the image is already a tight plate crop, add `--assume-plate-crop`.

Do not lower thresholds blindly for production; measure precision and recall.

## Reading is wrong or truncated

- Check the annotated crop in `runs/read/`.
- Try `models/accuracy`.
- Use `--char-conf 0.20` and inspect character boxes.
- Try `--char-tta` if latency allows.
- Ensure the crop is not upside down or mirrored.
- Remember: the model reads Latin transliteration, not Arabic script.

## `valid: false`

The parser rejected the sequence. Read `reason`:

| Reason | Likely cause |
|---|---|
| `expected 1-4 digits + 1-3 letters` | wrong digit/letter count or unsupported characters |
| `empty` | no characters were read |

A parse failure is information; do not force it to `valid: true` without evidence.

## API returns 400 `invalid image`

The uploaded bytes are not decodable. Send a real JPEG/PNG, not a renamed text file.

## API returns 422

The `file` field is missing. Use multipart form field name `file`:

```bash
curl -X POST http://127.0.0.1:8090/read -F "file=@image.jpg"
```

## `curl` in PowerShell behaves strangely

Windows PowerShell may alias `curl` to `Invoke-WebRequest`. Use `curl.exe`:

```powershell
curl.exe -X POST "http://127.0.0.1:8090/read" -F "file=@data/samples/images/sample_03.jpg"
```

## Arabic text looks broken in the console

The JSON is UTF-8, but the Windows console code page may not render Arabic. Write JSON to a file and open it in a UTF-8 editor:

```powershell
saudi-plate read image.jpg --json --no-save | Out-File -Encoding utf8 result.json
```

Python can also reconfigure output:

```python
import sys
sys.stdout.reconfigure(encoding="utf-8")
```

## Slow inference

- Use `models/production` (INT8).
- Set `--threads` to a sensible value for your CPU.
- Do not enable TTA or fallback models unless needed.
- Avoid many worker processes on a small CPU; ONNX Runtime already threads.
- For video, process every Nth frame.
- Measure on the target board; laptop numbers do not transfer.

## High memory use

- One process per model bundle is usually enough.
- Avoid loading both FP32 and INT8 bundles in the same process unless you need fallback.
- Cap upload dimensions at the proxy.
- Reuse the reader; do not create it per request.

## ONNX Runtime import error

```powershell
pip install onnxruntime
python -c "import onnxruntime as ort; print(ort.__version__)"
```

On ARM, install the ARM64 wheel for your Python version. A source build is possible but slower to set up.

## Model returns labels from the wrong alphabet

Check `char_classes.txt` against the model:

```powershell
Get-Content models\production\char_classes.txt
```

Expected 27 symbols in canonical order. The reader rejects a class file with a different alphabet; restore the file that shipped with the model.

## Windows path with spaces

Quote the path:

```powershell
saudi-plate read "C:\Users\me\My Images\plate.jpg" --no-save
```

## Still stuck

Include in a bug report:

- command,
- model bundle,
- Python and ONNX Runtime versions,
- OS/CPU,
- input dimensions,
- the error trace,
- whether the image is a full scene or a crop.
