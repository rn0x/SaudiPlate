"""Train the SaudiPlate plate detector and character detector.

Examples
--------
Train the detector and reader (two stages, one process):

    python scripts/train.py --stage all --device 0

Train only the detector:

    python scripts/train.py --stage detector --device 0

Train only the character detector:

    python scripts/train.py --stage chars --device 0

The script writes ``progress.json`` inside each run directory. Use
``scripts/watch_training.py`` in another terminal to see epoch, ETA, and
metrics without reading the raw Ultralytics log.
"""
from __future__ import annotations

import argparse
import json
import shutil
import time
from pathlib import Path
from typing import Any, Dict, Optional

import yaml

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_DATA = ROOT / "data" / "full"
DEFAULT_MODELS = ROOT / "models" / "training"


def _json_safe(value: Any) -> Any:
    if isinstance(value, (str, int, float, bool)) or value is None:
        return value
    if isinstance(value, dict):
        return {str(k): _json_safe(v) for k, v in value.items()}
    if isinstance(value, (list, tuple)):
        return [_json_safe(v) for v in value]
    try:
        return float(value)
    except Exception:
        return str(value)


def _make_progress_callback(total_epochs: int, started: float):
    def callback(trainer) -> None:
        epoch = int(getattr(trainer, "epoch", 0)) + 1
        elapsed = max(1e-6, time.time() - started)
        per_epoch = elapsed / max(1, epoch)
        remaining = max(0, total_epochs - epoch)
        metrics = getattr(trainer, "metrics", {}) or {}
        state: Dict[str, Any] = {
            "epoch": epoch,
            "total_epochs": total_epochs,
            "elapsed_seconds": round(elapsed, 1),
            "seconds_per_epoch": round(per_epoch, 1),
            "eta_seconds": round(per_epoch * remaining, 1),
            "metrics": _json_safe(metrics),
            "updated_at": time.strftime("%Y-%m-%dT%H:%M:%S"),
        }
        save_dir = Path(getattr(trainer, "save_dir", "."))
        try:
            save_dir.mkdir(parents=True, exist_ok=True)
            (save_dir / "progress.json").write_text(
                json.dumps(state, indent=2, ensure_ascii=False), encoding="utf-8"
            )
        except Exception:
            pass

    return callback


def train_yolo(
    *,
    data: Path,
    model_name: str,
    project: Path,
    name: str,
    epochs: int,
    imgsz: int,
    batch: int,
    device: str,
    workers: int,
    patience: int,
    resume: bool,
    no_export: bool,
    out_pt: Path,
    out_onnx: Optional[Path],
    char_mode: bool,
) -> Dict[str, Any]:
    from ultralytics import YOLO

    started = time.time()
    model = YOLO(model_name)
    # on_fit_epoch_end runs after validation, so progress.json contains the
    # epoch's real mAP/precision/recall values instead of the pre-validation
    # zeros from on_train_epoch_end.
    model.add_callback("on_fit_epoch_end", _make_progress_callback(epochs, started))

    # Resolve the dataset root from the YAML location, not from the process
    # working directory. This keeps training runnable from any shell.
    data_cfg = yaml.safe_load(data.read_text(encoding="utf-8"))
    data_cfg["path"] = str(data.resolve().parent)

    common = dict(
        data=data_cfg,
        epochs=epochs,
        imgsz=imgsz,
        batch=batch,
        device=device,
        workers=workers,
        project=str(project),
        name=name,
        exist_ok=True,
        pretrained=True,
        optimizer="AdamW",
        lr0=0.001,
        lrf=0.01,
        cos_lr=True,
        warmup_epochs=3,
        weight_decay=0.0005,
        patience=patience,
        amp=True,
        seed=42,
        deterministic=False,
        cache=False,
        plots=True,
        save=True,
        save_period=5,
        val=True,
        # Text-safe augmentation. Never flip horizontally.
        hsv_h=0.015,
        hsv_s=0.6,
        hsv_v=0.4,
        degrees=8.0 if char_mode else 10.0,
        translate=0.10 if char_mode else 0.12,
        scale=0.45 if char_mode else 0.55,
        shear=1.5 if char_mode else 2.0,
        perspective=0.0004 if char_mode else 0.0005,
        flipud=0.0,
        fliplr=0.0,
        mosaic=0.8 if char_mode else 1.0,
        mixup=0.10,
        copy_paste=0.10,
        erasing=0.40,
        close_mosaic=10,
        resume=resume,
    )
    results = model.train(**common)
    print("TRAIN RESULTS", results, flush=True)

    best = project / name / "weights" / "best.pt"
    if not best.exists():
        raise RuntimeError(f"best.pt not found: {best}")
    out_pt.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(best, out_pt)
    print(f"Saved PyTorch model: {out_pt}", flush=True)

    test_metrics: Dict[str, Any] = {}
    try:
        metrics = YOLO(str(best)).val(
            data=str(data), split="test", imgsz=imgsz, batch=batch, device=device
        )
        test_metrics = _json_safe(metrics.results_dict)
        print("TEST METRICS", test_metrics, flush=True)
    except Exception as exc:
        print(f"test validation failed: {exc}", flush=True)

    onnx_path = None
    if not no_export and out_onnx is not None:
        try:
            exported = YOLO(str(best)).export(
                format="onnx", imgsz=imgsz, opset=12, simplify=True, dynamic=False
            )
            onnx_path = Path(exported)
            out_onnx.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(onnx_path, out_onnx)
            print(f"Saved ONNX model: {out_onnx}", flush=True)
        except Exception as exc:
            print(f"ONNX export failed: {exc}", flush=True)

    return {
        "best_pt": str(out_pt),
        "best_onnx": str(out_onnx) if out_onnx and out_onnx.exists() else None,
        "test_metrics": test_metrics,
        "elapsed_seconds": round(time.time() - started, 1),
    }


