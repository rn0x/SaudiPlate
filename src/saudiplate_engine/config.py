"""Configuration, environment variables, and validation for the engine.

Precedence is always: explicit CLI/query value > ``SAUDI_PLATE_*`` environment
variable > built-in default.  Names mirror the existing ``saudi_plate`` CLI and
API so an existing deployment can switch to the engine without rewriting its
configuration.
"""
from __future__ import annotations

import os
from dataclasses import dataclass, fields, replace
from pathlib import Path
from typing import Any, Mapping, Optional, Sequence

from . import paths
from .paths import resolve_models, resolve_optional_model

TRUE_VALUES = {"1", "true", "yes", "on", "y", "t"}
FALSE_VALUES = {"0", "false", "no", "off", "n", "f", ""}


class ConfigError(ValueError):
    """Invalid engine configuration."""

    code = "invalid_config"


def env_bool(name: str, default: bool = False) -> bool:
    raw = os.environ.get(name)
    if raw is None:
        return default
    value = raw.strip().lower()
    if value in TRUE_VALUES:
        return True
    if value in FALSE_VALUES:
        return False
    raise ConfigError(f"{name} must be a boolean, got {raw!r}")


def parse_bool(value: Any, name: str = "value") -> bool:
    if isinstance(value, bool):
        return value
    if value is None:
        return False
    raw = str(value).strip().lower()
    if raw in TRUE_VALUES:
        return True
    if raw in FALSE_VALUES:
        return False
    raise ConfigError(f"{name} must be a boolean, got {value!r}")


def parse_scales(value: Any) -> tuple[int, ...]:
    if isinstance(value, (tuple, list)):
        parts = [str(x).strip() for x in value]
    else:
        parts = [x.strip() for x in str(value or "").split(",")]
    scales = tuple(int(x) for x in parts if x)
    if not scales:
        raise ConfigError("char_scales must contain at least one integer")
    if any(s <= 0 for s in scales):
        raise ConfigError("char_scales values must be positive")
    return scales


def _env(name: str) -> Optional[str]:
    value = os.environ.get(name)
    return value if value is not None and value.strip() != "" else None


def _pick(cli_value: Any, env_name: str, default: Any) -> Any:
    if cli_value is not None:
        return cli_value
    value = _env(env_name)
    if value is not None:
        return value
    return default


