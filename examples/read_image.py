"""Read one image with the production bundle.

    python examples/read_image.py data/samples/images/sample_03.jpg
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import cv2

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))

from saudi_plate.reader import SaudiPlateReader  # noqa: E402


def _utf8_output() -> None:
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8")
        except (AttributeError, OSError):
            pass


def main() -> int:
    _utf8_output()
    ap = argparse.ArgumentParser()
    ap.add_argument("image")
    ap.add_argument("--models", default="models/production")
    ap.add_argument("--json", action="store_true")
    args = ap.parse_args()

    image = cv2.imread(args.image)
    if image is None:
        raise SystemExit(f"cannot read {args.image}")

    reader = SaudiPlateReader.from_models(args.models)
    results = reader.read(image)
    payload = {
        "image": args.image,
        "plates": [result.to_dict() for result in results],
    }
    if args.json:
        print(json.dumps(payload, indent=2, ensure_ascii=False))
    else:
        print(json.dumps(payload, indent=2, ensure_ascii=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
