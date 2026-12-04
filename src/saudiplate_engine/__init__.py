"""Standalone ``saudiplate-engine`` distribution wrapper.

The engine is a thin, self-contained command-line and HTTP layer around the
existing :mod:`saudi_plate` runtime.  It intentionally does not reimplement
detection, character reading, or parsing; those modules remain the single
source of truth.

The package is designed to be frozen by PyInstaller (preferred) or Nuitka.
All runtime resources are resolved through :mod:`saudiplate_engine.paths`, so
the same code works from a source checkout and from a one-file executable.
"""
from __future__ import annotations

__all__ = ["ENGINE_NAME", "ENGINE_VERSION", "SCHEMA_VERSION"]

ENGINE_NAME = "saudiplate-engine"
ENGINE_VERSION = "1.0.0"
SCHEMA_VERSION = "1.0"
