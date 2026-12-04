"""Process a video with the Saudi plate reader and write an annotated MP4.

    python scripts/process_video.py --input samples/demo.mp4 --output runs/demo.mp4 --every 3

The reader is ONNX-only, so this runs on CPU without PyTorch.  A short temporal
vote keeps the on-screen reading stable across frames.
"""
from __future__ import annotations

import argparse
import collections
import sys
import time
from pathlib import Path

import cv2

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))

from saudi_plate.reader import SaudiPlateReader, annotate  # noqa: E402


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--input", required=True)
    ap.add_argument("--output", default=str(ROOT / "runs" / "video_annotated.mp4"))
    ap.add_argument("--models", default=str(ROOT / "models" / "production"))
    ap.add_argument("--every", type=int, default=1, help="process every N-th frame")
    ap.add_argument("--max-frames", type=int, default=0, help="0 = all")
    ap.add_argument("--char-scales", default="640")
    ap.add_argument("--no-tta", action="store_true", help="disable multi-scale voting")
    ap.add_argument("--plate-imgsz", type=int, default=640)
    ap.add_argument("--char-imgsz", type=int, default=640)
    ap.add_argument("--all-plates", action="store_true",
                    help="draw every detected plate instead of only the best one")
    args = ap.parse_args()

    cap = cv2.VideoCapture(args.input)
    if not cap.isOpened():
        raise SystemExit(f"cannot open {args.input}")
    fps = cap.get(cv2.CAP_PROP_FPS) or 25.0
    width = int(cap.get(cv2.CAP_PROP_FRAME_WIDTH))
    height = int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT))
    total = int(cap.get(cv2.CAP_PROP_FRAME_COUNT))
    out_path = Path(args.output)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    writer = cv2.VideoWriter(str(out_path), cv2.VideoWriter_fourcc(*"mp4v"),
                             max(1.0, fps / max(1, args.every)), (width, height))

    scales = (args.char_imgsz,) if args.no_tta else tuple(
        int(x) for x in str(args.char_scales).split(",") if x.strip()
    )
    reader = SaudiPlateReader.from_models(
        args.models, plate_imgsz=args.plate_imgsz, char_imgsz=args.char_imgsz,
        char_scales=scales,
    )

    history: collections.deque[str] = collections.deque(maxlen=15)
    idx = 0
    processed = 0
    t0 = time.perf_counter()
    while True:
        ok, frame = cap.read()
        if not ok:
            break
        idx += 1
        if args.max_frames and idx > args.max_frames:
            break
        if (idx - 1) % max(1, args.every) != 0:
            continue
        results = reader.read(frame)
        # The best result drives the temporal vote; background cars should not
        # pollute the stable reading.  Use --all-plates to draw every detection.
        top = results[0] if results else None
        if top is not None and top.reading.valid and top.reading.latin:
            history.append(top.reading.latin)
        stable = ""
        if history:
            stable = collections.Counter(history).most_common(1)[0][0]
        out = annotate(frame, results if args.all_plates else results[:1])
        if stable:
            cv2.rectangle(out, (10, 10), (330, 48), (15, 15, 15), -1)
            cv2.putText(out, f"STABLE: {stable}", (20, 38), cv2.FONT_HERSHEY_SIMPLEX,
                        0.8, (60, 220, 60), 2, cv2.LINE_AA)
        writer.write(out)
        processed += 1
        if processed % 10 == 0:
            elapsed = time.perf_counter() - t0
            print(f"frame {idx}/{total or '?'}  processed={processed}  "
                  f"{processed/max(1e-9, elapsed):.2f} fps", flush=True)

    cap.release()
    writer.release()
    print(f"done: {out_path}  processed={processed} frames")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
