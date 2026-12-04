"""Quick ONNX detector check: precision/recall at IoU 0.5.

This is a sanity check for quantization / export drift, not a replacement for
Ultralytics mAP.  It uses the same one-to-one greedy matching as
``evaluate_plate_recall.py``.

    python scripts/evaluate_onnx_detector.py \
        --model models/production/plate_det.onnx --imgsz 640 \
        --data data/full/plate_det --split test \
        --out runs/detector_int8.json
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import cv2

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))
sys.path.insert(0, str(ROOT / "scripts"))

from detection_utils import gt_boxes, iou  # noqa: E402
from saudi_plate.detector import YoloOnnx  # noqa: E402


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", required=True)
    ap.add_argument("--imgsz", type=int, default=640)
    ap.add_argument("--data", required=True)
    ap.add_argument("--split", default="test")
    ap.add_argument("--conf", type=float, default=0.30)
    ap.add_argument("--iou", type=float, default=0.5)
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--out", default="")
    args = ap.parse_args()

    root = Path(args.data)
    img_dir = root / "images" / args.split
    lab_dir = root / "labels" / args.split
    images = sorted(p for p in img_dir.iterdir()
                    if p.suffix.lower() in (".jpg", ".jpeg", ".png"))
    model = YoloOnnx(args.model, ["license_plate"], imgsz=args.imgsz,
                     conf=args.conf, iou=0.5,
                     intra_op_threads=(args.threads or None))
    tp = fp = fn = 0
    rows = []
    for path in images:
        img = cv2.imread(str(path))
        if img is None:
            continue
        h, w = img.shape[:2]
        gt = gt_boxes(lab_dir / f"{path.stem}.txt", w, h)
        pred = [b.as_tuple() for b in model.detect(img)]
        pairs = sorted(
            ((iou(g, p), gi, pi) for gi, g in enumerate(gt)
             for pi, p in enumerate(pred)),
            reverse=True,
        )
        used_g: set[int] = set()
        used_p: set[int] = set()
        for value, gi, pi in pairs:
            if value >= args.iou and gi not in used_g and pi not in used_p:
                used_g.add(gi)
                used_p.add(pi)
        t = len(used_g)
        tp += t
        fn += len(gt) - t
        fp += len(pred) - t
        rows.append({"image": path.name, "gt": len(gt), "pred": len(pred),
                     "tp": t})

    result = {
        "model": str(args.model),
        "imgsz": args.imgsz,
        "data": str(args.data),
        "split": args.split,
        "conf": args.conf,
        "images": len(rows),
        "gt": tp + fn,
        "tp": tp,
        "fp": fp,
        "fn": fn,
        "recall": round(tp / max(1, tp + fn), 4),
        "precision": round(tp / max(1, tp + fp), 4),
        "per_image": rows,
    }
    print(json.dumps({k: v for k, v in result.items() if k != "per_image"},
                     indent=2))
    if args.out:
        out = Path(args.out)
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_text(json.dumps(result, indent=2), encoding="utf-8")
        print(f"wrote {out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
