"""End-to-end full-scene evaluation against the local metadata database.

The detector test images are named ``haraj_<sha256[:16]>``. The metadata
database stores the plate crop text and plate bbox for each source image, so
we can run the detector and reader on the full scene and compare the selected
reading with that stored text.

This is a pipeline consistency check, not an independent human benchmark:
part of the stored character text is pseudo-labelled. Use a human-reviewed
test set for the honest accuracy number.

    python scripts/evaluate_full_scene.py \
        --plate-model models/accuracy/plate_det.onnx \
        --char-model models/accuracy/char_det.onnx \
        --out runs/full_scene_accuracy
"""
from __future__ import annotations

import argparse
import csv
import json
import re
import sqlite3
import sys
from pathlib import Path
from typing import List, Optional, Tuple

import cv2

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))

from saudi_plate.classes import parse_plate  # noqa: E402
from saudi_plate.detector import Box  # noqa: E402
from saudi_plate.reader import SaudiPlateReader  # noqa: E402

STEM_RE = re.compile(r"(?:haraj_)?([0-9a-f]{16})")


def norm(text: str) -> str:
    return "".join(ch for ch in (text or "").upper() if ch.isalnum())


def levenshtein(a: str, b: str) -> int:
    if a == b:
        return 0
    if not a:
        return len(b)
    if not b:
        return len(a)
    prev = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        cur = [i]
        for j, cb in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[-1] + 1,
                           prev[j - 1] + (ca != cb)))
        prev = cur
    return prev[-1]


def iou(a: Box, b: Tuple[float, float, float, float]) -> float:
    x1 = max(a.x1, b[0])
    y1 = max(a.y1, b[1])
    x2 = min(a.x2, b[2])
    y2 = min(a.y2, b[3])
    iw = max(0.0, x2 - x1)
    ih = max(0.0, y2 - y1)
    inter = iw * ih
    area_a = max(0.0, a.x2 - a.x1) * max(0.0, a.y2 - a.y1)
    area_b = max(0.0, b[2] - b[0]) * max(0.0, b[3] - b[1])
    return inter / max(1e-9, area_a + area_b - inter)


def load_db(db: Path) -> dict[str, dict]:
    con = sqlite3.connect(db)
    rows = con.execute(
        "SELECT sha256, char_text, ocr_text, plate_bbox, image_width, image_height "
        "FROM images WHERE sha256 IS NOT NULL"
    ).fetchall()
    con.close()
    out: dict[str, dict] = {}
    for sha, char_text, ocr_text, bbox, width, height in rows:
        if not sha:
            continue
        out[sha[:16]] = {
            "text": norm(char_text or ocr_text or ""),
            "bbox": json.loads(bbox) if bbox else None,
            "width": width,
            "height": height,
        }
    return out


def gt_box_from_yolo(label: Path, w: int, h: int) -> Optional[Tuple[float, float, float, float]]:
    best = None
    best_area = -1.0
    if not label.exists():
        return None
    for line in label.read_text(encoding="utf-8", errors="replace").splitlines():
        p = line.split()
        if len(p) < 5:
            continue
        try:
            _, xc, yc, bw, bh = (float(x) for x in p[:5])
        except ValueError:
            continue
        x1 = (xc - bw / 2.0) * w
        y1 = (yc - bh / 2.0) * h
        x2 = (xc + bw / 2.0) * w
        y2 = (yc + bh / 2.0) * h
        area = max(0.0, x2 - x1) * max(0.0, y2 - y1)
        if area > best_area:
            best_area = area
            best = (x1, y1, x2, y2)
    return best


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--plate-model", required=True)
    ap.add_argument("--char-model", required=True)
    ap.add_argument("--data", default=str(ROOT / "data" / "full" / "plate_det"))
    ap.add_argument("--db", default=str(ROOT / "data" / "full" / "metadata.db"))
    ap.add_argument("--split", default="test")
    ap.add_argument("--plate-imgsz", type=int, default=640)
    ap.add_argument("--char-imgsz", type=int, default=640)
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--out", default=str(ROOT / "runs" / "full_scene_eval"))
    args = ap.parse_args()

    root = Path(args.data)
    img_dir = root / "images" / args.split
    lab_dir = root / "labels" / args.split
    db = load_db(Path(args.db))
    images = sorted(p for p in img_dir.iterdir()
                    if p.suffix.lower() in (".jpg", ".jpeg", ".png"))
    if args.limit:
        images = images[:args.limit]
    if not images:
        raise SystemExit("no images")

    reader = SaudiPlateReader(
        args.plate_model, args.char_model,
        plate_imgsz=args.plate_imgsz, char_imgsz=args.char_imgsz,
        char_scales=(args.char_imgsz,), plate_conf=0.30, char_conf=0.25,
        threads=args.threads, char_top_crop=0.0,
    )
    rows = []
    exact = valid_images = valid_exact = 0
    cer_sum = 0.0
    for path in images:
        m = STEM_RE.fullmatch(path.stem)
        if not m or m.group(1) not in db:
            continue
        meta = db[m.group(1)]
        gt = meta["text"]
        if not gt:
            continue
        gt_reading = parse_plate(gt)
        img = cv2.imread(str(path))
        if img is None:
            continue
        h, w = img.shape[:2]
        bbox = meta["bbox"]
        if bbox and meta["width"] and meta["height"]:
            sx = w / float(meta["width"])
            sy = h / float(meta["height"])
            bbox = (bbox[0] * sx, bbox[1] * sy, bbox[2] * sx, bbox[3] * sy)
        else:
            bbox = gt_box_from_yolo(lab_dir / f"{path.stem}.txt", w, h)
        results = reader.read(img)
        if results and bbox is not None:
            best = max(results, key=lambda r: iou(r.plate_box, bbox) if r.plate_box else -1.0)
            top = best.reading.latin
            box_iou = iou(best.plate_box, bbox) if best.plate_box else 0.0
        elif results:
            best = max(results, key=lambda r: r.reading.confidence)
            top = best.reading.latin
            box_iou = 0.0
        else:
            top = ""
            box_iou = 0.0
        ok = top == gt
        exact += int(ok)
        if gt_reading.valid:
            valid_images += 1
            valid_exact += int(ok)
        cer = levenshtein(gt, top) / max(1, len(gt))
        cer_sum += cer
        rows.append({
            "image": path.name, "gt": gt, "top": top, "exact": int(ok),
            "cer": round(cer, 4), "gt_valid": int(gt_reading.valid),
            "box_iou": round(box_iou, 4), "plates": len(results),
            "conf": round(best.reading.confidence, 4) if results else 0.0,
        })

    n = len(rows)
    summary = {
        "source": str(root),
        "split": args.split,
        "images": n,
        "exact": exact,
        "exact_pct": round(100.0 * exact / max(1, n), 2),
        "valid_images": valid_images,
        "valid_exact": valid_exact,
        "valid_pct": round(100.0 * valid_exact / max(1, valid_images), 2),
        "cer": round(cer_sum / max(1, n), 4),
        "note": "pseudo-GT from metadata char_text; not an independent human benchmark",
    }
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    (out / "summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    with (out / "results.csv").open("w", newline="", encoding="utf-8") as fh:
        writer = csv.DictWriter(fh, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)
    print(json.dumps(summary, indent=2))
    print(f"wrote {out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
