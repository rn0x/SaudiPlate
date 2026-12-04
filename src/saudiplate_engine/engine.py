"""Inference orchestration around the existing :mod:`saudi_plate` reader.

No detection, character-reading, ordering, or parsing logic is duplicated
here.  This module only handles input discovery, safe image I/O, annotated
output naming, model validation, and the stable result envelope.
"""
from __future__ import annotations

import glob
import os
import platform
import sys
import tempfile
import threading
from pathlib import Path
from typing import Iterable, List, Optional, Sequence, Tuple

import cv2
import numpy as np

from saudi_plate.classes import LATIN_CLASSES
from saudi_plate.reader import SaudiPlateReader, annotate

from . import ENGINE_NAME, ENGINE_VERSION, paths
from .config import EngineConfig

IMAGE_EXTENSIONS = {
    ".jpg",
    ".jpeg",
    ".png",
    ".bmp",
    ".webp",
    ".tif",
    ".tiff",
    ".ppm",
    ".pgm",
}


class EngineError(RuntimeError):
    """Base error with a stable machine-readable code and exit status."""

    code = "engine_error"
    exit_code = 1


class InputError(EngineError):
    code = "input_error"
    exit_code = 3


class ImageError(EngineError):
    code = "image_error"
    exit_code = 4


class ModelError(EngineError):
    code = "model_error"
    exit_code = 5


class InferenceError(EngineError):
    code = "inference_error"
    exit_code = 6


class OutputError(EngineError):
    code = "output_error"
    exit_code = 7


def _is_glob(value: str) -> bool:
    return glob.has_magic(value)


def _image_sort_key(path: Path) -> Tuple[str, str]:
    return (str(path.parent).casefold(), path.name.casefold())


def discover_inputs(inputs: Sequence[str | Path]) -> tuple[list[Path], list[dict]]:
    """Expand files, directories, and globs into a deterministic image list.

    Directories are searched recursively.  A direct file is accepted even if
    it has an unusual extension; directories and globs are filtered to common
    image extensions.
    """
    found: list[Path] = []
    missing: list[dict] = []
    for raw in inputs:
        text = str(raw)
        if not text.strip():
            continue
        if _is_glob(text):
            matches = [Path(item) for item in glob.glob(text, recursive=True)]
            files = [path for path in matches if path.is_file()]
            if not files:
                missing.append(
                    {
                        "code": "no_matches",
                        "message": f"glob matched no files: {text}",
                        "image": text,
                    }
                )
                continue
            found.extend(path for path in files if path.suffix.lower() in IMAGE_EXTENSIONS)
            continue
        path = Path(text)
        if path.is_dir():
            found.extend(
                child
                for child in path.rglob("*")
                if child.is_file() and child.suffix.lower() in IMAGE_EXTENSIONS
            )
            continue
        if path.is_file():
            found.append(path)
            continue
        missing.append(
            {
                "code": "not_found",
                "message": f"input not found: {text}",
                "image": text,
            }
        )

    deduped: list[Path] = []
    seen: set[str] = set()
    for path in found:
        try:
            key = str(path.resolve())
        except OSError:
            key = str(path.absolute())
        if key in seen:
            continue
        seen.add(key)
        deduped.append(path)
    deduped.sort(key=_image_sort_key)
    return deduped, missing


def load_image(path: str | Path) -> np.ndarray:
    """Read an image with Unicode-path support on Windows.

    ``cv2.imread`` fails on some non-ASCII paths.  ``np.fromfile`` plus
    ``cv2.imdecode`` is equivalent and handles those paths.
    """
    image_path = Path(path)
    try:
        buffer = np.fromfile(str(image_path), dtype=np.uint8)
        image = cv2.imdecode(buffer, cv2.IMREAD_COLOR) if buffer.size else None
    except (OSError, ValueError) as exc:
        raise ImageError(f"cannot read {image_path}: {exc}") from exc
    if image is None:
        # Last chance for implementations where imdecode needs a contiguous
        # array or where the file is a multi-page format.
        image = cv2.imread(str(image_path), cv2.IMREAD_COLOR)
    if image is None or image.size == 0:
        raise ImageError(f"cannot decode image: {image_path}")
    return image


def decode_image_bytes(data: bytes) -> np.ndarray:
    """Decode an uploaded image from memory."""
    if not data:
        raise ImageError("empty image upload")
    buffer = np.frombuffer(data, dtype=np.uint8)
    image = cv2.imdecode(buffer, cv2.IMREAD_COLOR)
    if image is None or image.size == 0:
        raise ImageError("invalid or unsupported image data")
    return image


def write_image(path: str | Path, image: np.ndarray) -> None:
    output = Path(path)
    suffix = output.suffix.lower() or ".jpg"
    params: list[int] = []
    if suffix in (".jpg", ".jpeg"):
        params = [int(cv2.IMWRITE_JPEG_QUALITY), 95]
    try:
        ok, encoded = cv2.imencode(suffix, image, params)
    except cv2.error as exc:
        raise OutputError(f"cannot encode {output}: {exc}") from exc
    if not ok:
        raise OutputError(f"cannot encode {output}")
    try:
        output.parent.mkdir(parents=True, exist_ok=True)
        encoded.tofile(str(output))
    except OSError as exc:
        raise OutputError(f"cannot write {output}: {exc}") from exc


