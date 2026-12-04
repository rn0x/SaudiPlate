"""Build the README video example from a real street clip.

The source video is decoded with OpenCV. Every ``--every`` frame is read with
the production bundle, plate boxes are drawn, and the annotated sequence is
written as a compact GIF plus a contact sheet and a JSON summary.

    python scripts/make_video_example.py --input data/samples/video/street_clip.mp4
"""
from __future__ import annotations

import argparse
import json
import math
import sys
from pathlib import Path

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))

from saudi_plate.reader import SaudiPlateReader  # noqa: E402


def _font(size: int) -> ImageFont.FreeTypeFont | ImageFont.ImageFont:
    for name in ("arialbd.ttf", "DejaVuSans-Bold.ttf", "DejaVuSans.ttf"):
        for path in (Path(r"C:\Windows\Fonts") / name, Path(name)):
            try:
                return ImageFont.truetype(str(path), size)
            except OSError:
                pass
    return ImageFont.load_default()


def draw_results(image: np.ndarray, results, scale: float) -> np.ndarray:
    """Draw plate boxes and readable labels after the frame has been resized."""
    out = image.copy()
    font_scale = max(0.55, image.shape[1] / 1500.0)
    thickness = max(1, round(image.shape[1] / 900))
    for result in results:
        if result.plate_box is None:
            continue
        x1, y1, x2, y2 = [int(round(v * scale)) for v in result.plate_box.as_tuple()]
        color = (60, 220, 60) if result.reading.valid else (60, 160, 255)
        cv2.rectangle(out, (x1, y1), (x2, y2), color, thickness + 1, cv2.LINE_AA)
        text = (result.reading.latin or result.reading.raw or "?") + f"  {result.reading.confidence:.2f}"
        if not result.reading.valid:
            text += "  invalid"
        (tw, th), _ = cv2.getTextSize(text, cv2.FONT_HERSHEY_SIMPLEX, font_scale, thickness)
        top = max(0, y1 - th - 10)
        cv2.rectangle(out, (x1, top), (min(out.shape[1] - 1, x1 + tw + 8), y1), color, -1)
        cv2.putText(out, text, (x1 + 4, max(th + 2, y1 - 6)), cv2.FONT_HERSHEY_SIMPLEX,
                    font_scale, (15, 15, 15), thickness, cv2.LINE_AA)
    return out


def add_hud(image: np.ndarray, t: float, count: int) -> np.ndarray:
    out = image.copy()
    text = f"SaudiPlate  {t:04.1f}s  plates={count}"
    font_scale = max(0.55, image.shape[1] / 1500.0)
    (tw, th), _ = cv2.getTextSize(text, cv2.FONT_HERSHEY_SIMPLEX, font_scale, 2)
    overlay = out.copy()
    cv2.rectangle(overlay, (12, 12), (12 + tw + 18, 12 + th + 18), (15, 15, 15), -1)
    out = cv2.addWeighted(overlay, 0.72, out, 0.28, 0)
    cv2.putText(out, text, (21, 12 + th + 8), cv2.FONT_HERSHEY_SIMPLEX, font_scale,
                (245, 245, 245), max(1, round(image.shape[1] / 900)), cv2.LINE_AA)
    return out


