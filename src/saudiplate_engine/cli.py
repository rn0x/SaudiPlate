"""Command-line interface for the standalone ``saudiplate-engine``.

Commands::

    saudiplate-engine read image.jpg --json
    saudiplate-engine batch folder/ --json
    saudiplate-engine info
    saudiplate-engine doctor
    saudiplate-engine serve --host 127.0.0.1 --port 8090
"""
from __future__ import annotations

import argparse
import os
import sys
from pathlib import Path
from typing import Any, List, Optional, Sequence

from . import ENGINE_NAME, ENGINE_VERSION, SCHEMA_VERSION, paths
from .config import ConfigError, EngineConfig
from .engine import (
    Engine,
    EngineError,
    ImageError,
    InferenceError,
    InputError,
    ModelError,
    OutputError,
    bundle_info,
    discover_inputs,
    runtime_info,
)
from .output import (
    DOCTOR_SCHEMA,
    EXIT_ERROR,
    EXIT_IMAGE,
    EXIT_INPUT,
    EXIT_INFERENCE,
    EXIT_INTERRUPTED,
    EXIT_MODEL,
    EXIT_OK,
    EXIT_OUTPUT,
    EXIT_USAGE,
    doctor_envelope,
    error_envelope,
    error_item,
    engine_info,
    info_envelope,
    print_json,
    read_envelope,
)

VERSION_TEXT = f"{ENGINE_NAME} {ENGINE_VERSION} (SaudiPlate, schema {SCHEMA_VERSION})"


class UsageError(Exception):
    pass


class EngineArgumentParser(argparse.ArgumentParser):
    def error(self, message: str) -> None:  # pragma: no cover - exercised via main
        raise UsageError(message)


def _project_version() -> str:
    try:
        from saudi_plate import __version__

        return str(__version__)
    except Exception:
        return "unknown"


def _version_string() -> str:
    return f"{VERSION_TEXT}; project {_project_version()}"


def _add_common_options(parser: argparse.ArgumentParser) -> None:
    parser.add_argument(
        "--models",
        default=None,
        metavar="production|accuracy|PATH",
        help="model bundle (default: SAUDI_PLATE_MODELS or production)",
    )
    parser.add_argument("--plate-imgsz", type=int, default=None, metavar="N")
    parser.add_argument("--char-imgsz", type=int, default=None, metavar="N")
    parser.add_argument(
        "--char-scales",
        default=None,
        metavar="N[,N...]",
        help="character detector scales (default: 640)",
    )
    parser.add_argument("--plate-conf", type=float, default=None)
    parser.add_argument("--char-conf", type=float, default=None)
    parser.add_argument("--char-top-crop", type=float, default=None)
    parser.add_argument(
        "--char-strategy",
        choices=["fallback", "vote"],
        default=None,
    )
    parser.add_argument("--char-early-conf", type=float, default=None)
    parser.add_argument(
        "--char-tta",
        action=argparse.BooleanOptionalAction,
        default=None,
        help="enable OCR test-time augmentation/voting",
    )
    parser.add_argument("--threads", type=int, default=None)
    parser.add_argument(
        "--assume-plate-crop",
        action=argparse.BooleanOptionalAction,
        default=None,
        help="treat the input image as an already-cropped plate",
    )
    parser.add_argument("--fallback-plate-model", default=None, metavar="PATH")
    parser.add_argument("--fallback-char-model", default=None, metavar="PATH")
    parser.add_argument("--fallback-conf-threshold", type=float, default=None)


def _add_io_options(parser: argparse.ArgumentParser) -> None:
    parser.add_argument("--json", action="store_true", help="print machine-readable JSON")
    parser.add_argument("--out", default=None, metavar="DIR", help="output directory")
    parser.add_argument(
        "--save",
        action=argparse.BooleanOptionalAction,
        default=None,
        help="save annotated images (default: on; use --no-save to disable)",
    )


