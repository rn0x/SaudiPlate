"""Benchmark plate and character detector inference speed (CPU by default).

This measures the two detector stages, not the parser. For full
`SaudiPlateReader.read()` latency including parsing, use
`scripts/benchmark_reader.py`.

    python scripts/benchmark.py --images data/full/plate_det/images/test --n 30
"""
from __future__ import annotations

import argparse
import json
import statistics
import sys
import time
from pathlib import Path

import cv2
import numpy as np

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))

from saudi_plate.classes import LATIN_CLASSES  # noqa: E402
from saudi_plate.detector import YoloOnnx  # noqa: E402


def stats(values):
    values = sorted(values)
    return {
        "mean_ms": round(1000 * statistics.mean(values), 2),
        "median_ms": round(1000 * statistics.median(values), 2),
        "p95_ms": round(1000 * values[min(len(values) - 1, int(len(values) * 0.95))], 2),
        "min_ms": round(1000 * min(values), 2),
        "max_ms": round(1000 * max(values), 2),
        "fps": round(1.0 / max(1e-9, statistics.mean(values)), 2),
    }


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--plate-model", default=str(ROOT / "models" / "production" / "plate_det.onnx"))
    ap.add_argument("--char-model", default=str(ROOT / "models" / "production" / "char_det.onnx"))
    ap.add_argument("--char-model-alt", default="",
                    help="optional 512 fallback model; defaults to models/char_det_512.onnx")
    ap.add_argument("--images", default=str(ROOT / "data" / "full" / "plate_det" / "images" / "test"))
    ap.add_argument("--plate-imgsz", type=int, default=640)
    ap.add_argument("--char-imgsz", type=int, default=640)
    ap.add_argument("--char-scales", default="640", help="comma-separated primary scales")
    ap.add_argument("--cpu", action="store_true", help="force the CPU execution provider")
    ap.add_argument("--threads", type=int, default=0,
                    help="ONNX Runtime intra-op threads; 0 leaves the default")
    ap.add_argument("--n", type=int, default=30)
    ap.add_argument("--warmup", type=int, default=2)
    ap.add_argument("--out", default=str(ROOT / "runs" / "benchmark.json"))
    args = ap.parse_args()

    paths = [p for p in Path(args.images).rglob("*") if p.suffix.lower() in (".jpg", ".jpeg", ".png")]
    if not paths:
        raise SystemExit("no images")
    images = []
    for p in paths:
        im = cv2.imread(str(p))
        if im is not None:
            images.append(im)
    if not images:
        raise SystemExit("no readable images")

    scales = tuple(int(x) for x in str(args.char_scales).split(",") if x.strip()) or (args.char_imgsz,)
    alt_path = (Path(args.char_model_alt) if args.char_model_alt
                else ROOT / "models" / "production" / "char_det_512.onnx")
    if not alt_path or not alt_path.exists():
        alt_path = None
    plate_names = ["license_plate"]
    plate = YoloOnnx(args.plate_model, plate_names, imgsz=args.plate_imgsz, conf=0.3,
                     providers=(["CPUExecutionProvider"] if args.cpu else None),
                     intra_op_threads=(args.threads or None))
    char_names = LATIN_CLASSES
    chars = YoloOnnx(args.char_model, char_names, imgsz=args.char_imgsz, conf=0.25,
                     providers=(["CPUExecutionProvider"] if args.cpu else None),
                     intra_op_threads=(args.threads or None))
    chars_alt = (YoloOnnx(str(alt_path), char_names, imgsz=512, conf=0.25,
                          providers=(["CPUExecutionProvider"] if args.cpu else None),
                          intra_op_threads=(args.threads or None))
                 if alt_path is not None else None)
    # Warm up on a representative plate crop, not the full frame.  Running the
    # character model on a full 1280x720 frame is not the real workload and can
    # heat a laptop CPU enough to make the timed loop look 10x slower.
    warm_img = images[0]
    warm_boxes = plate.detect(warm_img)
    if warm_boxes:
        b = warm_boxes[0]
        wx1, wy1, wx2, wy2 = [int(v) for v in b.as_tuple()]
        warm_crop = warm_img[max(0, wy1):max(1, wy2), max(0, wx1):max(1, wx2)]
    else:
        warm_crop = warm_img
    if warm_crop.size == 0:
        warm_crop = warm_img
    wh, ww = warm_crop.shape[:2]
    if ww < 320:
        ws = 320.0 / ww
        warm_crop = cv2.resize(warm_crop, (int(ww * ws), int(wh * ws)))
    for _ in range(max(1, args.warmup)):
        plate.detect(warm_img)
        for sz in scales:
            try:
                chars.imgsz = sz
                chars.detect(warm_crop)
            except Exception:
                pass
        chars.imgsz = args.char_imgsz
        if chars_alt is not None:
            chars_alt.detect(warm_crop)

    plate_times, char_times, char_tta_times, total_times, total_tta_times = [], [], [], [], []
    for i in range(args.n):
        im = images[i % len(images)]
        t0 = time.perf_counter()
        pb = plate.detect(im)
        t1 = time.perf_counter()
        # Benchmark a representative plate crop: use the detected plate or the whole image.
        if pb:
            b = pb[0]
            x1, y1, x2, y2 = [int(v) for v in b.as_tuple()]
            crop = im[max(0, y1):max(1, y2), max(0, x1):max(1, x2)]
        else:
            crop = im
        if crop.size == 0:
            crop = im
        h, w = crop.shape[:2]
        if w < 320:
            s = 320 / w
            crop = cv2.resize(crop, (int(w * s), int(h * s)))
        chars.imgsz = args.char_imgsz
        chars.detect(crop)
        t2 = time.perf_counter()
        for sz in scales:
            try:
                chars.imgsz = sz
                chars.detect(crop)
            except Exception:
                pass
        if chars_alt is not None:
            chars_alt.detect(crop)
        t3 = time.perf_counter()
        chars.imgsz = args.char_imgsz
        plate_times.append(t1 - t0)
        char_times.append(t2 - t1)
        char_tta_times.append(t3 - t1)
        total_times.append(t2 - t0)
        total_tta_times.append(t3 - t0)

    result = {
        "device": "CPU",
        "providers": plate.providers,
        "char_providers": chars.providers,
        "plate_model": args.plate_model,
        "char_model": args.char_model,
        "char_model_alt": str(alt_path) if alt_path is not None else None,
        "plate_imgsz": args.plate_imgsz,
        "char_imgsz": args.char_imgsz,
        "char_scales": list(scales),
        "images": len(images),
        "n": args.n,
        "plate_only": stats(plate_times),
        "char_only": stats(char_times),
        "char_tta": stats(char_tta_times),
        "end_to_end": stats(total_times),
        "end_to_end_tta": stats(total_tta_times),
    }
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(result, indent=2), encoding="utf-8")
    print(json.dumps(result, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
