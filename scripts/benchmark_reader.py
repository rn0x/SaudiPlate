#!/usr/bin/env python3
"""Measure full SaudiPlateReader latency on a Linux board, including parsing."""
from __future__ import annotations

import argparse
import json
import statistics
import sys
import threading
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))

import cv2  # noqa: E402

from saudi_plate.reader import SaudiPlateReader  # noqa: E402


def stats(values: list[float]) -> dict:
    values = sorted(values)
    return {
        "mean_ms": round(1000 * statistics.mean(values), 2),
        "median_ms": round(1000 * statistics.median(values), 2),
        "p95_ms": round(1000 * values[min(len(values) - 1, int(len(values) * 0.95))], 2),
        "min_ms": round(1000 * min(values), 2),
        "max_ms": round(1000 * max(values), 2),
        "fps": round(1.0 / max(1e-9, statistics.mean(values)), 2),
    }


def read_temp() -> float | None:
    for zone in sorted(Path("/sys/class/thermal").glob("thermal_zone*")):
        try:
            kind = (zone / "type").read_text(encoding="utf-8").strip().lower()
        except OSError:
            continue
        if "cpu" in kind or "soc" in kind:
            try:
                return int((zone / "temp").read_text(encoding="utf-8").strip()) / 1000.0
            except (OSError, ValueError):
                return None
    return None


def read_freq_mhz() -> float | None:
    paths = sorted(Path("/sys/devices/system/cpu/cpufreq").glob("policy*/scaling_cur_freq"))
    vals = []
    for path in paths:
        try:
            vals.append(int(path.read_text(encoding="utf-8").strip()) / 1000.0)
        except (OSError, ValueError):
            pass
    return round(statistics.mean(vals), 1) if vals else None


class Monitor(threading.Thread):
    def __init__(self) -> None:
        super().__init__(daemon=True)
        self.stop_event = threading.Event()
        self.temps: list[float] = []
        self.freqs: list[float] = []

    def run(self) -> None:
        while not self.stop_event.is_set():
            temp = read_temp()
            if temp is not None:
                self.temps.append(temp)
            freq = read_freq_mhz()
            if freq is not None:
                self.freqs.append(freq)
            self.stop_event.wait(0.5)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--models", required=True)
    ap.add_argument("--images", default=str(ROOT / "data" / "benchmark30"))
    ap.add_argument("--n", type=int, default=30)
    ap.add_argument("--warmup", type=int, default=2)
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--out", default="")
    args = ap.parse_args()

    paths = sorted(
        p for p in Path(args.images).iterdir()
        if p.suffix.lower() in {".jpg", ".jpeg", ".png", ".bmp", ".webp"}
    )
    images = [im for p in paths if (im := cv2.imread(str(p))) is not None]
    if not images:
        raise SystemExit("no readable images")

    before_temp = read_temp()
    before_freq = read_freq_mhz()
    reader = SaudiPlateReader.from_models(
        args.models, threads=args.threads, providers=["CPUExecutionProvider"]
    )
    for _ in range(max(1, args.warmup)):
        reader.read(images[0])

    monitor = Monitor()
    monitor.start()
    times: list[float] = []
    plate_counts: list[int] = []
    try:
        for i in range(args.n):
            image = images[i % len(images)]
            t0 = time.perf_counter()
            results = reader.read(image)
            times.append(time.perf_counter() - t0)
            plate_counts.append(len(results))
    finally:
        monitor.stop_event.set()
        monitor.join(timeout=2)
    after_temp = read_temp()
    after_freq = read_freq_mhz()

    result = {
        "models": args.models,
        "threads": args.threads,
        "images": len(images),
        "n": args.n,
        "warmup": args.warmup,
        "full_reader": stats(times),
        "plates_per_image": round(statistics.mean(plate_counts), 2),
        "thermal_before_c": round(before_temp, 2) if before_temp is not None else None,
        "thermal_after_c": round(after_temp, 2) if after_temp is not None else None,
        "thermal_max_c": round(max(monitor.temps), 2) if monitor.temps else None,
        "freq_before_mhz": before_freq,
        "freq_after_mhz": after_freq,
        "freq_min_mhz": round(min(monitor.freqs), 1) if monitor.freqs else None,
        "freq_max_mhz": round(max(monitor.freqs), 1) if monitor.freqs else None,
    }
    text = json.dumps(result, indent=2)
    if args.out:
        out = Path(args.out)
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_text(text + "\n", encoding="utf-8")
    print(text)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
