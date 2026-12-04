"""Read a video, draw the first detected plate per frame, and write an MP4.

    python examples/video.py --input video.mp4 --output runs/demo.mp4 --every 2
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

import cv2

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))

from saudi_plate.reader import SaudiPlateReader, annotate  # noqa: E402


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--input", required=True)
    ap.add_argument("--output", default="runs/video_demo.mp4")
    ap.add_argument("--models", default="models/production")
    ap.add_argument("--every", type=int, default=1, help="process every N-th frame")
    ap.add_argument("--max-frames", type=int, default=0, help="0 = all")
    args = ap.parse_args()

    capture = cv2.VideoCapture(args.input)
    if not capture.isOpened():
        raise SystemExit(f"cannot open {args.input}")
    fps = capture.get(cv2.CAP_PROP_FPS) or 25.0
    width = int(capture.get(cv2.CAP_PROP_FRAME_WIDTH))
    height = int(capture.get(cv2.CAP_PROP_FRAME_HEIGHT))

    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    writer = cv2.VideoWriter(str(output), cv2.VideoWriter_fourcc(*"mp4v"), fps, (width, height))
    reader = SaudiPlateReader.from_models(args.models)

    frame_index = 0
    written = 0
    while True:
        ok, frame = capture.read()
        if not ok:
            break
        if frame_index % max(1, args.every) == 0:
            results = reader.read(frame)
            writer.write(annotate(frame, results))
            written += 1
        else:
            writer.write(frame)
        frame_index += 1
        if args.max_frames and frame_index >= args.max_frames:
            break

    capture.release()
    writer.release()
    print(f"wrote {output} ({written} processed frames of {frame_index})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
