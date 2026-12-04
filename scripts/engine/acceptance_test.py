#!/usr/bin/env python3
"""End-to-end acceptance checks for a built ``saudiplate-engine`` artifact.

Covers: both bundles, all eight samples, CLI/HTTP parity, external ``--models``,
batch, JSON errors, saving, ``/health``, ``/info``, ``/read``, and the upload
limit.  Run this on the target OS/CPU after building.
"""
from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))

from smoke_test import EXPECTED, free_port, multipart, run, terminate_tree  # noqa: E402

DEFAULT_SAMPLES = ROOT / "data" / "samples"


def fail(message: str) -> None:
    print(f"FAIL: {message}", file=sys.stderr)
    raise SystemExit(1)


def ok(message: str) -> None:
    print(f"ok: {message}")


def json_out(stdout: bytes) -> dict:
    return json.loads(stdout.decode("utf-8"))


def assert_expected(results: list[dict], require_first: bool = True) -> None:
    seen = {}
    for item in results:
        seen[Path(item["image"]).name] = [plate.get("latin") for plate in item.get("plates", [])]
    for name, expected in EXPECTED.items():
        plates = seen.get(name, [])
        if not plates:
            fail(f"no plate for {name}")
        if require_first and plates[0] != expected:
            fail(f"{name}: expected first {expected}, got {plates}")
        if expected not in plates:
            fail(f"{name}: expected {expected} somewhere in {plates}")


def read_cli(engine: Path, inputs: list[str], models: str | None, extra: list[str] | None = None) -> dict:
    command = [str(engine), "batch" if len(inputs) == 1 and Path(inputs[0]).is_dir() else "read"]
    command += inputs
    command += ["--json", "--no-save"]
    if models:
        command += ["--models", models]
    command += extra or []
    code, out, err = run(command)
    if code != 0:
        fail(f"CLI failed ({code}): {err.decode('utf-8', 'replace')}")
    return json_out(out)


class Server:
    def __init__(self, engine: Path, models: str | None, extra: list[str] | None = None):
        self.port = free_port()
        command = [
            str(engine),
            "serve",
            "--host",
            "127.0.0.1",
            "--port",
            str(self.port),
        ]
        if models:
            command += ["--models", models]
        command += extra or []
        self.process = subprocess.Popen(
            command,
            cwd=str(ROOT),
            stdout=subprocess.DEVNULL,
            stderr=subprocess.PIPE,
            env={k: v for k, v in os.environ.items() if k not in ("PYTHONPATH", "PYTHONHOME")},
        )
        self.base = f"http://127.0.0.1:{self.port}"
        self._wait()

    def _wait(self) -> None:
        for _ in range(80):
            try:
                self.get("/health")
                return
            except (urllib.error.URLError, ConnectionError, TimeoutError):
                if self.process.poll() is not None:
                    break
                time.sleep(0.25)
        error = self.process.stderr.read().decode("utf-8", "replace") if self.process.stderr else ""
        fail(f"server did not start: {error}")

    def get(self, path: str) -> dict:
        with urllib.request.urlopen(self.base + path, timeout=15) as response:
            return json.loads(response.read().decode("utf-8"))

    def read(self, image: Path, query: str = "") -> tuple[int, dict]:
        body, content_type = multipart(image.read_bytes(), image.name)
        request = urllib.request.Request(
            self.base + "/read" + query,
            data=body,
            headers={"Content-Type": content_type},
            method="POST",
        )
        with urllib.request.urlopen(request, timeout=90) as response:
            return response.status, json.loads(response.read().decode("utf-8"))

    def close(self) -> None:
        terminate_tree(self.process)


def test_no_python_source(engine: Path, samples: Path) -> None:
    with tempfile.TemporaryDirectory(prefix="saudiplate-nopython-") as tmp:
        env = {
            "PATH": os.pathsep.join(
                [str(Path(os.environ.get("SystemRoot", "C:\\Windows")) / "System32")]
                if os.name == "nt"
                else ["/usr/bin", "/bin"]
            ),
            "TEMP": tmp,
            "TMP": tmp,
        }
        if os.name == "nt":
            env["SystemRoot"] = os.environ.get("SystemRoot", r"C:\Windows")
            env["WINDIR"] = env["SystemRoot"]
        # Explicit environment: no PYTHONPATH, PYTHONHOME, or source tree.
        completed = subprocess.run(
            [str(engine), "info", "--json"],
            cwd=tmp,
            capture_output=True,
            timeout=60,
            env=env,
        )
        if completed.returncode != 0:
            fail(f"isolated info failed ({completed.returncode}): {completed.stderr.decode('utf-8', 'replace')}")
        payload = json.loads(completed.stdout.decode("utf-8"))
        if not payload.get("ok"):
            fail("isolated info reported ok=false")
        data = payload.get("data", {})
        manifest = data.get("manifest")
        if not isinstance(manifest, dict):
            fail("isolated info has no bundled manifest")
        if list(manifest.get("class_order", {})) != ["detector", "character"]:
            fail(f"isolated manifest class_order is {manifest.get('class_order')}")
        # A one-file build removes its extraction directory when the process
        # exits, so only the path shape is observable here.  The archive
        # listing is checked separately by the build smoke test.
        for key, name in (("license_file", "LICENSE"), ("notice_file", "NOTICE")):
            path = Path(data.get("license", {}).get(key, ""))
            if path.name != name or "licenses" not in path.parts:
                fail(f"isolated info {key} has an unexpected path: {path}")
        ok("runs from a temp directory with a minimal environment")