def build_parser() -> EngineArgumentParser:
    parser = EngineArgumentParser(
        prog=ENGINE_NAME,
        description=(
            "Standalone Saudi license-plate reader. Wraps the existing "
            "saudi_plate detector, character reader, and parser."
        ),
    )
    parser.add_argument("--version", action="version", version=_version_string())
    sub = parser.add_subparsers(dest="command", metavar="COMMAND")

    read = sub.add_parser("read", help="read one image, folder, or glob")
    read.add_argument("inputs", nargs="+", metavar="IMAGE_OR_PATH")
    _add_common_options(read)
    _add_io_options(read)

    batch = sub.add_parser("batch", help="read a folder or glob")
    batch.add_argument("inputs", nargs="+", metavar="FOLDER_OR_GLOB")
    _add_common_options(batch)
    _add_io_options(batch)

    info = sub.add_parser("info", help="print engine, model, and manifest information")
    _add_common_options(info)
    info.add_argument("--json", action="store_true")

    doctor = sub.add_parser("doctor", help="verify the runtime and bundled models")
    _add_common_options(doctor)
    doctor.add_argument("--json", action="store_true")
    doctor.add_argument(
        "--deep",
        action="store_true",
        help="also load the selected ONNX sessions",
    )

    serve = sub.add_parser("serve", help="run the HTTP service")
    _add_common_options(serve)
    serve.add_argument("--host", default=None, help="bind address (default: 127.0.0.1)")
    serve.add_argument("--port", type=int, default=None, help="bind port (default: 8090)")
    serve.add_argument(
        "--max-upload-mb",
        type=int,
        default=None,
        help="maximum upload size in MiB (default: 16)",
    )

    sub.add_parser("version", help="print the engine version")
    return parser


def _wants_json(argv: Sequence[str]) -> bool:
    return "--json" in argv


def _emit_error(
    command: str,
    args: Any,
    code: str,
    message: str,
    exit_code: int,
    json_output: bool,
    errors: Optional[list[dict]] = None,
) -> int:
    if json_output:
        print_json(error_envelope(command, code, message, exit_code=exit_code, errors=errors))
    else:
        print(f"error: {message}", file=sys.stderr)
    return exit_code


def _exit_for_errors(errors: list[dict], default: int = EXIT_IMAGE) -> int:
    codes = {item.get("code") for item in errors}
    if "model_error" in codes:
        return EXIT_MODEL
    if "inference_error" in codes:
        return EXIT_INFERENCE
    if "output_error" in codes:
        return EXIT_OUTPUT
    if "input_error" in codes or "not_found" in codes or "no_matches" in codes:
        return EXIT_INPUT
    if "image_error" in codes:
        return EXIT_IMAGE
    return default


def _cmd_read(args: Any, command: str) -> int:
    config = EngineConfig.from_args(args)
    engine = Engine(config)
    found, missing = discover_inputs(args.inputs)
    errors: list[dict] = list(missing)
    results: list[dict] = []

    if not found and not errors:
        errors.append(
            error_item("input_error", "no readable image inputs were provided")
        )

    for path in found:
        try:
            item = engine.read_path(
                path,
                save=config.save,
                out_dir=config.out,
            )
            results.append(item)
            if not args.json:
                _print_human_item(item)
        except ModelError as exc:
            errors.append(error_item("model_error", str(exc), image=str(path)))
            break
        except ImageError as exc:
            errors.append(error_item("image_error", str(exc), image=str(path)))
        except InferenceError as exc:
            errors.append(error_item("inference_error", str(exc), image=str(path)))
        except OutputError as exc:
            errors.append(error_item("output_error", str(exc), image=str(path)))

    exit_code = EXIT_OK if not errors else _exit_for_errors(errors)
    if args.json:
        print_json(read_envelope(results, errors, inputs=len(found), exit_code=exit_code))
    else:
        if errors:
            for item in errors:
                print(f"error: {item.get('message')}", file=sys.stderr)
        if not config.save and results:
            print("outputs: disabled (--no-save)", file=sys.stderr)
    return exit_code


