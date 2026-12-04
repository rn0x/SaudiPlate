"""Evaluate the plate detector (mAP) on the held-out test split.

    python scripts/evaluate_plate.py --model models/training/plate_detector.pt
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", default=str(ROOT / "models" / "training" / "plate_detector.pt"))
    ap.add_argument("--data", default=str(ROOT / "data" / "full" / "plate_det" / "data.yaml"))
    ap.add_argument("--split", default="test")
    ap.add_argument("--imgsz", type=int, default=640)
    ap.add_argument("--batch", type=int, default=8)
    ap.add_argument("--device", default="0")
    args = ap.parse_args()

    from ultralytics import YOLO

    model = YOLO(args.model)
    metrics = model.val(data=args.data, split=args.split, imgsz=args.imgsz, batch=args.batch, device=args.device, plots=True)
    print(metrics.results_dict)
    print("save_dir", metrics.save_dir)
    out = ROOT / "runs" / "plate_eval"
    out.mkdir(parents=True, exist_ok=True)
    (out / "summary.json").write_text(
        json.dumps({k: float(v) for k, v in metrics.results_dict.items()}, indent=2),
        encoding="utf-8",
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
