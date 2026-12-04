"""Resource and path resolution for source and frozen engine builds.

PyInstaller one-file executables unpack their contents into ``sys._MEIPASS``.
In a source checkout the resource root is the repository root.  Every model
path used by the engine goes through this module so ``--models production``,
``--models accuracy`` and ``--models /path/to/bundle`` behave identically in
both environments.
"""
from __future__ import annotations

import json
import os
import sys
from pathlib import Path
from typing import Iterable, Optional

MODEL_ALIASES = ("production", "accuracy")
MANIFEST_NAME = "engine_manifest.json"


def is_frozen() -> bool:
    """Return True when running from a PyInstaller/Nuitka one-file build."""
    return bool(getattr(sys, "frozen", False))


def resource_root() -> Path:
    """Root that contains bundled resources (``models/``, ``licenses/``)."""
    meipass = getattr(sys, "_MEIPASS", None)
    if meipass:
        return Path(meipass)
    # src/saudiplate_engine/paths.py -> repository root
    return Path(__file__).resolve().parents[2]


def repo_root() -> Path:
    return Path(__file__).resolve().parents[2]


def _candidate_model_roots() -> Iterable[Path]:
    yield resource_root() / "models"
    yield repo_root() / "models"
    yield Path.cwd() / "models"


def models_base_dir() -> Path:
    """Return the first directory that looks like the models root.

    The bundled root wins.  The source checkout and current working directory
    are fallbacks for developers who run the module directly.
    """
    override = os.environ.get("SAUDI_PLATE_MODELS_ROOT", "").strip()
    if override:
        return Path(os.path.expandvars(os.path.expanduser(override)))
    for candidate in _candidate_model_roots():
        if candidate.is_dir():
            return candidate
    return resource_root() / "models"


def is_alias(value: str) -> bool:
    return (value or "").strip().lower() in MODEL_ALIASES


def bundle_alias_dir(value: str) -> Path:
    return models_base_dir() / (value or "").strip().lower()


def resolve_models(value: str | Path | None) -> Path:
    """Resolve ``production``, ``accuracy``, or an explicit bundle path.

    Explicit relative paths resolve from the current working directory, which
    matches the existing CLI/API behaviour.  A bare alias always resolves to
    the bundled (or checkout) models directory.
    """
    raw = str(value or "").strip()
    if not raw:
        raw = "production"
    if is_alias(raw):
        return bundle_alias_dir(raw)
    expanded = Path(os.path.expandvars(os.path.expanduser(raw)))
    if expanded.is_absolute():
        return expanded
    direct = Path.cwd() / expanded
    if direct.exists():
        return direct
    # Allow ``--models production`` and ``--models accuracy`` from any cwd.
    candidate = models_base_dir() / raw
    if candidate.exists():
        return candidate
    return direct


def resolve_optional_model(value: str | Path | None, models_dir: Optional[Path] = None) -> Optional[Path]:
    """Resolve an optional fallback model path.

    Aliases are accepted.  A bare filename that does not exist relative to the
    CWD is looked up inside the selected bundle, which makes
    ``--fallback-plate-model plate_det.onnx`` convenient.
    """
    raw = str(value or "").strip()
    if not raw:
        return None
    resolved = resolve_models(raw)
    if resolved.exists():
        return resolved
    if models_dir is not None:
        candidate = Path(models_dir) / raw
        if candidate.exists():
            return candidate
    return resolved


def manifest_candidates() -> Iterable[Path]:
    yield resource_root() / "models" / MANIFEST_NAME
    yield repo_root() / "models" / MANIFEST_NAME
    yield Path.cwd() / "models" / MANIFEST_NAME


def load_manifest() -> Optional[dict]:
    """Load the bundled manifest, or return None when it is unavailable."""
    seen: set[Path] = set()
    for candidate in manifest_candidates():
        try:
            key = candidate.resolve()
        except OSError:
            key = candidate
        if key in seen:
            continue
        seen.add(key)
        if candidate.is_file():
            try:
                with candidate.open("r", encoding="utf-8") as handle:
                    data = json.load(handle)
                if isinstance(data, dict):
                    return data
            except (OSError, ValueError):
                continue
    return None


def license_dir() -> Path:
    """Directory that contains bundled license/notice files, if present."""
    for candidate in (resource_root() / "licenses", repo_root()):
        if (candidate / "LICENSE").exists():
            return candidate
    return repo_root()


def display_path(path: Path | str) -> str:
    """Stable, readable path for JSON output."""
    try:
        return str(Path(path))
    except (TypeError, ValueError):
        return str(path)