@dataclass(frozen=True)
class EngineConfig:
    """Validated engine configuration.

    ``models`` keeps the user-facing value (``production``, ``accuracy`` or a
    path).  ``resolved_models_dir`` is the actual directory used at runtime.
    """

    models: str = "production"
    plate_imgsz: int = 640
    char_imgsz: int = 640
    char_scales: tuple[int, ...] = (640,)
    plate_conf: float = 0.30
    char_conf: float = 0.25
    char_top_crop: float = 0.0
    char_strategy: str = "fallback"
    char_early_conf: float = 0.85
    char_tta: bool = False
    threads: int = 0
    assume_plate_crop: bool = False
    fallback_plate_model: str = ""
    fallback_char_model: str = ""
    fallback_conf_threshold: float = 0.0
    out: str = "runs/read"
    save: bool = True
    host: str = "127.0.0.1"
    port: int = 8090
    max_upload_mb: int = 16

    # ------------------------------------------------------------------
    # Construction
    # ------------------------------------------------------------------
    @classmethod
    def from_args(cls, args: Any) -> "EngineConfig":
        values = {}
        for field in fields(cls):
            values[field.name] = getattr(args, field.name, None)

        save = values.pop("save")
        if save is None:
            save = not env_bool("SAUDI_PLATE_NO_SAVE", False)

        cfg = cls(
            models=str(_pick(values["models"], "SAUDI_PLATE_MODELS", "production")),
            plate_imgsz=int(_pick(values["plate_imgsz"], "SAUDI_PLATE_PLATE_IMGSZ", 640)),
            char_imgsz=int(_pick(values["char_imgsz"], "SAUDI_PLATE_CHAR_IMGSZ", 640)),
            char_scales=parse_scales(
                _pick(values["char_scales"], "SAUDI_PLATE_CHAR_SCALES", "640")
            ),
            plate_conf=float(_pick(values["plate_conf"], "SAUDI_PLATE_PLATE_CONF", 0.30)),
            char_conf=float(_pick(values["char_conf"], "SAUDI_PLATE_CHAR_CONF", 0.25)),
            char_top_crop=float(
                _pick(values["char_top_crop"], "SAUDI_PLATE_CHAR_TOP_CROP", 0.0)
            ),
            char_strategy=str(
                _pick(values["char_strategy"], "SAUDI_PLATE_CHAR_STRATEGY", "fallback")
            ).lower(),
            char_early_conf=float(
                _pick(values["char_early_conf"], "SAUDI_PLATE_CHAR_EARLY_CONF", 0.85)
            ),
            char_tta=parse_bool(
                _pick(values["char_tta"], "SAUDI_PLATE_CHAR_TTA", False), "char_tta"
            ),
            threads=int(_pick(values["threads"], "SAUDI_PLATE_THREADS", 0)),
            assume_plate_crop=parse_bool(
                _pick(values["assume_plate_crop"], "SAUDI_PLATE_ASSUME_PLATE_CROP", False),
                "assume_plate_crop",
            ),
            fallback_plate_model=str(
                _pick(values["fallback_plate_model"], "SAUDI_PLATE_FALLBACK_PLATE_MODEL", "")
            ).strip(),
            fallback_char_model=str(
                _pick(values["fallback_char_model"], "SAUDI_PLATE_FALLBACK_CHAR_MODEL", "")
            ).strip(),
            fallback_conf_threshold=float(
                _pick(
                    values["fallback_conf_threshold"],
                    "SAUDI_PLATE_FALLBACK_CONF_THRESHOLD",
                    0.0,
                )
            ),
            out=str(_pick(values["out"], "SAUDI_PLATE_OUT", "runs/read")),
            save=bool(save),
            host=str(_pick(values["host"], "SAUDI_PLATE_HOST", "127.0.0.1")),
            port=int(_pick(values["port"], "SAUDI_PLATE_PORT", 8090)),
            max_upload_mb=int(
                _pick(values["max_upload_mb"], "SAUDI_PLATE_MAX_UPLOAD_MB", 16)
            ),
        )
        return cfg.validate()

    @classmethod
    def defaults(cls) -> "EngineConfig":
        return cls()

    # ------------------------------------------------------------------
    # Validation
    # ------------------------------------------------------------------
    def validate(self) -> "EngineConfig":
        if self.plate_imgsz <= 0:
            raise ConfigError("plate_imgsz must be positive")
        if self.char_imgsz <= 0:
            raise ConfigError("char_imgsz must be positive")
        if not 0.0 <= self.plate_conf <= 1.0:
            raise ConfigError("plate_conf must be between 0 and 1")
        if not 0.0 <= self.char_conf <= 1.0:
            raise ConfigError("char_conf must be between 0 and 1")
        if not 0.0 <= self.char_top_crop < 1.0:
            raise ConfigError("char_top_crop must be in [0, 1)")
        if not 0.0 <= self.char_early_conf <= 1.0:
            raise ConfigError("char_early_conf must be between 0 and 1")
        if self.char_strategy not in ("fallback", "vote"):
            raise ConfigError("char_strategy must be 'fallback' or 'vote'")
        if self.threads < 0:
            raise ConfigError("threads must be >= 0")
        if not 1 <= self.port <= 65535:
            raise ConfigError("port must be between 1 and 65535")
        if self.max_upload_mb <= 0:
            raise ConfigError("max_upload_mb must be positive")
        if self.fallback_conf_threshold < 0.0:
            raise ConfigError("fallback_conf_threshold must be >= 0")
        if not tuple(self.char_scales):
            raise ConfigError("char_scales must not be empty")
        return self

    # ------------------------------------------------------------------
    # Runtime helpers
    # ------------------------------------------------------------------
    @property
    def resolved_models_dir(self) -> Path:
        return resolve_models(self.models)

    @property
    def resolved_fallback_plate_model(self) -> Optional[Path]:
        return resolve_optional_model(self.fallback_plate_model, self.resolved_models_dir)

    @property
    def resolved_fallback_char_model(self) -> Optional[Path]:
        return resolve_optional_model(self.fallback_char_model, self.resolved_models_dir)

    def cache_key(self) -> tuple:
        return (
            str(self.resolved_models_dir),
            self.plate_imgsz,
            self.char_imgsz,
            tuple(self.char_scales),
            self.plate_conf,
            self.char_conf,
            self.char_top_crop,
            self.char_strategy,
            self.char_early_conf,
            self.char_tta,
            self.threads,
            self.assume_plate_crop,
            str(self.resolved_fallback_plate_model or ""),
            str(self.resolved_fallback_char_model or ""),
            self.fallback_conf_threshold,
        )

    def reader_kwargs(self) -> dict:
        kwargs: dict[str, Any] = {
            "plate_imgsz": self.plate_imgsz,
            "char_imgsz": self.char_imgsz,
            "plate_conf": self.plate_conf,
            "char_conf": self.char_conf,
            "char_top_crop": self.char_top_crop,
            "char_scales": tuple(self.char_scales),
            "char_strategy": self.char_strategy,
            "char_early_conf": self.char_early_conf,
            "char_tta": self.char_tta,
            "threads": self.threads,
            "assume_plate_crop": self.assume_plate_crop,
            "fallback_conf_threshold": self.fallback_conf_threshold,
            "providers": ["CPUExecutionProvider"],
        }
        fallback_plate = self.resolved_fallback_plate_model
        fallback_char = self.resolved_fallback_char_model
        if fallback_plate:
            kwargs["fallback_plate_model"] = str(fallback_plate)
        if fallback_char:
            kwargs["fallback_char_model"] = str(fallback_char)
        return kwargs

    def with_overrides(self, overrides: Mapping[str, Any]) -> "EngineConfig":
        """Apply HTTP query/form overrides to a validated config."""
        if not overrides:
            return self
        normalized: dict[str, Any] = {}
        for key, value in overrides.items():
            key = str(key).replace("-", "_")
            if key in _QUERY_FIELDS:
                normalized[key] = value

        updates: dict[str, Any] = {}
        if "models" in normalized:
            updates["models"] = str(normalized["models"]).strip()
        if "plate_imgsz" in normalized:
            updates["plate_imgsz"] = int(normalized["plate_imgsz"])
        if "char_imgsz" in normalized:
            updates["char_imgsz"] = int(normalized["char_imgsz"])
        if "char_scales" in normalized:
            updates["char_scales"] = parse_scales(normalized["char_scales"])
        if "plate_conf" in normalized:
            updates["plate_conf"] = float(normalized["plate_conf"])
        if "char_conf" in normalized:
            updates["char_conf"] = float(normalized["char_conf"])
        if "char_top_crop" in normalized:
            updates["char_top_crop"] = float(normalized["char_top_crop"])
        if "char_strategy" in normalized:
            updates["char_strategy"] = str(normalized["char_strategy"]).lower()
        if "char_early_conf" in normalized:
            updates["char_early_conf"] = float(normalized["char_early_conf"])
        if "char_tta" in normalized:
            updates["char_tta"] = parse_bool(normalized["char_tta"], "char_tta")
        if "threads" in normalized:
            updates["threads"] = int(normalized["threads"])
        if "assume_plate_crop" in normalized:
            updates["assume_plate_crop"] = parse_bool(
                normalized["assume_plate_crop"], "assume_plate_crop"
            )
        if "fallback_plate_model" in normalized:
            updates["fallback_plate_model"] = str(normalized["fallback_plate_model"]).strip()
        if "fallback_char_model" in normalized:
            updates["fallback_char_model"] = str(normalized["fallback_char_model"]).strip()
        if "fallback_conf_threshold" in normalized:
            updates["fallback_conf_threshold"] = float(normalized["fallback_conf_threshold"])
        return replace(self, **updates).validate()

    def as_dict(self) -> dict:
        data = {
            "models": self.models,
            "models_dir": str(self.resolved_models_dir),
            "plate_imgsz": self.plate_imgsz,
            "char_imgsz": self.char_imgsz,
            "char_scales": list(self.char_scales),
            "plate_conf": self.plate_conf,
            "char_conf": self.char_conf,
            "char_top_crop": self.char_top_crop,
            "char_strategy": self.char_strategy,
            "char_early_conf": self.char_early_conf,
            "char_tta": self.char_tta,
            "threads": self.threads,
            "assume_plate_crop": self.assume_plate_crop,
            "fallback_plate_model": self.fallback_plate_model,
            "fallback_char_model": self.fallback_char_model,
            "fallback_conf_threshold": self.fallback_conf_threshold,
            "out": self.out,
            "save": self.save,
            "host": self.host,
            "port": self.port,
            "max_upload_mb": self.max_upload_mb,
            "max_upload_bytes": self.max_upload_mb * 1024 * 1024,
        }
        return data


_QUERY_FIELDS = {
    "models",
    "plate_imgsz",
    "char_imgsz",
    "char_scales",
    "plate_conf",
    "char_conf",
    "char_top_crop",
    "char_strategy",
    "char_early_conf",
    "char_tta",
    "threads",
    "assume_plate_crop",
    "fallback_plate_model",
    "fallback_char_model",
    "fallback_conf_threshold",
}


def parse_query_overrides(params: Mapping[str, Sequence[str] | str]) -> dict[str, str]:
    """Flatten ``parse_qs`` output, taking the last value for each key."""
    result: dict[str, str] = {}
    for key, value in params.items():
        if isinstance(value, (list, tuple)):
            if value:
                result[str(key)] = str(value[-1])
        else:
            result[str(key)] = str(value)
    return result