def parse_args() -> argparse.Namespace:
    ap = argparse.ArgumentParser()
    ap.add_argument("--stage", choices=("detector", "chars", "all"), default="all")
    ap.add_argument("--data-root", default=str(DEFAULT_DATA))
    ap.add_argument("--models-dir", default=str(DEFAULT_MODELS))
    ap.add_argument("--model", default=str(DEFAULT_MODELS / "yolov8n.pt"))
    ap.add_argument("--char-model", default=str(DEFAULT_MODELS / "char_detector.pt"))
    ap.add_argument("--epochs", type=int, default=20)
    ap.add_argument("--char-epochs", type=int, default=25)
    ap.add_argument("--imgsz", type=int, default=640)
    ap.add_argument("--char-imgsz", type=int, default=640)
    ap.add_argument("--batch", type=int, default=4)
    ap.add_argument("--char-batch", type=int, default=4)
    ap.add_argument("--device", default="0")
    ap.add_argument("--workers", type=int, default=2)
    ap.add_argument("--patience", type=int, default=8)
    ap.add_argument("--char-patience", type=int, default=10)
    ap.add_argument("--det-name", default="saudiplate_det")
    ap.add_argument("--char-name", default="saudiplate_chars")
    ap.add_argument("--resume", action="store_true")
    ap.add_argument("--no-export", action="store_true")
    return ap.parse_args()


def main() -> int:
    args = parse_args()
    data_root = Path(args.data_root)
    models_dir = Path(args.models_dir)
    project = ROOT / "runs" / "detect"
    summary: Dict[str, Any] = {"stages": {}}

    det_yaml = data_root / "plate_det" / "data.yaml"
    char_yaml = data_root / "chars" / "data.yaml"
    if args.stage in ("detector", "all"):
        if not det_yaml.exists():
            raise SystemExit(f"detector dataset missing: {det_yaml}")
        print("=== Stage 1/2: plate detector ===", flush=True)
        summary["stages"]["detector"] = train_yolo(
            data=det_yaml,
            model_name=args.model,
            project=project,
            name=args.det_name,
            epochs=args.epochs,
            imgsz=args.imgsz,
            batch=args.batch,
            device=args.device,
            workers=args.workers,
            patience=args.patience,
            resume=args.resume,
            no_export=args.no_export,
            out_pt=models_dir / "plate_detector.pt",
            out_onnx=models_dir / "plate_det.onnx",
            char_mode=False,
        )

    if args.stage in ("chars", "all"):
        if not char_yaml.exists():
            raise SystemExit(f"character dataset missing: {char_yaml}")
        print("=== Stage 2/2: character detector ===", flush=True)
        summary["stages"]["chars"] = train_yolo(
            data=char_yaml,
            model_name=args.char_model,
            project=project,
            name=args.char_name,
            epochs=args.char_epochs,
            imgsz=args.char_imgsz,
            batch=args.char_batch,
            device=args.device,
            workers=args.workers,
            patience=args.char_patience,
            resume=args.resume,
            no_export=args.no_export,
            out_pt=models_dir / "char_detector.pt",
            out_onnx=models_dir / "char_det.onnx",
            char_mode=True,
        )

    models_dir.mkdir(parents=True, exist_ok=True)
    src_classes = ROOT / "models" / "production" / "char_classes.txt"
    if src_classes.exists():
        shutil.copy2(src_classes, models_dir / "char_classes.txt")
    (models_dir / "training_summary.json").write_text(
        json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8"
    )
    print("SUMMARY", json.dumps(summary, indent=2, ensure_ascii=False), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
