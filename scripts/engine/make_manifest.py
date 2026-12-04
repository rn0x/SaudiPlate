#!/usr/bin/env python3
"""Generate ``models/engine_manifest.json`` for the standalone engine.

The manifest records the engine/project versions, both bundled model bundles,
SHA-256 checksums, class files, and the canonical class order.  It is included
inside the one-file executable so ``info`` works without a source checkout.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "src"
if str(SRC) not in sys.path:
    sys.path.insert(0, str(SRC))

BUNDLES = ("production", "accuracy")
REQUIRED = ("plate_det.onnx", "char_det.onnx", "plate_classes.txt", "char_classes.txt")
EXCLUDED = [
    "data/full/**",
    "models/training/**",
    "**/*.pt",
    "**/*.pth",
    "**/__pycache__/**",
]


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def read_classes(path: Path) -> list[str]:
    if not path.is_file():
        return []
    return [
        line.strip()
        for line in path.read_text(encoding="utf-8").splitlines()
        if line.strip() and not line.strip().startswith("#")
    ]


def build_manifest(models_root: Path) -> dict:
    from saudi_plate import __version__ as project_version
    from saudiplate_engine import ENGINE_NAME, ENGINE_VERSION, SCHEMA_VERSION

    timestamp = os.environ.get("SOURCE_DATE_EPOCH")
    if timestamp:
        generated = datetime.fromtimestamp(int(timestamp), tz=timezone.utc)
    else:
        generated = datetime.now(timezone.utc)

    bundles: dict[str, dict] = {}
    class_order: dict[str, list[str]] = {}
    for name in BUNDLES:
        bundle_dir = models_root / name
        files: dict[str, dict] = {}
        for filename in REQUIRED:
            path = bundle_dir / filename
            files[filename] = {
                "exists": path.is_file(),
                "bytes": path.stat().st_size if path.is_file() else None,
                "sha256": sha256(path) if path.is_file() else None,
            }
        plate_classes = read_classes(bundle_dir / "plate_classes.txt")
        char_classes = read_classes(bundle_dir / "char_classes.txt")
        bundles[name] = {
            "path": f"models/{name}",
            "plate_model": "plate_det.onnx",
            "char_model": "char_det.onnx",
            "input_size": 640,
            "files": files,
            "detector_classes": plate_classes,
            "character_classes": char_classes,
        }
        class_order.setdefault("detector", plate_classes)
        class_order.setdefault("character", char_classes)

    return {
        "schema_version": SCHEMA_VERSION,
        "generated_utc": generated.replace(microsecond=0).isoformat().replace("+00:00", "Z"),
        "engine": {"name": ENGINE_NAME, "version": ENGINE_VERSION},
        "project": {"name": "SaudiPlate", "version": project_version},
        "distribution": {
            "format": "one-file executable",
            "builders": ["PyInstaller", "Nuitka (ARM fallback)"],
            "runtime": "CPython + ONNX Runtime CPU + OpenCV + NumPy",
            "platforms": {
                "windows-x64": "dist/saudiplate-engine.exe",
                "linux-x64": "dist/saudiplate-engine",
                "linux-arm64": "dist/saudiplate-engine-arm64",
            },
        },
        "bundles": bundles,
        "class_order": class_order,
        "classes": {
            "character_count": len(class_order.get("character", [])),
            "detector_count": len(class_order.get("detector", [])),
        },
        "excluded_from_engine": EXCLUDED,
        "license": "AGPL-3.0-only",
    }


def check_manifest(manifest: dict, models_root: Path) -> int:
    existing_path = models_root / "engine_manifest.json"
    if not existing_path.is_file():
        print(f"missing {existing_path}", file=sys.stderr)
        return 1
    existing = json.loads(existing_path.read_text(encoding="utf-8"))
    comparable_existing = {
        key: existing.get(key)
        for key in ("schema_version", "engine", "project", "bundles", "class_order", "classes")
    }
    comparable_new = {
        key: manifest.get(key)
        for key in ("schema_version", "engine", "project", "bundles", "class_order", "classes")
    }
    if comparable_existing != comparable_new:
        print(f"manifest is stale: {existing_path}", file=sys.stderr)
        return 1
    print(f"manifest is up to date: {existing_path}")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--models-root", type=Path, default=ROOT / "models")
    parser.add_argument("--out", type=Path, default=None)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args(argv)

    models_root = args.models_root.resolve()
    manifest = build_manifest(models_root)
    if args.check:
        return check_manifest(manifest, models_root)

    out = args.out or (models_root / "engine_manifest.json")
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    print(out)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
