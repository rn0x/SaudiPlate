"""PyInstaller/Nuitka entry point for the standalone engine."""
from __future__ import annotations

from saudiplate_engine.cli import main

if __name__ == "__main__":
    raise SystemExit(main())
