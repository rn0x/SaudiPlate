"""CLI for the Saudi plate reader.

    python -m saudi_plate.cli read image.jpg --out runs/out
    python -m saudi_plate.cli read plate_crop.jpg --assume-plate-crop
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import List

import cv2

from .reader import SaudiPlateReader, annotate


def _reader(args) -> SaudiPlateReader:
    scales = tuple(int(x) for x in str(args.char_scales).split(",") if x.strip())
    common = dict(
        plate_imgsz=args.plate_imgsz,
        char_imgsz=args.char_imgsz,
        plate_conf=args.plate_conf,
        char_conf=args.char_conf,
        assume_plate_crop=args.assume_plate_crop,
        char_top_crop=args.char_top_crop,
        char_scales=scales,
        char_strategy=args.char_strategy,
        char_early_conf=args.char_early_conf,
        threads=args.threads,
        char_tta=args.char_tta,
        fallback_plate_model=args.fallback_plate_model,
        fallback_char_model=args.fallback_char_model,
        fallback_conf_threshold=args.fallback_conf_threshold,
    )
    if args.char_model_alt:
        common["char_model_alt"] = args.char_model_alt
        common["char_imgsz_alt"] = 512
    if args.models:
        return SaudiPlateReader.from_models(args.models, **common)
    return SaudiPlateReader(args.plate_model, args.char_model, **common)


def main(argv: List[str] | None = None) -> int:
    try:
        sys.stdout.reconfigure(encoding="utf-8")
        sys.stderr.reconfigure(encoding="utf-8")
    except Exception:
        pass

    ap = argparse.ArgumentParser(prog="saudi_plate")
    sub = ap.add_subparsers(dest="cmd", required=True)

    p = sub.add_parser("read", help="read one or more images")
    p.add_argument("images", nargs="+")
    p.add_argument("--models", default="models/production")
    p.add_argument("--fast", action="store_true",
                   help="use the INT8 production models (the default)")
    p.add_argument("--fastest", action="store_true",
                   help="compatibility alias for --fast")
    p.add_argument("--plate-model", default="models/production/plate_det.onnx")
    p.add_argument("--char-model", default="models/production/char_det.onnx")
    p.add_argument("--char-model-alt", default="",
                   help="optional 512 model used when the 640 reading is uncertain")
    p.add_argument("--char-strategy", default="fallback", choices=["fallback", "vote"])
    p.add_argument("--char-early-conf", type=float, default=0.85,
                   help="accept a high-confidence primary reading without a fallback pass")
    p.add_argument("--threads", type=int, default=0,
                   help="ONNX Runtime intra-op threads (0 = default)")
    p.add_argument("--char-tta", action="store_true",
                   help="enable OCR test-time augmentation/voting")
    p.add_argument("--fallback-plate-model", default="",
                   help="optional higher-accuracy plate model used when INT8 confidence is low")
    p.add_argument("--fallback-char-model", default="",
                   help="optional higher-accuracy character model used when INT8 confidence is low")
    p.add_argument("--fallback-conf-threshold", type=float, default=0.0,
                   help="trigger the fallback when INT8 confidence is below this value")
    p.add_argument("--plate-imgsz", type=int, default=640)
    p.add_argument("--char-imgsz", type=int, default=640)
    p.add_argument("--plate-conf", type=float, default=0.30)
    p.add_argument("--char-conf", type=float, default=0.25)
    p.add_argument("--char-top-crop", type=float, default=0.0)
    p.add_argument("--char-scales", default="640", help="comma-separated character detector scales")
    p.add_argument("--assume-plate-crop", action="store_true")
    p.add_argument("--out", default="runs/read")
    p.add_argument("--json", action="store_true")
    p.add_argument("--no-save", action="store_true")

    args = ap.parse_args(argv)
    if args.cmd != "read":
        ap.print_help()
        return 2

    if args.fast or args.fastest:
        args.models = "models/production"
        args.plate_model = "models/production/plate_det.onnx"
        args.char_model = "models/production/char_det.onnx"
        args.char_model_alt = ""

    reader = _reader(args)
    out_dir = Path(args.out)
    if not args.no_save:
        out_dir.mkdir(parents=True, exist_ok=True)
    all_results = []
    for raw in args.images:
        path = Path(raw)
        image = cv2.imread(str(path))
        if image is None:
            print(f"cannot read {path}", file=sys.stderr)
            continue
        results = reader.read(image)
        item = {
            "image": str(path),
            "plates": [r.to_dict() for r in results],
        }
        all_results.append(item)
        if not args.no_save:
            vis = annotate(image, results)
            cv2.imwrite(str(out_dir / f"{path.stem}_annotated.jpg"), vis)
            for i, r in enumerate(results):
                if r.crop is not None:
                    cv2.imwrite(str(out_dir / f"{path.stem}_plate_{i}.jpg"), r.crop)
        if not args.json:
            if not results:
                print(f"{path.name}: no plate")
            for r in results:
                d = r.to_dict()
                flag = "OK " if d["valid"] else "?? "
                print(f"{path.name}: {flag}{d['latin'] or d['raw']}  arabic={d['arabic']}  conf={d['confidence']:.3f}  {d['reason']}")

    if args.json:
        print(json.dumps(all_results, ensure_ascii=False, indent=2))
    elif not args.no_save:
        print(f"outputs: {out_dir}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
