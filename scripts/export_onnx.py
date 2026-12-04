"""Export a trained YOLO model to ONNX (fp32) and optionally INT8.

    python scripts/export_onnx.py --model models/training/plate_detector.pt \
        --imgsz 640 --out models/accuracy/plate_det.onnx
    python scripts/export_onnx.py --model models/training/char_detector.pt \
        --imgsz 640 --out models/accuracy/char_det.onnx

Static INT8 calibration is handled by ``scripts/quantize_onnx.py`` so that the
output Concat can be excluded from quantization.
"""
from __future__ import annotations

import argparse
import shutil
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", required=True)
    ap.add_argument("--imgsz", type=int, default=640)
    ap.add_argument("--out", required=True)
    ap.add_argument("--opset", type=int, default=12)
    ap.add_argument("--dynamic", action="store_true", help="dynamic input shape (needed for multi-scale TTA)")
    ap.add_argument("--int8", action="store_true")
    ap.add_argument("--data", default=None, help="calibration data.yaml for INT8")
    ap.add_argument("--batch", type=int, default=1)
    args = ap.parse_args()

    from ultralytics import YOLO

    model = YOLO(args.model)
    kwargs = dict(
        format="onnx",
        imgsz=args.imgsz,
        opset=args.opset,
        simplify=True,
        dynamic=bool(args.dynamic),
        batch=args.batch,
    )
    if args.int8:
        if not args.data:
            raise SystemExit("--data is required for INT8 calibration")
        kwargs.update(int8=True, data=args.data)
    path = Path(model.export(**kwargs))
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    if path.resolve() != out.resolve():
        shutil.copy2(path, out)
    print("exported", out, f"{out.stat().st_size/1024/1024:.2f} MB")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