def _read_class_file(path: Path) -> list[str]:
    if not path.is_file():
        return []
    return [
        line.strip()
        for line in path.read_text(encoding="utf-8").splitlines()
        if line.strip() and not line.strip().startswith("#")
    ]


class Engine:
    """A validated, cached reader plus file-level I/O helpers."""

    def __init__(self, config: EngineConfig) -> None:
        self.config = config
        self.models_dir = config.resolved_models_dir
        self._reader: Optional[SaudiPlateReader] = None
        self._lock = threading.RLock()

    # ------------------------------------------------------------------
    # Validation
    # ------------------------------------------------------------------
    def check(self, deep: bool = False) -> list[dict]:
        checks: list[dict] = []

        def add(name: str, ok: bool, detail: str, severity: str = "error") -> None:
            checks.append(
                {
                    "name": name,
                    "ok": bool(ok),
                    "detail": detail,
                    "severity": severity,
                }
            )

        add(
            "models_dir",
            self.models_dir.is_dir(),
            f"{self.models_dir}",
        )
        required = ("plate_det.onnx", "char_det.onnx", "plate_classes.txt", "char_classes.txt")
        for filename in required:
            path = self.models_dir / filename
            add(f"file:{filename}", path.is_file(), str(path))

        plate_names = _read_class_file(self.models_dir / "plate_classes.txt")
        char_names = _read_class_file(self.models_dir / "char_classes.txt")
        add(
            "classes:detector",
            plate_names == ["license_plate"],
            "single detector class: license_plate"
            if plate_names == ["license_plate"]
            else f"unexpected detector classes: {', '.join(plate_names) or 'missing'}",
        )
        add(
            "classes:char_count",
            len(char_names) == len(LATIN_CLASSES),
            f"{len(char_names)} classes (expected {len(LATIN_CLASSES)})",
        )
        add(
            "classes:char_order",
            char_names == LATIN_CLASSES,
            "matches the canonical Saudi Latin class order"
            if char_names == LATIN_CLASSES
            else "class order differs from the canonical order",
            severity="warning" if char_names else "error",
        )

        if self.config.fallback_plate_model:
            path = self.config.resolved_fallback_plate_model
            add(
                "fallback:plate",
                bool(path and path.is_file()),
                str(path),
            )
        if self.config.fallback_char_model:
            path = self.config.resolved_fallback_char_model
            add(
                "fallback:char",
                bool(path and path.is_file()),
                str(path),
            )

        try:
            import onnxruntime as ort

            providers = ort.get_available_providers()
            add(
                "onnxruntime",
                "CPUExecutionProvider" in providers,
                f"{ort.__version__}; providers={','.join(providers)}",
            )
        except Exception as exc:  # pragma: no cover - environment dependent
            add("onnxruntime", False, f"{type(exc).__name__}: {exc}")

        try:
            add("opencv", True, cv2.__version__)
        except Exception as exc:  # pragma: no cover - environment dependent
            add("opencv", False, f"{type(exc).__name__}: {exc}")

        try:
            add("numpy", True, np.__version__)
        except Exception as exc:  # pragma: no cover - environment dependent
            add("numpy", False, f"{type(exc).__name__}: {exc}")

        manifest = paths.load_manifest()
        add(
            "manifest",
            manifest is not None,
            "models/engine_manifest.json"
            if manifest is not None
            else "manifest not found; run scripts/engine/make_manifest.py",
            severity="warning",
        )

        try:
            with tempfile.TemporaryDirectory(prefix="saudiplate-engine-") as tmp:
                probe = Path(tmp) / "probe.txt"
                probe.write_text("ok", encoding="utf-8")
            add("temp_writable", True, tempfile.gettempdir())
        except OSError as exc:
            add("temp_writable", False, str(exc))

        if deep:
            try:
                reader = self.reader
                plate_input = reader.plate_detector.session.get_inputs()[0]
                char_input = reader.char_detector.session.get_inputs()[0]
                add(
                    "deep:reader",
                    True,
                    "plate input "
                    f"{plate_input.shape}; char input {char_input.shape}; "
                    f"providers={reader.plate_detector.providers}",
                )
            except Exception as exc:
                add("deep:reader", False, f"{type(exc).__name__}: {exc}")

        return checks

    def validate(self, deep: bool = False) -> None:
        failures = [
            check
            for check in self.check(deep=deep)
            if not check["ok"] and check["severity"] == "error"
        ]
        if failures:
            details = "; ".join(f"{item['name']}: {item['detail']}" for item in failures)
            raise ModelError(f"invalid model bundle: {details}")

    # ------------------------------------------------------------------
    # Reader
    # ------------------------------------------------------------------
    @property
    def reader(self) -> SaudiPlateReader:
        with self._lock:
            if self._reader is None:
                self.validate(deep=False)
                try:
                    self._reader = SaudiPlateReader.from_models(
                        self.models_dir, **self.config.reader_kwargs()
                    )
                except Exception as exc:
                    raise ModelError(
                        f"cannot load models from {self.models_dir}: {exc}"
                    ) from exc
            return self._reader

    def close(self) -> None:
        with self._lock:
            self._reader = None

    # ------------------------------------------------------------------
    # Inference
    # ------------------------------------------------------------------
    def read_image(self, image: np.ndarray, max_plates: int = 5) -> list[dict]:
        with self._lock:
            try:
                results = self.reader.read(image, max_plates=max_plates)
            except EngineError:
                raise
            except Exception as exc:
                raise InferenceError(f"inference failed: {exc}") from exc
            return [result.to_dict() for result in results]

    def _save_results(
        self,
        image: np.ndarray,
        results: list,
        source: Path,
        out_dir: Optional[str | Path] = None,
    ) -> dict:
        directory = Path(out_dir or self.config.out)
        try:
            directory.mkdir(parents=True, exist_ok=True)
        except OSError as exc:
            raise OutputError(f"cannot create output directory {directory}: {exc}") from exc

        stem = source.stem or "image"
        annotated = _unique_path(directory / f"{stem}_annotated.jpg")
        try:
            visualization = annotate(image, results)
        except Exception as exc:
            raise OutputError(f"cannot annotate {source}: {exc}") from exc
        write_image(annotated, visualization)
        crops: list[str] = []
        for index, result in enumerate(results):
            if result.crop is None:
                continue
            crop_path = _unique_path(directory / f"{stem}_plate_{index}.jpg")
            write_image(crop_path, result.crop)
            crops.append(str(crop_path))
        return {"annotated": str(annotated), "crops": crops}

    def read_path(
        self,
        path: str | Path,
        save: Optional[bool] = None,
        out_dir: Optional[str | Path] = None,
        max_plates: int = 5,
    ) -> dict:
        """Read one image and optionally write annotated outputs.

        The original ``PlateResult`` objects are kept until after annotation so
        character boxes and plate geometry are preserved exactly as in the
        Python API.
        """
        image_path = Path(path)
        image = load_image(image_path)
        with self._lock:
            try:
                results = self.reader.read(image, max_plates=max_plates)
            except EngineError:
                raise
            except Exception as exc:
                raise InferenceError(f"inference failed: {exc}") from exc
        plates = [result.to_dict() for result in results]
        should_save = self.config.save if save is None else bool(save)
        saved = None
        if should_save:
            saved = self._save_results(image, results, image_path, out_dir=out_dir)
        return {"image": str(image_path), "plates": plates, "saved": saved}


