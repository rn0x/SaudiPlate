"""Read every image in a folder and print a compact table.

    python examples/batch.py data/samples/images
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

import cv2

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))

from saudi_plate.reader import SaudiPlateReader  # noqa: E402


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("images", nargs="?", default="data/samples/images")
    ap.add_argument("--models", default="models/production")
    args = ap.parse_args()

    folder = Path(args.images)
    paths = sorted(p for p in folder.rglob("*") if p.suffix.lower() in (".jpg", ".jpeg", ".png"))
    if not paths:
        raise SystemExit(f"no images under {folder}")

    reader = SaudiPlateReader.from_models(args.models)
    print(f"{'file':<24} {'reading':<12} {'conf':>6}  valid  reason")
    for path in paths:
        image = cv2.imread(str(path))
        if image is None:
            print(f"{path.name:<24} {'<unreadable>':<12}")
            continue
        results = reader.read(image)
        if not results:
            print(f"{path.name:<24} {'<no plate>':<12}")
            continue
        for result in results:
            reading = result.reading
            print(f"{path.name:<24} {reading.latin or '<empty>':<12} "
                  f"{reading.confidence:>6.3f}  {str(reading.valid):<5}  {reading.reason}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
