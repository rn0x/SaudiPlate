"""Recall / precision of the plate detector at IoU 0.5, overall and by source.

    python scripts/evaluate_plate_recall.py \
        --model models/training/plate_detector.pt \
        --data data/full/plate_det --split test
"""
from __future__ import annotations

import argparse
import csv
import json
import sys
from collections import defaultdict
from pathlib import Path

import cv2

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))
sys.path.insert(0, str(ROOT / "scripts"))

from detection_utils import gt_boxes, iou  # noqa: E402


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", default=str(ROOT / "models" / "training" / "plate_detector.pt"))
    ap.add_argument("--data", default=str(ROOT / "data" / "full" / "plate_det"))
    ap.add_argument("--split", default="test")
    ap.add_argument("--imgsz", type=int, default=640)
    ap.add_argument("--conf", type=float, default=0.30)
    ap.add_argument("--device", default="0")
    ap.add_argument("--out", default=str(ROOT / "runs" / "plate_recall"))
    args = ap.parse_args()

    from ultralytics import YOLO

    model = YOLO(args.model)
    data = Path(args.data)
    img_dir = data / "images" / args.split
    lab_dir = data / "labels" / args.split
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)

    rows = []
    by_source = defaultdict(lambda: {"images": 0, "gt": 0, "matched": 0, "pred": 0})
    for img_path in sorted(img_dir.iterdir()):
        if img_path.suffix.lower() not in (".jpg", ".jpeg", ".png"):
            continue
        label = lab_dir / f"{img_path.stem}.txt"
        if not label.exists():
            continue
        img = cv2.imread(str(img_path))
        if img is None:
            continue
        h, w = img.shape[:2]
        gts = gt_boxes(label, w, h)
        res = model.predict(img, conf=args.conf, iou=0.5, imgsz=args.imgsz,
                            device=args.device, verbose=False)[0]
        preds = []
        if res.boxes is not None and len(res.boxes):
            preds = [tuple(map(float, b)) for b in res.boxes.xyxy.cpu().numpy()]
        # Greedy one-to-one matching, highest IoU first.
        pairs = sorted(
            ((iou(g, p), gi, pi) for gi, g in enumerate(gts) for pi, p in enumerate(preds)),
            reverse=True,
        )
        used_g, used_p, matched = set(), set(), 0
        for score, gi, pi in pairs:
            if score < 0.5 or gi in used_g or pi in used_p:
                continue
            used_g.add(gi); used_p.add(pi); matched += 1
        source = img_path.name.split("_")[0]
        rows.append({
            "image": img_path.name, "source": source, "gt": len(gts),
            "pred": len(preds), "matched": matched,
            "recall": round(matched / max(1, len(gts)), 4),
            "precision": round(matched / max(1, len(preds)), 4),
        })
        s = by_source[source]
        s["images"] += 1; s["gt"] += len(gts); s["matched"] += matched; s["pred"] += len(preds)

    with (out / "plate_recall.csv").open("w", newline="", encoding="utf-8") as f:
        wr = csv.DictWriter(f, fieldnames=list(rows[0].keys()) if rows else ["image"])
        wr.writeheader(); wr.writerows(rows)

    summary = {"model": args.model, "split": args.split, "imgsz": args.imgsz,
               "conf": args.conf, "sources": {}}
    total_gt = sum(s["gt"] for s in by_source.values())
    total_matched = sum(s["matched"] for s in by_source.values())
    total_pred = sum(s["pred"] for s in by_source.values())
    for source, s in sorted(by_source.items()):
        summary["sources"][source] = {
            "images": s["images"], "gt": s["gt"], "matched": s["matched"],
            "pred": s["pred"],
            "recall": round(s["matched"] / max(1, s["gt"]), 4),
            "precision": round(s["matched"] / max(1, s["pred"]), 4),
        }
    summary["overall"] = {
        "images": len(rows), "gt": total_gt, "matched": total_matched,
        "pred": total_pred,
        "recall": round(total_matched / max(1, total_gt), 4),
        "precision": round(total_matched / max(1, total_pred), 4),
    }
    (out / "summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    print(json.dumps(summary, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
