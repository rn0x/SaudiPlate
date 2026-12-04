"""Dependency-free HTTP service for ``saudiplate-engine serve``.

Endpoints
---------
``GET /``         small optional upload UI
``GET /health``   readiness and model presence
``GET /info``     engine, manifest, model, and runtime information
``POST /read``    multipart image upload (or raw ``image/*`` body)

The success payload for ``POST /read`` deliberately matches the existing
``saudi_plate.api`` contract: ``{"image": <filename>, "plates": [...]}``.
"""
from __future__ import annotations

import json
import os
import sys
import threading
import time
import traceback
from collections import OrderedDict
from email import policy
from email.parser import BytesParser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any, Mapping, Optional, Sequence
from urllib.parse import parse_qs, urlsplit

from . import ENGINE_NAME, ENGINE_VERSION, SCHEMA_VERSION, paths
from .config import ConfigError, EngineConfig, parse_query_overrides
from .engine import (
    Engine,
    ImageError,
    InferenceError,
    ModelError,
    bundle_info,
    decode_image_bytes,
    runtime_info,
)
from .output import dumps, engine_info

MAX_CACHED_ENGINES = 12
START_TIME = time.time()


class EnginePool:
    """Small LRU cache of readers keyed by the effective configuration."""

    def __init__(self, base_config: EngineConfig, base_engine: Optional[Engine] = None) -> None:
        self.base_config = base_config
        self._engines: "OrderedDict[tuple, Engine]" = OrderedDict()
        self._lock = threading.RLock()
        if base_engine is not None:
            self._engines[base_config.cache_key()] = base_engine

    def get(self, overrides: Mapping[str, Any] | None = None) -> Engine:
        config = self.base_config.with_overrides(overrides or {})
        key = config.cache_key()
        with self._lock:
            engine = self._engines.get(key)
            if engine is not None:
                self._engines.move_to_end(key)
                return engine
            engine = Engine(config)
            self._engines[key] = engine
            while len(self._engines) > MAX_CACHED_ENGINES:
                self._engines.popitem(last=False)
            return engine

    def loaded(self) -> bool:
        with self._lock:
            return bool(self._engines)


def _multipart_parts(body: bytes, content_type: str) -> tuple[dict[str, str], list[tuple[str, str, bytes]]]:
    header = (
        f"Content-Type: {content_type}\r\nMIME-Version: 1.0\r\n\r\n"
    ).encode("latin-1")
    message = BytesParser(policy=policy.default).parsebytes(header + body)
    if not message.is_multipart():
        raise ValueError("request is not multipart/form-data")
    fields: dict[str, str] = {}
    files: list[tuple[str, str, bytes]] = []
    for part in message.iter_parts():
        disposition = part.get("Content-Disposition", "")
        if "form-data" not in disposition:
            continue
        name = part.get_param("name", header="content-disposition") or ""
        filename = part.get_filename()
        payload = part.get_payload(decode=True)
        if isinstance(payload, str):
            payload = payload.encode("utf-8")
        payload = payload or b""
        if filename is not None or name == "file":
            files.append((name, filename or "upload", payload))
        elif name:
            charset = part.get_content_charset() or "utf-8"
            fields[name] = payload.decode(charset, errors="replace")
    return fields, files


INDEX_TEMPLATE = """<!doctype html>
<html lang="en">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>SaudiPlate engine</title>
<style>
body{font-family:system-ui,Segoe UI,sans-serif;background:#101418;color:#e8eef4;margin:0;padding:32px}
main{max-width:820px;margin:auto;background:#171d24;border:1px solid #26303a;border-radius:18px;padding:28px}
h1{font-size:26px;margin:0 0 6px}p{color:#9fb0c0}
label{display:block;margin:14px 0 6px;color:#c7d5e2}
input,select,button{font:inherit}
select,input[type=file]{background:#0c1116;color:#e8eef4;border:1px solid #26303a;border-radius:10px;padding:9px}
button{background:#2fbf71;color:#08130c;border:0;border-radius:10px;padding:10px 18px;font-weight:700;cursor:pointer;margin-top:14px}
pre{background:#0c1116;border:1px solid #26303a;border-radius:12px;padding:16px;overflow:auto;direction:ltr;text-align:left}
small{color:#7f93a5}
</style>
<main>
<h1>SaudiPlate engine</h1>
<p>Upload a vehicle image. The engine detects the plate and returns the Latin transliteration and Arabic display form. Maximum upload: __MAX_MB__ MiB.</p>
<form id="f">
  <label for="models">Model bundle</label>
  <select id="models" name="models">
    <option value="production">production (INT8)</option>
    <option value="accuracy">accuracy (FP32)</option>
  </select>
  <label for="file">Image</label>
  <input id="file" type="file" name="file" accept="image/*" required>
  <label><input id="crop" type="checkbox"> The image is already a tight plate crop</label>
  <button>Read plate</button>
</form>
<pre id="o">...</pre>
<small>GET /health &middot; GET /info &middot; POST /read</small>
<script>
const f=document.getElementById('f'),o=document.getElementById('o');
f.onsubmit=async e=>{e.preventDefault();o.textContent='Running inference...';
 const q=new URLSearchParams({models:document.getElementById('models').value,
   assume_plate_crop:document.getElementById('crop').checked?'1':'0'});
 const r=await fetch('/read?'+q.toString(),{method:'POST',body:new FormData(f)});
 let text=await r.text(); try{text=JSON.stringify(JSON.parse(text),null,2)}catch(_){}
 o.textContent=text;};
</script>
</main></html>"""