def make_contact_sheet(entries: list[dict], width: int, output: Path) -> None:
    if not entries:
        return
    panel_w = width
    header_h = 34
    gap = 16
    panels = []
    for entry in entries:
        frame = entry["image"]
        h, w = frame.shape[:2]
        panel_h = int(h * panel_w / w)
        panel = cv2.resize(frame, (panel_w, panel_h), interpolation=cv2.INTER_AREA)
        panel = cv2.cvtColor(panel, cv2.COLOR_BGR2RGB)
        panels.append((Image.fromarray(panel), panel_h, entry))

    cols = 2
    rows = math.ceil(len(panels) / cols)
    cell_h = max(p[1] for p in panels) + header_h
    canvas = Image.new("RGB", (cols * panel_w + (cols + 1) * gap, rows * cell_h + (rows + 1) * gap),
                       (245, 245, 245))
    draw = ImageDraw.Draw(canvas)
    title_font = _font(20)
    for index, (panel, panel_h, entry) in enumerate(panels):
        row, col = divmod(index, cols)
        x = gap + col * (panel_w + gap)
        y = gap + row * (cell_h + gap)
        draw.rectangle((x, y, x + panel_w, y + header_h), fill=(24, 30, 38))
        readings = entry["readings"]
        label = f"t={entry['time']:.1f}s"
        if readings:
            label += "  " + " · ".join(
                f"{item['latin'] or '?'} {item['confidence']:.2f}" for item in readings
            )
        else:
            label += "  no plate detected"
        draw.text((x + 10, y + 6), label, font=title_font, fill=(245, 245, 245))
        canvas.paste(panel, (x, y + header_h))
        draw.rectangle((x, y, x + panel_w, y + panel_h + header_h), outline=(190, 195, 200), width=1)
    output.parent.mkdir(parents=True, exist_ok=True)
    canvas.save(output, quality=92, optimize=True)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", default=str(ROOT / "data" / "samples" / "video" / "street_clip.mp4"))
    parser.add_argument("--models", default=str(ROOT / "models" / "production"))
    parser.add_argument("--gif", default=str(ROOT / "docs" / "assets" / "video_example.gif"))
    parser.add_argument("--contact", default=str(ROOT / "docs" / "assets" / "video_example.jpg"))
    parser.add_argument("--json", default=str(ROOT / "docs" / "assets" / "video_example.json"))
    parser.add_argument("--every", type=int, default=7, help="process every N-th source frame")
    parser.add_argument("--gif-width", type=int, default=600)
    parser.add_argument("--gif-colors", type=int, default=96, choices=(32, 64, 96, 128, 256))
    parser.add_argument("--contact-width", type=int, default=720)
    parser.add_argument("--crop-bottom", type=int, default=28,
                        help="trim browser/player controls from the bottom of the source")
    parser.add_argument("--contact-times", default="4,5,9,10",
                        help="comma-separated seconds for the four contact-sheet panels")
    parser.add_argument("--max-frames", type=int, default=0)
    args = parser.parse_args()

    source = Path(args.input)
    if not source.is_absolute():
        source = (ROOT / source).resolve()
    if not source.is_file():
        raise SystemExit(f"cannot find {source}")

    capture = cv2.VideoCapture(str(source))
    if not capture.isOpened():
        raise SystemExit(f"cannot open {source}")
    width = int(capture.get(cv2.CAP_PROP_FRAME_WIDTH))
    source_height = int(capture.get(cv2.CAP_PROP_FRAME_HEIGHT))
    crop_bottom = max(0, min(args.crop_bottom, source_height - 1))
    height = source_height - crop_bottom
    fps = capture.get(cv2.CAP_PROP_FPS) or 30.0
    total = int(capture.get(cv2.CAP_PROP_FRAME_COUNT))
    if args.max_frames:
        total = min(total, args.max_frames)

    reader = SaudiPlateReader.from_models(args.models)
    every = max(1, args.every)
    frames: list[Image.Image] = []
    records: list[dict] = []
    key_candidates: dict[float, dict] = {}
    key_times = sorted({float(item) for item in args.contact_times.split(",") if item.strip()})

    index = 0
    while index < total:
        ok, frame = capture.read()
        if not ok:
            break
        if crop_bottom:
            frame = frame[:height, :]
        if index % every:
            index += 1
            continue
        t = index / fps
        results = reader.read(frame)
        scale = args.gif_width / width
        annotated = draw_results(frame, results, scale)
        small = cv2.resize(annotated, (args.gif_width, int(height * scale)),
                           interpolation=cv2.INTER_AREA)
        small = add_hud(small, t, len(results))
        frames.append(Image.fromarray(cv2.cvtColor(small, cv2.COLOR_BGR2RGB)).convert(
            "P", palette=Image.ADAPTIVE, colors=args.gif_colors
        ))
        readings = [
            {
                "latin": result.reading.latin,
                "valid": bool(result.reading.valid),
                "confidence": round(float(result.reading.confidence), 4),
                "bbox": [round(float(v), 2) for v in result.plate_box.as_tuple()]
                if result.plate_box is not None else None,
            }
            for result in results
        ]
        records.append({"time": round(t, 3), "readings": readings})
        for key in key_times:
            if key not in key_candidates or abs(t - key) < abs(key_candidates[key]["time"] - key):
                full = draw_results(frame, results, 1.0)
                key_candidates[key] = {"time": t, "image": full, "readings": readings}
        if index % (every * 30) == 0:
            print(f"processed {index}/{total} frames")
        index += 1
    capture.release()

    if not frames:
        raise SystemExit("no frames were decoded")

    gif_path = Path(args.gif)
    gif_path.parent.mkdir(parents=True, exist_ok=True)
    delay = max(20, int(round(1000.0 * every / fps)))
    frames[0].save(gif_path, save_all=True, append_images=frames[1:], duration=delay,
                   loop=0, optimize=True, disposal=2)

    contact_entries = []
    for key in key_times:
        candidate = key_candidates.get(key)
        if candidate is not None:
            contact_entries.append(candidate)
    make_contact_sheet(contact_entries, args.contact_width, Path(args.contact))

    per_second: dict[int, dict] = {}
    for record in records:
        second = int(round(record["time"]))
        previous = per_second.get(second)
        if previous is None or abs(record["time"] - second) < abs(previous["time"] - second):
            per_second[second] = record
    summary = {
        "source": str(source.relative_to(ROOT)) if source.is_relative_to(ROOT) else source.name,
        "width": width,
        "height": height,
        "fps": round(float(fps), 3),
        "duration_s": round(total / fps, 3),
        "processed_every": every,
        "processed_frames": len(records),
        "frames_with_plate": sum(1 for record in records if record["readings"]),
        "gif": str(gif_path.relative_to(ROOT)) if gif_path.is_relative_to(ROOT) else gif_path.name,
        "per_second": [per_second[key] for key in sorted(per_second)],
        "contact_frames": [
            {key: value for key, value in entry.items() if key != "image"}
            for entry in contact_entries
        ],
    }
    json_path = Path(args.json)
    json_path.parent.mkdir(parents=True, exist_ok=True)
    json_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")

    print(f"wrote {gif_path} ({gif_path.stat().st_size / 1_048_576:.1f} MB, {len(frames)} frames)")
    print(f"wrote {args.contact}")
    print(f"wrote {json_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
