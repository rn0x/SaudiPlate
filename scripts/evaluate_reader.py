"""Evaluate the ONNX end-to-end reader.

    python scripts/evaluate_reader.py --chars
    python scripts/evaluate_reader.py --video
    python scripts/evaluate_reader.py --plates
"""
from __future__ import annotations

import argparse
import csv
import json
import sys
from pathlib import Path

import cv2

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))

from saudi_plate.classes import LATIN_CLASSES, parse_plate  # noqa: E402
from saudi_plate.reader import SaudiPlateReader, annotate  # noqa: E402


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
            cur.append(min(prev[j] + 1, cur[-1] + 1, prev[j - 1] + (ca != cb)))
        prev = cur
    return prev[-1]


def gt_text(label: Path) -> str:
    items = []
    for line in label.read_text(encoding="utf-8", errors="replace").splitlines():
        p = line.split()
        if len(p) < 5:
            continue
        items.append((float(p[1]), LATIN_CLASSES[int(float(p[0]))]))
    items.sort()
    return "".join(ch for _, ch in items)


def eval_chars(reader: SaudiPlateReader, data: Path, split: str, out: Path) -> None:
    img_dir = data / "images" / split
    lab_dir = data / "labels" / split
    rows = []
    exact = 0
    cer = 0.0
    n = 0
    valid_n = 0
    valid_exact = 0
    valid_cer = 0.0
    out.mkdir(parents=True, exist_ok=True)
    for img_path in sorted(img_dir.iterdir()):
        if img_path.suffix.lower() not in (".jpg", ".jpeg", ".png"):
            continue
        label = lab_dir / f"{img_path.stem}.txt"
        if not label.exists():
            continue
        gt = gt_text(label)
        gt_valid = parse_plate(gt).valid
        img = cv2.imread(str(img_path))
        if img is None:
            continue
        results = reader.read(img)
        pred = results[0].reading.latin if results else ""
        ok = pred == gt
        ed = levenshtein(gt, pred) / max(1, len(gt))
        exact += int(ok)
        cer += ed
        n += 1
        if gt_valid:
            valid_n += 1
            valid_exact += int(ok)
            valid_cer += ed
        rows.append({
            "image": img_path.name, "gt": gt, "pred": pred, "exact": int(ok),
            "cer": round(ed, 4), "gt_n": len(gt), "pred_n": len(pred),
            "gt_valid": int(gt_valid),
            "conf": round(results[0].reading.confidence, 4) if results else 0.0,
        })
        if n <= 12:
            cv2.imwrite(str(out / f"{img_path.stem}_reader.jpg"), annotate(img, results))
    with (out / "chars_eval.csv").open("w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0].keys()) if rows else ["image"])
        w.writeheader(); w.writerows(rows)
    summary = {
        "split": split,
        "images": n,
        "exact": exact,
        "exact_pct": round(100 * exact / max(1, n), 2),
        "cer": round(cer / max(1, n), 4),
        "valid_images": valid_n,
        "valid_exact": valid_exact,
        "valid_pct": round(100 * valid_exact / max(1, valid_n), 2),
        "valid_cer": round(valid_cer / max(1, valid_n), 4),
    }
    (out / "summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    print(f"CHARS images={n} exact={exact}/{n}={100*exact/max(1,n):.2f}% CER={cer/max(1,n):.4f}")
    print(f"VALID images={valid_n} exact={valid_exact}/{valid_n}="
          f"{100*valid_exact/max(1,valid_n):.2f}% CER={valid_cer/max(1,valid_n):.4f}")


def eval_video(reader: SaudiPlateReader, folder: Path, out: Path) -> None:
    out.mkdir(parents=True, exist_ok=True)
    for img_path in sorted(folder.glob("*.jpg")):
        img = cv2.imread(str(img_path))
        if img is None:
            continue
        results = reader.read(img)
        texts = [r.reading.latin or r.reading.raw for r in results]
        print(img_path.name, texts)
        cv2.imwrite(str(out / f"{img_path.stem}_annotated.jpg"), annotate(img, results))


def eval_plates(reader: SaudiPlateReader, data: Path, split: str, out: Path) -> None:
    out.mkdir(parents=True, exist_ok=True)
    for img_path in sorted((data / "images" / split).iterdir()):
        if img_path.suffix.lower() not in (".jpg", ".jpeg", ".png"):
            continue
        img = cv2.imread(str(img_path))
        if img is None:
            continue
        results = reader.read(img)
        print(img_path.name, [r.reading.latin or r.reading.raw for r in results])
        cv2.imwrite(str(out / f"{img_path.stem}_annotated.jpg"), annotate(img, results))


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--models", default=str(ROOT / "models" / "production"))
    ap.add_argument("--backend", default="onnx", choices=["onnx", "torch"])
    ap.add_argument("--plate-model", default=str(ROOT / "models" / "production" / "plate_det.onnx"))
    ap.add_argument("--char-model", default=str(ROOT / "models" / "production" / "char_det.onnx"))
    ap.add_argument("--char-model-alt", default="",
                    help="secondary 512 model used only when the primary reading is invalid")
    ap.add_argument("--char-strategy", default="fallback", choices=["fallback", "vote"])
    ap.add_argument("--char-early-conf", type=float, default=0.85)
    ap.add_argument("--chars", action="store_true")
    ap.add_argument("--video", action="store_true")
    ap.add_argument("--plates", action="store_true")
    ap.add_argument("--data", default=str(ROOT / "data" / "full" / "chars"))
    ap.add_argument("--plate-data", default=str(ROOT / "data" / "full" / "plate_det"))
    ap.add_argument("--split", default="test")
    ap.add_argument("--out", default=str(ROOT / "runs" / "reader_eval"))
    ap.add_argument("--plate-imgsz", type=int, default=640)
    ap.add_argument("--char-imgsz", type=int, default=640)
    ap.add_argument("--char-scales", default="640")
    ap.add_argument("--char-top-crop", type=float, default=0.0)
    args = ap.parse_args()

    scales = tuple(int(x) for x in str(args.char_scales).split(",") if x.strip())
    common = dict(
        plate_imgsz=args.plate_imgsz,
        char_imgsz=args.char_imgsz,
        assume_plate_crop=args.chars,
        char_top_crop=args.char_top_crop,
        char_scales=scales,
        char_strategy=args.char_strategy,
        char_early_conf=args.char_early_conf,
    )
    if args.char_model_alt:
        common["char_model_alt"] = args.char_model_alt
        common["char_imgsz_alt"] = 512
    if args.backend == "torch":
        reader = SaudiPlateReader.from_torch(args.plate_model, args.char_model, **common)
    elif str(args.plate_model).lower().endswith(".onnx") and str(args.char_model).lower().endswith(".onnx"):
        reader = SaudiPlateReader(args.plate_model, args.char_model, **common)
    else:
        reader = SaudiPlateReader.from_models(args.models, **common)
    out = Path(args.out)
    if args.chars:
        eval_chars(reader, Path(args.data), args.split, out / "chars")
    if args.video:
        eval_video(reader, ROOT / "samples" / "video_frames", out / "video")
    if args.plates:
        eval_plates(reader, Path(args.plate_data), args.split, out / "plates")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
