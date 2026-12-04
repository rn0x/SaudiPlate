"""Small geometry helpers shared by detector evaluation scripts."""
from __future__ import annotations

from pathlib import Path
from typing import Iterable


def gt_boxes(label: Path, width: int, height: int) -> list[tuple[float, float, float, float]]:
    """Read normalized YOLO boxes and return absolute xyxy boxes."""
    boxes = []
    if not label.exists():
        return boxes
    for line in label.read_text(encoding="utf-8", errors="replace").splitlines():
        parts = line.split()
        if len(parts) < 5:
            continue
        x, y, bw, bh = (float(value) for value in parts[1:5])
        boxes.append((
            (x - bw / 2) * width,
            (y - bh / 2) * height,
            (x + bw / 2) * width,
            (y + bh / 2) * height,
        ))
    return boxes


def iou(a: Iterable[float], b: Iterable[float]) -> float:
    ax1, ay1, ax2, ay2 = a
    bx1, by1, bx2, by2 = b
    ix1, iy1 = max(ax1, bx1), max(ay1, by1)
    ix2, iy2 = min(ax2, bx2), min(ay2, by2)
    iw, ih = max(0.0, ix2 - ix1), max(0.0, iy2 - iy1)
    inter = iw * ih
    area_a = max(0.0, ax2 - ax1) * max(0.0, ay2 - ay1)
    area_b = max(0.0, bx2 - bx1) * max(0.0, by2 - by1)
    return inter / max(1e-9, area_a + area_b - inter)