def _print_human_item(item: dict) -> None:
    name = Path(item["image"]).name
    plates = item.get("plates", [])
    if not plates:
        print(f"{name}: no plate")
    for reading in plates:
        flag = "OK " if reading.get("valid") else "?? "
        text = reading.get("latin") or reading.get("raw") or ""
        print(
            f"{name}: {flag}{text}  arabic={reading.get('arabic', '')}  "
            f"conf={float(reading.get('confidence', 0.0)):.3f}  "
            f"{reading.get('reason', '')}"
        )
    saved = item.get("saved")
    if saved:
        print(f"  annotated: {saved.get('annotated')}")


def _cmd_info(args: Any) -> int:
    config = EngineConfig.from_args(args)
    selected = config.resolved_models_dir
    bundles = {}
    for name in paths.MODEL_ALIASES:
        bundles[name] = bundle_info(paths.bundle_alias_dir(name))
    manifest = paths.load_manifest()
    data = {
        "engine": engine_info(),
        "project": {"name": "SaudiPlate", "version": _project_version()},
        "runtime": runtime_info(),
        "config": config.as_dict(),
        "models": {
            "selected": config.models,
            "selected_dir": str(selected),
            "selected_exists": selected.is_dir(),
            "bundles": bundles,
        },
        "manifest": manifest,
        "http": {
            "endpoints": ["GET /", "GET /health", "GET /info", "POST /read"],
            "default_host": config.host,
            "default_port": config.port,
            "max_upload_bytes": config.max_upload_mb * 1024 * 1024,
        },
        "license": {
            "project": "AGPL-3.0-only",
            "license_file": str(paths.license_dir() / "LICENSE"),
            "notice_file": str(paths.license_dir() / "NOTICE"),
        },
    }
    if args.json:
        print_json(info_envelope(data))
        return EXIT_OK

    print(f"{ENGINE_NAME} {ENGINE_VERSION}")
    print(f"project: SaudiPlate {_project_version()}")
    print(f"frozen: {data['runtime']['python']['frozen']}")
    print(f"platform: {data['runtime']['platform']['system']} {data['runtime']['platform']['machine']}")
    print(f"python: {data['runtime']['python']['version']}")
    ort = data["runtime"].get("onnxruntime", {})
    print(f"onnxruntime: {ort.get('version', ort.get('error', 'missing'))}")
    print(f"opencv: {data['runtime'].get('opencv', {}).get('version', 'missing')}")
    print(f"models: {config.models} -> {selected}")
    for name, bundle in bundles.items():
        state = "ok" if bundle["exists"] else "missing"
        print(f"  {name}: {state}  chars={len(bundle['character_classes'])}")
    if manifest:
        print(f"manifest: {manifest.get('engine', {}).get('version', 'unknown')}")
    print("http: GET /health, GET /info, POST /read")
    return EXIT_OK


def _cmd_doctor(args: Any) -> int:
    config = EngineConfig.from_args(args)
    engine = Engine(config)
    checks = engine.check(deep=args.deep)
    for name in paths.MODEL_ALIASES:
        bundle = paths.bundle_alias_dir(name)
        checks.append(
            {
                "name": f"bundle:{name}",
                "ok": (bundle / "plate_det.onnx").is_file()
                and (bundle / "char_det.onnx").is_file()
                and (bundle / "char_classes.txt").is_file()
                and (bundle / "plate_classes.txt").is_file(),
                "detail": str(bundle),
                "severity": "error",
            }
        )

    hard = [item for item in checks if not item["ok"] and item["severity"] == "error"]
    errors = []
    if hard:
        errors.append(
            error_item(
                "doctor_failed",
                f"{len(hard)} required check(s) failed: "
                + ", ".join(item["name"] for item in hard),
            )
        )
    exit_code = EXIT_OK if not hard else EXIT_MODEL
    if args.json:
        print_json(doctor_envelope(checks, errors))
    else:
        for item in checks:
            if item["ok"]:
                mark = "ok  "
            elif item["severity"] == "warning":
                mark = "warn"
            else:
                mark = "FAIL"
            print(f"[{mark}] {item['name']}: {item['detail']}")
        if hard:
            print(f"doctor: {len(hard)} required check(s) failed", file=sys.stderr)
        else:
            print("doctor: all required checks passed")
    return exit_code


