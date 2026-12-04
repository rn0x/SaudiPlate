#!/usr/bin/env bash
# Build dist/saudiplate-engine-arm64 on Linux ARM64.
# Tries PyInstaller first, then Nuitka onefile as the documented fallback.
# Local only: no Docker and no CI.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
PYTHON="${PYTHON:-python3}"

if "$PYTHON" "$ROOT/scripts/engine/build_local.py" --target linux-arm64 "$@"; then
    exit 0
fi

echo "PyInstaller failed on ARM64; retrying with Nuitka onefile..." >&2
exec "$PYTHON" "$ROOT/scripts/engine/build_local.py" --target linux-arm64 --nuitka "$@"
