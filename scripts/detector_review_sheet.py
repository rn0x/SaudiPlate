"""Draw GT and detector predictions on a contact sheet.

Useful for seeing *why* a detector has low recall on a distribution shift.

    python scripts/detector_review_sheet.py \
        --model models/production/plate_det.onnx --imgsz 640 \
        --data data/full/plate_det --split test \
        --out runs/review_detector

Green = ground truth, red = prediction.
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import cv2
import numpy as np

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))

from saudi_plate.detector import YoloOnnx  # noqa: E402


def read_gt(path: Path, w: int, h: int):
    out = []
    if not path.exists():
        return out
    for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
        p = line.split()
        if len(p) < 5:
            continue
        try:
            cx, cy, bw, bh = (float(v) for v in p[1:5])
        except ValueError:
            continue
        out.append((
            int((cx - bw / 2) * w), int((cy - bh / 2) * h),
            int((cx + bw / 2) * w), int((cy + bh / 2) * h),
        ))
    return out


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", required=True)
    ap.add_argument("--imgsz", type=int, default=640)
    ap.add_argument("--data", required=True,
                    help="dataset root containing images/<split> and labels/<split>")
    ap.add_argument("--split", default="test")
    ap.add_argument("--out", default=str(ROOT / "runs" / "detector_review"))
    ap.add_argument("--max", type=int, default=12)
    ap.add_argument("--cols", type=int, default=2)
    ap.add_argument("--cell-w", type=int, default=700)
    ap.add_argument("--cell-h", type=int, default=430)
    ap.add_argument("--conf", type=float, default=0.25)
    args = ap.parse_args()

    data = Path(args.data)
    img_dir = data / "images" / args.split
    lab_dir = data / "labels" / args.split
    paths = sorted(p for p in img_dir.iterdir()
                   if p.suffix.lower() in (".jpg", ".jpeg", ".png"))[: args.max]
    detector = YoloOnnx(args.model, ["license_plate"], imgsz=args.imgsz,
                        conf=args.conf, iou=0.5)
    cols = max(1, args.cols)
    rows = max(1, (len(paths) + cols - 1) // cols)
    sheet = np.full((rows * args.cell_h, cols * args.cell_w, 3), 20, np.uint8)
    manifest = []

    for i, path in enumerate(paths):
        img = cv2.imread(str(path))
        if img is None:
            continue
        h, w = img.shape[:2]
        gt = read_gt(lab_dir / f"{path.stem}.txt", w, h)
        det = detector.detect(img)
        for x1, y1, x2, y2 in gt:
            cv2.rectangle(img, (x1, y1), (x2, y2), (0, 220, 0), 3)
        for box in det:
            x1, y1, x2, y2 = box.x1, box.y1, box.x2, box.y2
            cv2.rectangle(img, (int(x1), int(y1)), (int(x2), int(y2)),
                          (0, 0, 255), 2)
            cv2.putText(img, f"{box.score:.2f}", (int(x1), max(14, int(y1) - 5)),
                        cv2.FONT_HERSHEY_SIMPLEX, 0.55, (0, 0, 255), 2,
                        cv2.LINE_AA)
        scale = min((args.cell_w - 12) / w, (args.cell_h - 42) / h)
        resized = cv2.resize(img, (max(1, int(w * scale)), max(1, int(h * scale))),
                             interpolation=cv2.INTER_AREA)
        rr, cc = divmod(i, cols)
        x = cc * args.cell_w
        y = rr * args.cell_h
        xx = x + (args.cell_w - resized.shape[1]) // 2
        yy = y + 34 + (args.cell_h - 40 - resized.shape[0]) // 2
        sheet[yy:yy + resized.shape[0], xx:xx + resized.shape[1]] = resized
        cv2.putText(sheet, f"{i:02d} GT={len(gt)} det={len(det)}", (x + 6, y + 25),
                    cv2.FONT_HERSHEY_SIMPLEX, 0.65, (240, 240, 240), 2,
                    cv2.LINE_AA)
        manifest.append({"idx": i, "image": path.name, "gt": len(gt),
                         "det": len(det),
                         "scores": [round(float(b.score), 3) for b in det]})

    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    sheet_path = out / "sheet.jpg"
    cv2.imwrite(str(sheet_path), sheet, [cv2.IMWRITE_JPEG_QUALITY, 92])
    (out / "manifest.json").write_text(json.dumps(manifest, indent=2),
                                       encoding="utf-8")
    print(f"wrote {sheet_path} ({sheet.shape[1]}x{sheet.shape[0]}), "
          f"{len(manifest)} images")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
