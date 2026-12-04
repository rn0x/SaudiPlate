"""Validate a shipped ONNX model bundle without loading the reader.

    python scripts/validate_bundle.py --models models/production
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

import numpy as np
import onnxruntime as ort


def read_classes(path: Path) -> list[str]:
    if not path.exists():
        raise SystemExit(f"missing {path}")
    return [line.strip() for line in path.read_text(encoding="utf-8").splitlines()
            if line.strip() and not line.strip().startswith("#")]


def describe(path: Path, expected_classes: int) -> dict:
    if not path.exists():
        raise SystemExit(f"missing {path}")
    session = ort.InferenceSession(str(path), providers=["CPUExecutionProvider"])
    inputs = session.get_inputs()
    outputs = session.get_outputs()
    if len(inputs) != 1:
        raise SystemExit(f"{path}: expected 1 input, got {len(inputs)}")
    shape = inputs[0].shape
    if shape != [1, 3, 640, 640]:
        raise SystemExit(f"{path}: expected input [1,3,640,640], got {shape}")
    if not outputs:
        raise SystemExit(f"{path}: no outputs")
    out_shape = outputs[0].shape
    if len(out_shape) != 3 or out_shape[1] != 4 + expected_classes:
        raise SystemExit(
            f"{path}: expected output [1,{4 + expected_classes},N], got {out_shape}"
        )

    dummy = np.zeros((1, 3, 640, 640), dtype=np.float32)
    values = session.run(None, {inputs[0].name: dummy})
    if len(values) != 1:
        raise SystemExit(f"{path}: expected 1 output, got {len(values)}")
    if values[0].shape != tuple(out_shape):
        raise SystemExit(f"{path}: runtime shape {values[0].shape} != declared {out_shape}")
    if not np.isfinite(values[0]).all():
        raise SystemExit(f"{path}: non-finite output")

    return {
        "model": str(path),
        "input": list(shape),
        "output": list(out_shape),
        "classes": expected_classes,
        "size_mb": round(path.stat().st_size / (1024 * 1024), 2),
    }


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--models", default="models/production")
    args = ap.parse_args()

    folder = Path(args.models)
    detector_classes = read_classes(folder / "plate_classes.txt")
    char_classes = read_classes(folder / "char_classes.txt")
    if detector_classes != ["license_plate"]:
        raise SystemExit(f"expected the single detector class license_plate, got {detector_classes}")
    if len(char_classes) != 27:
        raise SystemExit(f"expected 27 character classes, got {len(char_classes)}")
    if char_classes != list("0123456789ABDEGHJKLNRSTUVXZ"):
        raise SystemExit(f"unexpected character order: {char_classes}")

    report = {
        "models_dir": str(folder),
        "detector_classes": detector_classes,
        "character_classes": char_classes,
        "plate": describe(folder / "plate_det.onnx", len(detector_classes)),
        "char": describe(folder / "char_det.onnx", len(char_classes)),
    }
    print(json.dumps(report, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
