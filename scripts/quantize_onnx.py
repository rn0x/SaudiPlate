"""Quantize a fixed-shape YOLO ONNX model for CPU deployment.

Dynamic INT8 quantization needs no calibration data but is very slow on CPU for
convolution models (ORT falls back to ConvInteger).  Static quantization needs a
representative calibration set and is the deployment path.

Important: a YOLOv8 export ends in ``Concat(box_coords, class_scores)``.  A
single activation scale for that Concat destroys the 0..1 class scores (they
collapse to the zero point) while the 0..imgsz box coordinates survive.  Pass
``--exclude-output-concat`` so the final Concat stays in float; both branches
are then dequantized with their own scale before the Concat.

    python scripts/quantize_onnx.py --input models/accuracy/plate_det.onnx \
        --output models/production/plate_det.onnx --mode static \
        --calib data/full/plate_det/images/train \
        --per-channel --exclude-output-concat

The output keeps the same input/output names and shapes, so the reader can load
it without code changes.
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))

from saudi_plate.detector import letterbox  # noqa: E402


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--input", required=True)
    ap.add_argument("--output", required=True)
    ap.add_argument("--mode", choices=["dynamic", "static"], default="dynamic")
    ap.add_argument("--format", choices=["qdq", "qoperator"], default="qoperator",
                    help="static quantization format; qoperator is usually faster on CPU")
    ap.add_argument("--calib-method", choices=["minmax", "entropy", "percentile"],
                    default="minmax", help="activation calibration method")
    ap.add_argument("--per-channel", action="store_true",
                    help="per-channel weight quantization")
    ap.add_argument("--calib", default="",
                    help="optional calibration folder for static quantization")
    ap.add_argument("--calib-limit", type=int, default=0,
                    help="maximum number of calibration images (0 = all)")
    ap.add_argument("--exclude", action="append", default=[],
                    help="node name to keep in float; repeatable")
    ap.add_argument("--exclude-prefix", action="append", default=[],
                    help="keep every node whose name starts with this prefix in "
                         "float (e.g. /model.22/ for the YOLO detection head); "
                         "repeatable")
    ap.add_argument("--exclude-output-concat", action="store_true",
                    help="keep the Concat feeding the graph output in float "
                         "(fixes YOLOv8 class scores collapsing to zero)")
    ap.add_argument("--percentile", type=float, default=99.99)
    args = ap.parse_args()

    src = Path(args.input)
    if not src.is_absolute():
        src = ROOT / src
    dst = Path(args.output)
    if not dst.is_absolute():
        dst = ROOT / dst
    if not src.exists():
        raise SystemExit(f"missing input: {src}")
    dst.parent.mkdir(parents=True, exist_ok=True)

    if args.mode == "dynamic":
        from onnxruntime.quantization import QuantType, quantize_dynamic

        quantize_dynamic(
            str(src),
            str(dst),
            weight_type=QuantType.QInt8,
            per_channel=bool(args.per_channel),
        )
    else:
        from onnxruntime.quantization import (
            CalibrationDataReader,
            CalibrationMethod,
            QuantFormat,
            QuantType,
            quantize_static,
        )

        if not args.calib:
            raise SystemExit("static quantization needs --calib")
        calib_dir = Path(args.calib)
        if not calib_dir.is_absolute():
            calib_dir = ROOT / calib_dir
        images = sorted(p for p in calib_dir.rglob("*")
                        if p.suffix.lower() in (".jpg", ".jpeg", ".png"))
        if args.calib_limit > 0 and len(images) > args.calib_limit:
            # Evenly spaced sample so the calibration set covers all sources
            # (real / mined / synthetic) instead of only the first folder.
            step = len(images) / float(args.calib_limit)
            images = [images[int(i * step)] for i in range(args.calib_limit)]
        if not images:
            raise SystemExit(f"no calibration images in {calib_dir}")

        import cv2
        import numpy as np
        import onnx
        import onnxruntime as ort

        session = ort.InferenceSession(str(src), providers=["CPUExecutionProvider"])
        inp = session.get_inputs()[0]
        input_name = inp.name
        shape = inp.shape
        if any(isinstance(v, str) for v in shape):
            raise SystemExit("static quantization needs a fixed-shape ONNX model")
        h, w = int(shape[2]), int(shape[3])

        nodes_to_exclude = list(args.exclude)
        model = onnx.load(str(src))
        if args.exclude_prefix:
            prefixed = [node.name for node in model.graph.node
                        if any(node.name.startswith(p) for p in args.exclude_prefix)]
            if not prefixed:
                raise SystemExit("--exclude-prefix matched no nodes")
            nodes_to_exclude.extend(prefixed)
        if args.exclude_output_concat:
            output_names = {o.name for o in model.graph.output}
            output_concat = [node.name for node in model.graph.node
                             if node.op_type == "Concat"
                             and any(o in output_names for o in node.output)]
            if not output_concat:
                raise SystemExit("--exclude-output-concat: no output Concat found")
            nodes_to_exclude.extend(output_concat)
        nodes_to_exclude = sorted(set(nodes_to_exclude))
        if nodes_to_exclude:
            print(f"keeping {len(nodes_to_exclude)} node(s) in float")

        class _Reader(CalibrationDataReader):
            def __init__(self) -> None:
                self._it = iter(images)

            def get_next(self):
                for path in self._it:
                    img = cv2.imread(str(path))
                    if img is None:
                        continue
                    # Match inference preprocessing: letterbox, not a plain resize.
                    img, _, _ = letterbox(img, max(h, w))
                    blob = cv2.dnn.blobFromImage(
                        img, 1.0 / 255.0, (w, h), swapRB=True, crop=False
                    )
                    return {input_name: blob.astype(np.float32)}
                return None

        quant_format = (QuantFormat.QOperator if args.format == "qoperator"
                        else QuantFormat.QDQ)
        calib_method = {
            "minmax": CalibrationMethod.MinMax,
            "entropy": CalibrationMethod.Entropy,
            "percentile": CalibrationMethod.Percentile,
        }[args.calib_method]
        quantize_static(
            str(src),
            str(dst),
            _Reader(),
            quant_format=quant_format,
            per_channel=bool(args.per_channel),
            weight_type=QuantType.QInt8,
            activation_type=QuantType.QUInt8,
            calibrate_method=calib_method,
            nodes_to_exclude=nodes_to_exclude,
            extra_options=({"Percentile": args.percentile}
                           if args.calib_method == "percentile" else None),
        )

    src_mb = src.stat().st_size / (1024 * 1024)
    dst_mb = dst.stat().st_size / (1024 * 1024)
    print(f"quantized {src} -> {dst}")
    print(f"size: {src_mb:.1f} MB -> {dst_mb:.1f} MB")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
