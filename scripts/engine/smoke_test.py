#!/usr/bin/env python3
"""Smoke-test a built engine executable (CLI, JSON, batch, and HTTP).

This script is a developer/acceptance helper.  It runs the artifact as a
subprocess; the artifact itself does not need Python installed.
"""
from __future__ import annotations

import argparse
import json
import os
import socket
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_SAMPLES = ROOT / "data" / "samples"
EXPECTED = {
    "sample_01.jpg": "4311LRR",
    "sample_02.jpg": "5387KSR",
    "sample_03.jpg": "7685GLD",
    "sample_04.jpg": "5422KSD",
    "sample_05.jpg": "7009GHD",
    "sample_06.jpg": "6561TSS",
    "sample_07.jpg": "5105ZHA",
    "sample_08.jpg": "5297XZR",
}


def run(command: list[str], cwd: Path = ROOT, timeout: int = 300) -> tuple[int, bytes, bytes]:
    env = os.environ.copy()
    env.pop("PYTHONPATH", None)
    env.pop("PYTHONHOME", None)
    completed = subprocess.run(
        command,
        cwd=str(cwd),
        capture_output=True,
        timeout=timeout,
        env=env,
    )
    return completed.returncode, completed.stdout, completed.stderr


def json_stdout(stdout: bytes) -> dict:
    return json.loads(stdout.decode("utf-8"))


def fail(message: str) -> None:
    print(f"FAIL: {message}", file=sys.stderr)
    raise SystemExit(1)


def free_port() -> int:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        sock.bind(("127.0.0.1", 0))
        return int(sock.getsockname()[1])


def terminate_tree(process: subprocess.Popen) -> None:
    """Stop a one-file executable and any PyInstaller child process."""
    if process.poll() is not None:
        return
    if os.name == "nt":
        subprocess.run(
            ["taskkill", "/PID", str(process.pid), "/T", "/F"],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            check=False,
        )
    else:
        process.terminate()
    try:
        process.wait(timeout=5)
    except subprocess.TimeoutExpired:
        process.kill()
        try:
            process.wait(timeout=5)
        except subprocess.TimeoutExpired:
            pass


def multipart(image: bytes, filename: str) -> tuple[bytes, str]:
    boundary = "----SaudiPlateEngineSmokeBoundary"
    body = (
        f"--{boundary}\r\n"
        f'Content-Disposition: form-data; name="file"; filename="{filename}"\r\n'
        "Content-Type: application/octet-stream\r\n\r\n"
    ).encode("utf-8") + image + f"\r\n--{boundary}--\r\n".encode("utf-8")
    return body, f"multipart/form-data; boundary={boundary}"


def test_cli(engine: Path, samples: Path, models: str | None) -> None:
    code, out, err = run([str(engine), "--version"])
    if code != 0 or b"saudiplate-engine" not in out:
        fail(f"--version failed ({code}): {err.decode('utf-8', 'replace')}")

    model_args = ["--models", models] if models else []
    read_args = [*model_args, "--no-save"]

    code, out, err = run([str(engine), "info", "--json", *model_args])
    if code != 0:
        fail(f"info failed ({code}): {err.decode('utf-8', 'replace')}")
    info = json_stdout(out)
    if not info.get("ok"):
        fail("info reported ok=false")

    code, out, err = run([str(engine), "doctor", "--json", *model_args])
    if code != 0:
        fail(f"doctor failed ({code}): {err.decode('utf-8', 'replace')}")
    doctor = json_stdout(out)
    if not doctor.get("ok"):
        fail("doctor reported ok=false")

    target = samples / "images" / "sample_03.jpg"
    code, out, err = run([str(engine), "read", str(target), "--json", *read_args])
    if code != 0:
        fail(f"read failed ({code}): {err.decode('utf-8', 'replace')}")
    payload = json_stdout(out)
    plates = payload["results"][0]["plates"]
    if not plates or plates[0]["latin"] != EXPECTED[target.name]:
        fail(f"unexpected read: {plates[:1]}")

    code, out, err = run([str(engine), "batch", str(samples / "images"), "--json", *read_args])
    if code != 0:
        fail(f"batch failed ({code}): {err.decode('utf-8', 'replace')}")
    batch = json_stdout(out)
    seen = {}
    for item in batch["results"]:
        seen[Path(item["image"]).name] = [plate["latin"] for plate in item["plates"]]
    for name, expected in EXPECTED.items():
        if expected not in seen.get(name, []):
            fail(f"batch missing {expected} for {name}: {seen.get(name)}")

    code, _, _ = run([str(engine), "read", str(samples / "images" / "missing.jpg"), "--json", *read_args])
    if code != 3:
        fail(f"missing input should exit 3, got {code}")

    print("CLI smoke: ok")