def _cmd_serve(args: Any) -> int:
    from .server import create_server

    config = EngineConfig.from_args(args)
    engine = Engine(config)
    engine.validate(deep=False)
    try:
        server = create_server(config, engine=engine)
    except OSError as exc:
        raise ConfigError(f"cannot bind {config.host}:{config.port}: {exc}") from exc

    host, port = server.server_address[:2]
    print(
        f"{ENGINE_NAME} {ENGINE_VERSION} listening on http://{host}:{port} "
        f"(models={config.models}, max upload={config.max_upload_mb} MiB)",
        file=sys.stderr,
        flush=True,
    )
    print(
        "endpoints: GET /, GET /health, GET /info, POST /read",
        file=sys.stderr,
        flush=True,
    )
    try:
        server.serve_forever(poll_interval=0.25)
    except KeyboardInterrupt:
        print("stopping", file=sys.stderr)
    finally:
        server.server_close()
    return EXIT_OK


def main(argv: Optional[List[str]] = None) -> int:
    raw_argv = list(sys.argv[1:] if argv is None else argv)
    try:
        sys.stdout.reconfigure(encoding="utf-8")
        sys.stderr.reconfigure(encoding="utf-8")
    except Exception:
        pass

    parser = build_parser()
    try:
        args = parser.parse_args(raw_argv)
    except UsageError as exc:
        if _wants_json(raw_argv):
            print_json(
                error_envelope(
                    "usage",
                    "usage_error",
                    str(exc),
                    exit_code=EXIT_USAGE,
                )
            )
        else:
            parser.print_usage(sys.stderr)
            print(f"{ENGINE_NAME}: error: {exc}", file=sys.stderr)
        return EXIT_USAGE
    except SystemExit as exc:  # --help / --version
        return int(exc.code or 0)

    if args.command is None:
        parser.print_help()
        return EXIT_OK
    if args.command == "version":
        print(_version_string())
        return EXIT_OK

    json_output = bool(getattr(args, "json", False))
    try:
        if args.command in ("read", "batch"):
            return _cmd_read(args, args.command)
        if args.command == "info":
            return _cmd_info(args)
        if args.command == "doctor":
            return _cmd_doctor(args)
        if args.command == "serve":
            return _cmd_serve(args)
        parser.print_help()
        return EXIT_USAGE
    except ConfigError as exc:
        return _emit_error(args.command, args, "invalid_config", str(exc), EXIT_USAGE, json_output)
    except ModelError as exc:
        return _emit_error(args.command, args, "model_error", str(exc), EXIT_MODEL, json_output)
    except InputError as exc:
        return _emit_error(args.command, args, "input_error", str(exc), EXIT_INPUT, json_output)
    except ImageError as exc:
        return _emit_error(args.command, args, "image_error", str(exc), EXIT_IMAGE, json_output)
    except InferenceError as exc:
        return _emit_error(args.command, args, "inference_error", str(exc), EXIT_INFERENCE, json_output)
    except OutputError as exc:
        return _emit_error(args.command, args, "output_error", str(exc), EXIT_OUTPUT, json_output)
    except EngineError as exc:
        return _emit_error(
            args.command, args, exc.code, str(exc), exc.exit_code, json_output
        )
    except KeyboardInterrupt:
        if json_output:
            print_json(
                error_envelope(
                    args.command,
                    "interrupted",
                    "interrupted by user",
                    exit_code=EXIT_INTERRUPTED,
                )
            )
        else:
            print("interrupted", file=sys.stderr)
        return EXIT_INTERRUPTED
    except Exception as exc:  # pragma: no cover - defensive boundary
        if os.environ.get("SAUDIPLATE_ENGINE_DEBUG", "").strip().lower() in (
            "1",
            "true",
            "yes",
            "on",
        ):
            raise
        return _emit_error(
            args.command,
            args,
            "internal_error",
            f"{type(exc).__name__}: {exc}",
            EXIT_ERROR,
            json_output,
        )


if __name__ == "__main__":
    raise SystemExit(main())
