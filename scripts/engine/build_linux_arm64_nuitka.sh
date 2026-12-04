#!/usr/bin/env bash
# Explicit Nuitka onefile build for Linux ARM64.
# Use this when PyInstaller fails to package the ARM64 ONNX Runtime/OpenCV
# wheels.  The CLI and HTTP interfaces are identical to the PyInstaller build.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
PYTHON="${PYTHON:-python3}"

exec "$PYTHON" "$ROOT/scripts/engine/build_local.py" --target linux-arm64 --nuitka "$@"