def test_bundles(engine: Path, samples: Path) -> None:
    for models in ("production", "accuracy"):
        payload = read_cli(engine, [str(samples / "images")], models)
        if not payload.get("ok"):
            fail(f"{models}: read envelope ok=false")
        assert_expected(payload["results"], require_first=True)
        ok(f"CLI sample readings: {models}")


def test_cli_http_parity(engine: Path, samples: Path) -> None:
    cli = read_cli(engine, [str(samples / "images")], "production")
    server = Server(engine, "production")
    try:
        health = server.get("/health")
        if not health.get("ok"):
            fail(f"/health not ok: {health}")
        info = server.get("/info")
        if not info.get("ok"):
            fail("/info not ok")
        if not info.get("manifest"):
            fail("/info has no manifest")
        by_name = {Path(item["image"]).name: item["plates"] for item in cli["results"]}
        for image in sorted((samples / "images").glob("*.jpg")):
            status, payload = server.read(image)
            if status != 200:
                fail(f"/read {image.name} returned {status}")
            if payload.get("plates") != by_name[image.name]:
                fail(f"CLI/HTTP plate mismatch for {image.name}")
        status, payload = server.read(samples / "images" / "sample_03.jpg", "?models=accuracy")
        if status != 200 or not payload.get("plates"):
            fail("HTTP accuracy override failed")
        ok("CLI/HTTP parity for all eight samples")
    finally:
        server.close()


def test_external_models(engine: Path, samples: Path, work: Path) -> None:
    source = ROOT / "models" / "production"
    external = work / "external-production"
    shutil.copytree(source, external)
    bundled = read_cli(engine, [str(samples / "images" / "sample_03.jpg")], "production")
    outside = read_cli(engine, [str(samples / "images" / "sample_03.jpg")], str(external))
    if bundled["results"][0]["plates"] != outside["results"][0]["plates"]:
        fail("external --models changed the reading")
    ok(f"external --models: {external}")


def test_batch_json_errors_and_saving(engine: Path, samples: Path, work: Path) -> None:
    payload = read_cli(engine, [str(samples / "images")], "production")
    if len(payload["results"]) != 8:
        fail(f"batch returned {len(payload['results'])} results")
    if payload["summary"]["plates"] < 8:
        fail(f"batch found only {payload['summary']['plates']} plates")

    code, out, _ = run([str(engine), "read", str(work / "missing.jpg"), "--json", "--no-save"])
    if code != 3:
        fail(f"missing input exit {code}, expected 3")
    error = json_out(out)
    if error.get("ok") or error["errors"][0]["code"] != "not_found":
        fail(f"missing input error envelope: {error}")

    invalid = work / "invalid.jpg"
    invalid.write_text("not an image", encoding="utf-8")
    code, out, _ = run([str(engine), "read", str(invalid), "--json", "--no-save"])
    if code != 4:
        fail(f"invalid image exit {code}, expected 4")
    error = json_out(out)
    if error["errors"][0]["code"] != "image_error":
        fail(f"invalid image error code: {error}")

    out_dir = work / "annotated"
    code, out, _ = run(
        [
            str(engine),
            "read",
            str(samples / "images" / "sample_03.jpg"),
            "--json",
            "--out",
            str(out_dir),
        ]
    )
    if code != 0:
        fail(f"saving read failed ({code})")
    saved = json_out(out)["results"][0]["saved"]
    if not saved or not Path(saved["annotated"]).is_file():
        fail(f"annotated output missing: {saved}")
    if not saved.get("crops"):
        fail("plate crop missing")
    ok("batch, JSON errors, and annotated saving")


def test_upload_limit(engine: Path, samples: Path) -> None:
    server = Server(engine, "production", ["--max-upload-mb", "1"])
    try:
        request = urllib.request.Request(
            server.base + "/read",
            data=b"\0" * (1024 * 1024 + 1024),
            headers={"Content-Type": "image/jpeg"},
            method="POST",
        )
        try:
            urllib.request.urlopen(request, timeout=10)
            fail("oversized upload was accepted")
        except urllib.error.HTTPError as exc:
            if exc.code != 413:
                fail(f"oversized upload returned {exc.code}, expected 413")
        ok("upload limit returns 413")
    finally:
        server.close()


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--engine", type=Path, required=True)
    parser.add_argument("--samples", type=Path, default=DEFAULT_SAMPLES)
    parser.add_argument("--skip-isolation", action="store_true")
    args = parser.parse_args(argv)

    engine = args.engine.resolve()
    samples = args.samples.resolve()
    if not engine.is_file():
        fail(f"engine executable not found: {engine}")
    if not (samples / "images" / "sample_03.jpg").is_file():
        fail(f"samples not found: {samples}")

    if not args.skip_isolation:
        test_no_python_source(engine, samples)
    test_bundles(engine, samples)
    test_cli_http_parity(engine, samples)
    with tempfile.TemporaryDirectory(prefix="saudiplate-accept-") as tmp:
        work = Path(tmp)
        test_external_models(engine, samples, work)
        test_batch_json_errors_and_saving(engine, samples, work)
    test_upload_limit(engine, samples)
    print("acceptance: all checks passed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
