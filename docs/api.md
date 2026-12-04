# API reference

The service is a small FastAPI app around `SaudiPlateReader`.

```powershell
$env:SAUDI_PLATE_MODELS = "models/production"
uvicorn saudi_plate.api:app --host 127.0.0.1 --port 8090
```

- Interactive docs: `http://127.0.0.1:8090/docs`
- OpenAPI schema: `http://127.0.0.1:8090/openapi.json`

## Endpoints

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/` | Minimal English upload page |
| `GET` | `/health` | Model directory and file presence |
| `POST` | `/read` | Multipart image upload → plate JSON |

## `GET /health`

```json
{
  "ok": true,
  "models_dir": "models/production",
  "plate_model": true,
  "char_model": true,
  "char_model_alt": false
}
```

`char_model_alt` is true only when an optional 512 fallback model is present. The shipped bundles do not include one.

## `POST /read`

### Request

- Content type: `multipart/form-data`
- Field: `file` — JPEG, PNG, or any image OpenCV can decode
- Query: `assume_plate_crop=false` — set `true` when the uploaded image is already a tight plate crop

```bash
curl -X POST "http://127.0.0.1:8090/read" \
  -F "file=@data/samples/images/sample_03.jpg"
```

```powershell
curl.exe -X POST "http://127.0.0.1:8090/read" `
  -F "file=@data/samples/images/sample_03.jpg"
```

Assume-crop variant:

```bash
curl -X POST "http://127.0.0.1:8090/read?assume_plate_crop=true" \
  -F "file=@plate_crop.jpg"
```

### Response

```json
{
  "image": "sample_03.jpg",
  "plates": [
    {
      "latin": "7685GLD",
      "digits": "7685",
      "letters": "GLD",
      "arabic": "<Arabic display form>",
      "valid": true,
      "confidence": 0.9329,
      "reason": "ok",
      "raw": "7685GLD",
      "bbox": [382.81, 363.55, 532.03, 444.78],
      "plate_box": [382.81, 363.55, 532.03, 444.78],
      "plate_score": 0.8927,
      "char_count": 7
    }
  ]
}
```

`plates` is an empty array when no plate is detected. A detection with a parse problem still appears in the array with `valid: false` and a reason such as `expected 1-4 digits + 1-3 letters`.

### Errors

| Status | When |
|---:|---|
| `400` | Uploaded bytes cannot be decoded as an image |
| `422` | `file` field is missing or the query value is invalid |
| `500` | Model files are missing/unreadable or inference fails |

## Configuration

Environment variables are read when `saudi_plate.api` is imported. Set them before starting `uvicorn`.

| Variable | Default | Meaning |
|---|---|---|
| `SAUDI_PLATE_MODELS` | `models/production` | Bundle directory |
| `SAUDI_PLATE_PLATE_IMGSZ` | `640` | Plate input; keep 640 |
| `SAUDI_PLATE_CHAR_IMGSZ` | `640` | Character input; keep 640 |
| `SAUDI_PLATE_PLATE_CONF` | `0.30` | Plate threshold |
| `SAUDI_PLATE_CHAR_CONF` | `0.25` | Character threshold |
| `SAUDI_PLATE_CHAR_TOP_CROP` | `0.0` | Optional crop-top fraction |
| `SAUDI_PLATE_CHAR_SCALES` | `640` | Comma-separated character scales |
| `SAUDI_PLATE_CHAR_EARLY_CONF` | `0.85` | Skip fallback above this confidence |
| `SAUDI_PLATE_CHAR_TTA` | off | Enable OCR TTA/voting |
| `SAUDI_PLATE_THREADS` | `0` | ONNX Runtime intra-op threads; 0 = runtime default |

See [configuration](configuration.md) for details.

## Operational notes

- The reader is created lazily and reused. The first request pays model-load cost.
- `/read` is declared `async` but runs CPU inference synchronously. For concurrent traffic, run multiple worker processes behind a proxy rather than expecting one process to parallelize requests.
- There is no built-in upload-size limit, authentication, rate limit, or CORS policy. Add those at the proxy/service layer before exposing the API.
- Do not return raw crops by default; this response contains only plate metadata.
- Treat plate numbers as potentially personal data. See [legal](legal.md).