def http_json(url: str) -> dict:
    with urllib.request.urlopen(url, timeout=10) as response:
        return json.loads(response.read().decode("utf-8"))


def test_http(engine: Path, samples: Path, models: str | None) -> None:
    port = free_port()
    command = [
        str(engine),
        "serve",
        "--host",
        "127.0.0.1",
        "--port",
        str(port),
    ]
    if models:
        command += ["--models", models]
    env = os.environ.copy()
    env.pop("PYTHONPATH", None)
    env.pop("PYTHONHOME", None)
    process = subprocess.Popen(
        command,
        cwd=str(ROOT),
        stdout=subprocess.DEVNULL,
        stderr=subprocess.PIPE,
        env=env,
    )
    base = f"http://127.0.0.1:{port}"
    try:
        health = None
        for _ in range(60):
            try:
                health = http_json(base + "/health")
                break
            except (urllib.error.URLError, ConnectionError, TimeoutError):
                if process.poll() is not None:
                    break
                time.sleep(0.25)
        if health is None:
            error = process.stderr.read().decode("utf-8", "replace") if process.stderr else ""
            fail(f"server did not start: {error}")
        if not health.get("ok"):
            fail(f"health not ok: {health}")

        info = http_json(base + "/info")
        if not info.get("ok"):
            fail("HTTP /info reported ok=false")

        image_path = samples / "images" / "sample_03.jpg"
        body, content_type = multipart(image_path.read_bytes(), image_path.name)
        request = urllib.request.Request(
            base + "/read",
            data=body,
            headers={"Content-Type": content_type},
            method="POST",
        )
        with urllib.request.urlopen(request, timeout=60) as response:
            payload = json.loads(response.read().decode("utf-8"))
        if payload.get("image") != image_path.name:
            fail(f"HTTP image name mismatch: {payload.get('image')}")
        plates = payload.get("plates") or []
        if not plates or plates[0].get("latin") != EXPECTED[image_path.name]:
            fail(f"HTTP read mismatch: {plates[:1]}")

        request = urllib.request.Request(
            base + "/read",
            data=b"not an image",
            headers={"Content-Type": "application/octet-stream"},
            method="POST",
        )
        try:
            urllib.request.urlopen(request, timeout=10)
            fail("HTTP accepted an unsupported content type")
        except urllib.error.HTTPError as exc:
            if exc.code != 415:
                fail(f"expected HTTP 415, got {exc.code}")
        print("HTTP smoke: ok")
    finally:
        terminate_tree(process)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--engine", type=Path, required=True)
    parser.add_argument("--samples", type=Path, default=DEFAULT_SAMPLES)
    parser.add_argument("--models", default=None, choices=["production", "accuracy"])
    parser.add_argument("--skip-http", action="store_true")
    args = parser.parse_args(argv)

    engine = args.engine.resolve()
    if not engine.is_file():
        fail(f"engine executable not found: {engine}")
    if not (args.samples / "images" / "sample_03.jpg").is_file():
        fail(f"samples not found: {args.samples}")

    test_cli(engine, args.samples, args.models)
    if not args.skip_http:
        test_http(engine, args.samples, args.models)
    print(f"smoke test passed: {engine}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
