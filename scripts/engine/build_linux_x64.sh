#!/usr/bin/env bash
# Build dist/saudiplate-engine on Linux x86_64.
# Local only: no Docker and no CI.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
PYTHON="${PYTHON:-python3}"

exec "$PYTHON" "$ROOT/scripts/engine/build_local.py" --target linux-x64 "$@"
