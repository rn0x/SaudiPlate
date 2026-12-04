"""Stable JSON output contract and CLI exit codes.

Every command can fail with machine-readable JSON.  Human output is written to
stdout for successful reads and to stderr for diagnostics.  The engine never
prints a bare traceback unless ``SAUDIPLATE_ENGINE_DEBUG=1`` is set.
"""
from __future__ import annotations

import json
import sys
from typing import Any, Optional, TextIO

from . import ENGINE_NAME, ENGINE_VERSION, SCHEMA_VERSION

EXIT_OK = 0
EXIT_ERROR = 1
EXIT_USAGE = 2
EXIT_INPUT = 3
EXIT_IMAGE = 4
EXIT_MODEL = 5
EXIT_INFERENCE = 6
EXIT_OUTPUT = 7
EXIT_INTERRUPTED = 130

READ_SCHEMA = "saudiplate-engine/read/v1"
INFO_SCHEMA = "saudiplate-engine/info/v1"
DOCTOR_SCHEMA = "saudiplate-engine/doctor/v1"
ERROR_SCHEMA = "saudiplate-engine/error/v1"

EXIT_NAMES = {
    EXIT_OK: "ok",
    EXIT_ERROR: "error",
    EXIT_USAGE: "usage",
    EXIT_INPUT: "input",
    EXIT_IMAGE: "image",
    EXIT_MODEL: "model",
    EXIT_INFERENCE: "inference",
    EXIT_OUTPUT: "output",
    EXIT_INTERRUPTED: "interrupted",
}


def _json_default(value: Any) -> Any:
    try:
        import numpy as np

        if isinstance(value, np.generic):
            return value.item()
        if isinstance(value, np.ndarray):
            return value.tolist()
    except Exception:
        pass
    try:
        from pathlib import Path

        if isinstance(value, Path):
            return str(value)
    except Exception:
        pass
    return str(value)


def dumps(payload: Any, pretty: bool = True) -> str:
    return json.dumps(
        payload,
        ensure_ascii=False,
        indent=2 if pretty else None,
        separators=None if pretty else (",", ":"),
        default=_json_default,
    )


def print_json(payload: Any, pretty: bool = True, stream: Optional[TextIO] = None) -> None:
    target = stream or sys.stdout
    try:
        print(dumps(payload, pretty=pretty), file=target, flush=True)
    except UnicodeEncodeError:
        # Last-resort fallback for a legacy console; JSON stays valid.
        print(dumps(payload, pretty=pretty).encode("ascii", "backslashreplace").decode("ascii"),
              file=target, flush=True)


def engine_info() -> dict:
    return {"name": ENGINE_NAME, "version": ENGINE_VERSION, "schema_version": SCHEMA_VERSION}


def error_item(code: str, message: str, image: Optional[str] = None, **extra: Any) -> dict:
    item = {"code": code, "message": message}
    if image is not None:
        item["image"] = image
    item.update(extra)
    return item


def read_envelope(
    results: list[dict],
    errors: list[dict],
    inputs: int,
    exit_code: int = EXIT_OK,
) -> dict:
    plate_count = sum(len(item.get("plates", [])) for item in results)
    return {
        "schema": READ_SCHEMA,
        "engine": engine_info(),
        "ok": not errors,
        "results": results,
        "errors": errors,
        "summary": {
            "inputs": inputs,
            "succeeded": len(results),
            "failed": len(errors),
            "plates": plate_count,
        },
        "exit_code": exit_code,
        "exit_name": EXIT_NAMES.get(exit_code, "error"),
    }


def info_envelope(data: dict, errors: Optional[list[dict]] = None) -> dict:
    return {
        "schema": INFO_SCHEMA,
        "engine": engine_info(),
        "ok": not errors,
        "data": data,
        "errors": errors or [],
    }


def doctor_envelope(checks: list[dict], errors: Optional[list[dict]] = None) -> dict:
    return {
        "schema": DOCTOR_SCHEMA,
        "engine": engine_info(),
        "ok": not errors,
        "checks": checks,
        "errors": errors or [],
        "summary": {
            "checks": len(checks),
            "passed": sum(1 for item in checks if item.get("ok")),
            "failed": sum(1 for item in checks if not item.get("ok")),
        },
    }


def error_envelope(
    command: str,
    code: str,
    message: str,
    exit_code: int = EXIT_ERROR,
    errors: Optional[list[dict]] = None,
) -> dict:
    items = errors or [error_item(code, message)]
    return {
        "schema": ERROR_SCHEMA,
        "command": command,
        "engine": engine_info(),
        "ok": False,
        "error": items[0],
        "errors": items,
        "exit_code": exit_code,
        "exit_name": EXIT_NAMES.get(exit_code, "error"),
    }