class EngineHTTPServer(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True


def _make_handler(pool: EnginePool, config: EngineConfig):
    class Handler(BaseHTTPRequestHandler):
        server_version = f"{ENGINE_NAME}/{ENGINE_VERSION}"
        sys_version = ""
        protocol_version = "HTTP/1.1"

        # ------------------------------------------------------------------
        # Low-level responses
        # ------------------------------------------------------------------
        def _headers(self, status: int, content_type: str, length: int) -> None:
            self.send_response(status)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(length))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-SaudiPlate-Engine", ENGINE_NAME)
            self.send_header("X-SaudiPlate-Version", ENGINE_VERSION)
            self.send_header("Access-Control-Allow-Origin", "*")
            self.send_header("Access-Control-Allow-Headers", "Content-Type")
            self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
            self.end_headers()

        def _send_json(self, payload: Any, status: int = 200) -> None:
            body = dumps(payload, pretty=True).encode("utf-8")
            self._headers(status, "application/json; charset=utf-8", len(body))
            self.wfile.write(body)

        def _send_html(self, payload: str, status: int = 200) -> None:
            body = payload.encode("utf-8")
            self._headers(status, "text/html; charset=utf-8", len(body))
            self.wfile.write(body)

        def _send_error_json(self, status: int, code: str, message: str) -> None:
            self._send_json({"error": message, "code": code}, status=status)

        def log_message(self, fmt: str, *args: Any) -> None:
            if os.environ.get("SAUDIPLATE_ENGINE_QUIET", "").strip().lower() in (
                "1",
                "true",
                "yes",
                "on",
            ):
                return
            sys.stderr.write(
                f"[{self.log_date_time_string()}] {self.address_string()} {fmt % args}\n"
            )

        def _query(self) -> dict[str, str]:
            return parse_query_overrides(parse_qs(urlsplit(self.path).query))

        def _discard_body(self, length: int) -> bool:
            """Consume a rejected request body so the client can read the 413.

            Closing a TCP socket with unread request data makes Windows send an
            RST, which can hide the response from the client.  Drain modest
            oversized bodies first; for very large bodies, stop at a bounded
            amount and let the connection close.
            """
            cap = min(length, max(8 * 1024 * 1024, config.max_upload_mb * 1024 * 1024 * 2))
            remaining = cap
            while remaining > 0:
                chunk = self.rfile.read(min(64 * 1024, remaining))
                if not chunk:
                    return False
                remaining -= len(chunk)
            return remaining == 0 and length <= cap

        def _read_body(self, limit: int) -> bytes:
            header = self.headers.get("Content-Length")
            if header is None:
                raise ValueError("Content-Length is required")
            try:
                length = int(header)
            except ValueError as exc:
                raise ValueError("invalid Content-Length") from exc
            if length < 0:
                raise ValueError("invalid Content-Length")
            if length > limit:
                self._discard_body(length)
                raise OverflowError(f"upload exceeds {limit} bytes")
            return self.rfile.read(length)

        # ------------------------------------------------------------------
        # Routes
        # ------------------------------------------------------------------
        def do_OPTIONS(self) -> None:  # noqa: N802
            self._headers(204, "text/plain; charset=utf-8", 0)

        def do_GET(self) -> None:  # noqa: N802
            path = urlsplit(self.path).path
            if path in ("/", "/index.html"):
                self._send_html(
                    INDEX_TEMPLATE.replace("__MAX_MB__", str(config.max_upload_mb)),
                )
                return
            if path == "/favicon.ico":
                self._headers(204, "image/x-icon", 0)
                return
            if path == "/health":
                self._send_json(self._health())
                return
            if path in ("/info", "/manifest"):
                self._send_json(self._info())
                return
            self._send_error_json(404, "not_found", f"unknown path: {path}")

        def do_POST(self) -> None:  # noqa: N802
            path = urlsplit(self.path).path
            if path != "/read":
                self._send_error_json(404, "not_found", f"unknown path: {path}")
                return
            try:
                self._handle_read()
            except OverflowError as exc:
                # The body was not consumed.  Closing avoids a reset when the
                # client is still writing and keeps the 413 response readable.
                self.close_connection = True
                self._send_error_json(413, "payload_too_large", str(exc))
            except ValueError as exc:
                self._send_error_json(400, "bad_request", str(exc))
            except ConfigError as exc:
                self._send_error_json(400, "invalid_config", str(exc))
            except ImageError as exc:
                self._send_error_json(400, "invalid_image", str(exc))
            except ModelError as exc:
                self._send_error_json(503, "model_error", str(exc))
            except InferenceError as exc:
                self._send_error_json(500, "inference_error", str(exc))
            except Exception as exc:  # pragma: no cover - defensive boundary
                if os.environ.get("SAUDIPLATE_ENGINE_DEBUG", "").strip().lower() in (
                    "1",
                    "true",
                    "yes",
                    "on",
                ):
                    traceback.print_exc()
                self._send_error_json(500, "internal_error", f"{type(exc).__name__}: {exc}")

        def _health(self) -> dict:
            selected = config.resolved_models_dir
            return {
                "ok": (selected / "plate_det.onnx").is_file()
                and (selected / "char_det.onnx").is_file(),
                "engine": engine_info(),
                "status": "ready" if pool.loaded() else "idle",
                "models": config.models,
                "models_dir": str(selected),
                "plate_model": (selected / "plate_det.onnx").is_file(),
                "char_model": (selected / "char_det.onnx").is_file(),
                "char_model_alt": (selected / "char_det_512.onnx").is_file(),
                "model_loaded": pool.loaded(),
                "uptime_s": round(time.time() - START_TIME, 3),
                "max_upload_bytes": config.max_upload_mb * 1024 * 1024,
            }

        def _info(self) -> dict:
            overrides = self._query()
            effective = config.with_overrides(overrides)
            bundles = {
                name: bundle_info(paths.bundle_alias_dir(name))
                for name in paths.MODEL_ALIASES
            }
            return {
                "schema": "saudiplate-engine/http-info/v1",
                "engine": engine_info(),
                "ok": True,
                "project": {"name": "SaudiPlate"},
                "runtime": runtime_info(),
                "config": effective.as_dict(),
                "models": {
                    "selected": effective.models,
                    "selected_dir": str(effective.resolved_models_dir),
                    "bundles": bundles,
                },
                "manifest": paths.load_manifest(),
                "http": {
                    "endpoints": ["GET /", "GET /health", "GET /info", "POST /read"],
                    "host": config.host,
                    "port": config.port,
                    "max_upload_bytes": config.max_upload_mb * 1024 * 1024,
                },
                "license": {"project": "AGPL-3.0-only"},
            }

        def _handle_read(self) -> None:
            content_type = self.headers.get("Content-Type", "")
            limit = config.max_upload_mb * 1024 * 1024
            body = self._read_body(limit)
            query = self._query()
            fields: dict[str, str] = {}
            filename = query.get("filename", "upload")

            if content_type.lower().startswith("multipart/form-data"):
                fields, files = _multipart_parts(body, content_type)
                if not files:
                    self._send_error_json(400, "missing_file", "multipart field 'file' is required")
                    return
                _, filename, body = files[0]
                filename = Path(filename).name or "upload"
            elif content_type.lower().startswith("image/"):
                filename = Path(filename).name or "upload"
            else:
                self._send_error_json(
                    415,
                    "unsupported_media_type",
                    "use multipart/form-data with a 'file' field or an image/* body",
                )
                return

            overrides = dict(query)
            overrides.pop("filename", None)
            for key, value in fields.items():
                # Form fields win over query parameters for the same option.
                if key != "file":
                    overrides[key] = value

            engine = pool.get(overrides)
            image = decode_image_bytes(body)
            plates = engine.read_image(image)
            self._send_json({"image": filename, "plates": plates})

    return Handler


def create_server(
    config: EngineConfig,
    engine: Optional[Engine] = None,
    host: Optional[str] = None,
    port: Optional[int] = None,
) -> EngineHTTPServer:
    pool = EnginePool(config, base_engine=engine)
    handler = _make_handler(pool, config)
    server = EngineHTTPServer((host or config.host, int(config.port if port is None else port)), handler)
    # Keep references alive for diagnostics and tests.
    server.engine_pool = pool  # type: ignore[attr-defined]
    server.engine_config = config  # type: ignore[attr-defined]
    return server
