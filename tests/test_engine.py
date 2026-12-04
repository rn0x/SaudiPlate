"""Tests for the standalone engine wrapper (no frozen artifact required)."""
from __future__ import annotations

import json
import threading
import urllib.error
import urllib.request
from pathlib import Path

import pytest

from saudiplate_engine.cli import main
from saudiplate_engine.config import EngineConfig
from saudiplate_engine.engine import discover_inputs
from saudiplate_engine.server import create_server

ROOT = Path(__file__).resolve().parents[1]
SAMPLE = ROOT / "data" / "samples" / "images" / "sample_03.jpg"
MODELS = ROOT / "models" / "production"
needs_models = pytest.mark.skipif(
    not (MODELS / "plate_det.onnx").is_file(),
    reason="production models are not present",
)


def _json_output(capsys) -> dict:
    captured = capsys.readouterr()
    return json.loads(captured.out)


REMOVED_KEYS = {
    "country",
    "country_ar",
    "layout",
    "plate_type",
    "plate_type_ar",
    "plate_type_confidence",
    "plate_color",
    "plate_strip_bbox",
    "plate_strip_side",
    "plate_symbol",
    "plate_class",
}


def _keys(value):
    if isinstance(value, dict):
        for key, item in value.items():
            yield key
            yield from _keys(item)
    elif isinstance(value, list):
        for item in value:
            yield from _keys(item)


def test_config_defaults():
    config = EngineConfig.defaults()
    assert config.models == "production"
    assert config.plate_imgsz == 640
    assert config.char_scales == (640,)
    assert config.char_strategy == "fallback"
    assert config.save is True
    assert not hasattr(config, "plate_classes")
    assert not hasattr(config, "char_classes")


def test_config_env_precedence(monkeypatch):
    monkeypatch.setenv("SAUDI_PLATE_MODELS", "accuracy")
    monkeypatch.setenv("SAUDI_PLATE_CHAR_SCALES", "640,512")
    monkeypatch.setenv("SAUDI_PLATE_CHAR_TTA", "true")
    monkeypatch.setenv("SAUDI_PLATE_NO_SAVE", "1")
    config = EngineConfig.from_args(object())
    assert config.models == "accuracy"
    assert config.char_scales == (640, 512)
    assert config.char_tta is True
    assert config.save is False


def test_discover_inputs_directory_and_glob(tmp_path):
    (tmp_path / "a.jpg").write_bytes(b"x")
    (tmp_path / "b.png").write_bytes(b"x")
    (tmp_path / "notes.txt").write_text("ignored")
    nested = tmp_path / "nested"
    nested.mkdir()
    (nested / "c.jpeg").write_bytes(b"x")

    found, missing = discover_inputs([str(tmp_path)])
    assert [path.name for path in found] == ["a.jpg", "b.png", "c.jpeg"]
    assert missing == []

    found, missing = discover_inputs([str(tmp_path / "*.png")])
    assert [path.name for path in found] == ["b.png"]
    assert missing == []


def test_cli_json_error_contract(capsys):
    code = main(["read", str(ROOT / "does-not-exist.jpg"), "--json", "--no-save"])
    assert code == 3
    payload = _json_output(capsys)
    assert payload["ok"] is False
    assert payload["exit_code"] == 3
    assert payload["errors"][0]["code"] == "not_found"


def test_cli_info_json(capsys):
    code = main(["info", "--json"])
    assert code == 0
    payload = _json_output(capsys)
    assert payload["ok"] is True
    assert payload["data"]["models"]["selected"] == "production"
    assert payload["data"]["manifest"]["class_order"]["character"][:10] == list("0123456789")
    assert REMOVED_KEYS.isdisjoint(_keys(payload))


@needs_models
def test_cli_read_matches_python_api(capsys):
    import cv2
    from saudi_plate.reader import SaudiPlateReader

    code = main(["read", str(SAMPLE), "--json", "--no-save"])
    assert code == 0
    payload = _json_output(capsys)
    cli_plates = payload["results"][0]["plates"]

    reader = SaudiPlateReader.from_models(MODELS)
    image = cv2.imread(str(SAMPLE))
    api_plates = [result.to_dict() for result in reader.read(image)]
    assert cli_plates == api_plates
    assert REMOVED_KEYS.isdisjoint(_keys(cli_plates))


@needs_models
def test_http_health_and_read():
    config = EngineConfig(models=str(MODELS))
    server = create_server(config, port=0)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    host, port = server.server_address[:2]
    base = f"http://{host}:{port}"
    try:
        with urllib.request.urlopen(base + "/health", timeout=10) as response:
            health = json.loads(response.read().decode("utf-8"))
        assert health["ok"] is True
        assert health["plate_model"] is True

        boundary = "----SaudiPlateEngineTest"
        body = (
            f"--{boundary}\r\n"
            'Content-Disposition: form-data; name="file"; filename="sample_03.jpg"\r\n'
            "Content-Type: image/jpeg\r\n\r\n"
        ).encode("utf-8") + SAMPLE.read_bytes() + f"\r\n--{boundary}--\r\n".encode("utf-8")
        request = urllib.request.Request(
            base + "/read",
            data=body,
            headers={"Content-Type": f"multipart/form-data; boundary={boundary}"},
            method="POST",
        )
        with urllib.request.urlopen(request, timeout=60) as response:
            payload = json.loads(response.read().decode("utf-8"))
        assert payload["image"] == "sample_03.jpg"
        assert payload["plates"][0]["latin"] == "7685GLD"
        assert REMOVED_KEYS.isdisjoint(_keys(payload))
    finally:
        server.shutdown()
        server.server_close()
        thread.join(timeout=5)


@needs_models
def test_http_rejects_oversized_upload():
    config = EngineConfig(models=str(MODELS), max_upload_mb=1)
    server = create_server(config, port=0)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    host, port = server.server_address[:2]
    try:
        request = urllib.request.Request(
            f"http://{host}:{port}/read",
            data=b"\0" * (1024 * 1024 + 1024),
            headers={"Content-Type": "image/jpeg"},
            method="POST",
        )
        with pytest.raises(urllib.error.HTTPError) as caught:
            urllib.request.urlopen(request, timeout=10)
        assert caught.value.code == 413
        assert json.loads(caught.value.read().decode("utf-8"))["code"] == "payload_too_large"
    finally:
        server.shutdown()
        server.server_close()
        thread.join(timeout=5)