def _unique_path(path: Path) -> Path:
    """Avoid overwriting outputs when two input folders share a stem."""
    if not path.exists():
        return path
    for index in range(1, 10_000):
        candidate = path.with_name(f"{path.stem}_{index}{path.suffix}")
        if not candidate.exists():
            return candidate
    raise OutputError(f"cannot find a free output name for {path}")


def runtime_info() -> dict:
    data = {
        "engine": {"name": ENGINE_NAME, "version": ENGINE_VERSION},
        "python": {
            "version": platform.python_version(),
            "implementation": platform.python_implementation(),
            "executable": sys.executable,
            "frozen": paths.is_frozen(),
        },
        "platform": {
            "system": platform.system(),
            "release": platform.release(),
            "machine": platform.machine(),
            "architecture": platform.architecture()[0],
            "processor": platform.processor(),
        },
        "resource_root": str(paths.resource_root()),
        "cwd": os.getcwd(),
    }
    try:
        import onnxruntime as ort

        data["onnxruntime"] = {
            "version": ort.__version__,
            "providers": list(ort.get_available_providers()),
        }
    except Exception as exc:  # pragma: no cover - environment dependent
        data["onnxruntime"] = {"error": f"{type(exc).__name__}: {exc}"}
    try:
        data["opencv"] = {"version": cv2.__version__}
    except Exception as exc:  # pragma: no cover - environment dependent
        data["opencv"] = {"error": f"{type(exc).__name__}: {exc}"}
    try:
        data["numpy"] = {"version": np.__version__}
    except Exception as exc:  # pragma: no cover - environment dependent
        data["numpy"] = {"error": f"{type(exc).__name__}: {exc}"}
    return data


def bundle_info(models_dir: Path) -> dict:
    plate_names = _read_class_file(models_dir / "plate_classes.txt")
    char_names = _read_class_file(models_dir / "char_classes.txt")

    def describe(path: Path) -> dict:
        return {
            "exists": path.is_file(),
            "bytes": path.stat().st_size if path.is_file() else None,
        }

    return {
        "path": str(models_dir),
        "exists": models_dir.is_dir(),
        "files": {
            "plate_detector": describe(models_dir / "plate_det.onnx"),
            "character_detector": describe(models_dir / "char_det.onnx"),
            "detector_classes": describe(models_dir / "plate_classes.txt"),
            "character_classes": describe(models_dir / "char_classes.txt"),
        },
        "detector_classes": plate_names,
        "character_classes": char_names,
    }
