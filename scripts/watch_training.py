"""Show live SaudiPlate training progress from Ultralytics ``progress.json`` files.

Examples
--------
    python scripts/watch_training.py
    python scripts/watch_training.py --once
    python scripts/watch_training.py --runs-dir runs/detect --interval 3

The trainer writes one ``progress.json`` per stage.  This script does not read
the raw Ultralytics log, so it stays fast and works while the training process
is running in another terminal.
"""
from __future__ import annotations

import argparse
import json
import os
import time
from datetime import datetime
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_RUNS = ROOT / "runs" / "detect"

METRIC_LABELS: List[Tuple[str, str]] = [
    ("metrics/mAP50(B)", "mAP50"),
    ("metrics/mAP50-95(B)", "mAP50-95"),
    ("metrics/precision(B)", "precision"),
    ("metrics/recall(B)", "recall"),
]


def _fmt_seconds(seconds: Optional[float]) -> str:
    if seconds is None:
        return "-"
    seconds = max(0, int(round(float(seconds))))
    h, rem = divmod(seconds, 3600)
    m, s = divmod(rem, 60)
    if h:
        return f"{h}:{m:02d}:{s:02d}"
    return f"{m}:{s:02d}"


def _fmt_metric(value: Any) -> str:
    try:
        return f"{float(value):.4f}"
    except (TypeError, ValueError):
        return "-"


def _read_json(path: Path) -> Optional[Dict[str, Any]]:
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return None


def _discover(runs_dir: Path, include_all: bool = False) -> List[Path]:
    if not runs_dir.exists():
        return []
    found = []
    for path in runs_dir.rglob("progress.json"):
        # Smoke tests are useful for a one-off check but would otherwise stay
        # in the live view forever.
        if not include_all and path.parent.name.startswith("smoke_"):
            continue
        found.append(path)
    return sorted(found, key=lambda p: p.stat().st_mtime, reverse=True)


def _age_text(updated_at: str) -> str:
    if not updated_at:
        return ""
    try:
        then = datetime.strptime(updated_at, "%Y-%m-%dT%H:%M:%S")
        delta = max(0, int((datetime.now() - then).total_seconds()))
        return f"{delta}s ago"
    except ValueError:
        return ""


def _render_one(path: Path) -> List[str]:
    state = _read_json(path)
    run_name = path.parent.name
    if not state:
        return [f"{run_name}: waiting for progress.json"]
    epoch = int(state.get("epoch") or 0)
    total = int(state.get("total_epochs") or 0)
    elapsed = _fmt_seconds(state.get("elapsed_seconds"))
    per_epoch = _fmt_seconds(state.get("seconds_per_epoch"))
    eta = _fmt_seconds(state.get("eta_seconds"))
    pct = (100.0 * epoch / total) if total else 0.0
    age = _age_text(str(state.get("updated_at") or ""))

    lines = [
        f"{run_name}",
        f"  epoch    {epoch}/{total}  ({pct:5.1f}%)",
        f"  elapsed  {elapsed}   {per_epoch}/epoch   ETA {eta}",
    ]
    metrics = state.get("metrics") or {}
    if isinstance(metrics, dict):
        shown = []
        for key, label in METRIC_LABELS:
            if key in metrics:
                shown.append(f"{label} {_fmt_metric(metrics[key])}")
        if shown:
            lines.append("  " + "  |  ".join(shown))
    if age:
        lines.append(f"  updated  {age}")
    return lines


def render(runs_dir: Path, include_all: bool = False) -> str:
    paths = _discover(runs_dir, include_all=include_all)
    if not paths:
        return (
            f"No progress.json found under {runs_dir}\n"
            "Start training with:\n"
            "  python scripts/train.py --stage all --device 0"
        )
    blocks = ["\n".join(_render_one(p)) for p in paths]
    return ("\n" + "-" * 68 + "\n").join(blocks)


def parse_args() -> argparse.Namespace:
    ap = argparse.ArgumentParser()
    ap.add_argument("--runs-dir", default=str(DEFAULT_RUNS))
    ap.add_argument("--interval", type=float, default=5.0)
    ap.add_argument("--once", action="store_true")
    ap.add_argument("--all", action="store_true",
                    help="also show smoke_* runs")
    return ap.parse_args()


def main() -> int:
    args = parse_args()
    runs_dir = Path(args.runs_dir)
    try:
        while True:
            text = render(runs_dir, include_all=args.all)
            if os.name == "nt":
                os.system("cls")
            else:
                print("\033[2J\033[H", end="")
            print("SaudiPlate training progress")
            print("=" * 68)
            print(text)
            print()
            print(f"watching: {runs_dir}   (Ctrl+C to stop)")
            if args.once:
                return 0
            time.sleep(max(0.5, args.interval))
    except KeyboardInterrupt:
        return 0


if __name__ == "__main__":
    raise SystemExit(main())
