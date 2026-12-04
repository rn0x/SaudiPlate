"""FastAPI service for Saudi plate reading.

    uvicorn saudi_plate.api:app --host 0.0.0.0 --port 8090

POST /read  (multipart file)  -> JSON
GET  /health
"""
from __future__ import annotations

import io
import os
from pathlib import Path
from typing import Optional

import cv2
import numpy as np
from fastapi import FastAPI, File, Query, UploadFile
from fastapi.responses import HTMLResponse, JSONResponse

from .reader import SaudiPlateReader

MODELS_DIR = Path(os.environ.get("SAUDI_PLATE_MODELS", "models/production"))
PLATE_IMGSZ = int(os.environ.get("SAUDI_PLATE_PLATE_IMGSZ", "640"))
CHAR_IMGSZ = int(os.environ.get("SAUDI_PLATE_CHAR_IMGSZ", "640"))
PLATE_CONF = float(os.environ.get("SAUDI_PLATE_PLATE_CONF", "0.30"))
CHAR_CONF = float(os.environ.get("SAUDI_PLATE_CHAR_CONF", "0.25"))
CHAR_TOP_CROP = float(os.environ.get("SAUDI_PLATE_CHAR_TOP_CROP", "0.0"))
CHAR_SCALES = tuple(int(x) for x in os.environ.get("SAUDI_PLATE_CHAR_SCALES", "640").split(",") if x.strip())
CHAR_EARLY_CONF = float(os.environ.get("SAUDI_PLATE_CHAR_EARLY_CONF", "0.85"))
CHAR_TTA = os.environ.get("SAUDI_PLATE_CHAR_TTA", "").strip().lower() in ("1", "true", "yes", "on")
THREADS = int(os.environ.get("SAUDI_PLATE_THREADS", "0"))

app = FastAPI(title="SaudiPlate", version="1.0.0")
_reader: Optional[SaudiPlateReader] = None


def get_reader() -> SaudiPlateReader:
    global _reader
    if _reader is None:
        kwargs = dict(
            plate_imgsz=PLATE_IMGSZ,
            char_imgsz=CHAR_IMGSZ,
            plate_conf=PLATE_CONF,
            char_conf=CHAR_CONF,
            char_top_crop=CHAR_TOP_CROP,
            char_scales=CHAR_SCALES,
            char_early_conf=CHAR_EARLY_CONF,
            char_tta=CHAR_TTA,
            threads=THREADS,
        )
        _reader = SaudiPlateReader.from_models(MODELS_DIR, **kwargs)
    return _reader


INDEX = """<!doctype html>
<html lang="en">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>SaudiPlate</title>
<style>
body{font-family:system-ui,Segoe UI,sans-serif;background:#101418;color:#e8eef4;margin:0;padding:32px}
main{max-width:760px;margin:auto;background:#171d24;border:1px solid #26303a;border-radius:18px;padding:28px}
h1{font-size:26px;margin:0 0 6px}p{color:#9fb0c0}
input,button{font:inherit}button{background:#2fbf71;color:#08130c;border:0;border-radius:10px;padding:10px 18px;font-weight:700;cursor:pointer}
pre{background:#0c1116;border:1px solid #26303a;border-radius:12px;padding:16px;overflow:auto;direction:ltr;text-align:left}
</style>
<main>
<h1>SaudiPlate</h1>
<p>Upload a vehicle image. The service detects the plate and reads the Latin transliteration plus the Arabic display form.</p>
<form id="f"><input type="file" name="file" accept="image/*" required>
<button>Read plate</button></form>
<pre id="o">...</pre>
<script>
const f=document.getElementById('f'),o=document.getElementById('o');
f.onsubmit=async e=>{e.preventDefault();o.textContent='Running inference...';
const r=await fetch('/read',{method:'POST',body:new FormData(f)});o.textContent=JSON.stringify(await r.json(),null,2);};
</script>
</main></html>"""


@app.get("/", response_class=HTMLResponse)
def index() -> str:
    return INDEX


@app.get("/health")
def health() -> dict:
    return {
        "ok": True,
        "models_dir": str(MODELS_DIR),
        "plate_model": (MODELS_DIR / "plate_det.onnx").exists(),
        "char_model": (MODELS_DIR / "char_det.onnx").exists(),
        "char_model_alt": (MODELS_DIR / "char_det_512.onnx").exists(),
    }


@app.post("/read")
async def read(file: UploadFile = File(...), assume_plate_crop: bool = Query(False)) -> JSONResponse:
    data = await file.read()
    arr = np.frombuffer(data, dtype=np.uint8)
    image = cv2.imdecode(arr, cv2.IMREAD_COLOR)
    if image is None:
        return JSONResponse({"error": "invalid image"}, status_code=400)
    reader = get_reader()
    reader.assume_plate_crop = assume_plate_crop
    results = reader.read(image)
    return JSONResponse({
        "image": file.filename,
        "plates": [r.to_dict() for r in results],
    })
