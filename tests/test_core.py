"""Unit tests for plate normalisation and ONNX NMS helpers (no models needed)."""
from __future__ import annotations

import numpy as np
import pytest

from saudi_plate.classes import LATIN_CLASSES, parse_plate, to_arabic
from saudi_plate.detector import nms
from saudi_plate.reader import SaudiPlateReader


def test_class_list_is_27():
    assert len(LATIN_CLASSES) == 27
    assert LATIN_CLASSES[:10] == list("0123456789")


def test_parse_valid_digit_first():
    r = parse_plate("7873ELB", 0.9)
    assert r.valid
    assert r.latin == "7873ELB"
    assert r.digits == "7873"
    assert r.letters == "ELB"
    assert "٧٨٧٣" in r.arabic


def test_parse_valid_letter_first_reorders():
    r = parse_plate("ELB7873", 0.8)
    assert r.valid
    assert r.latin == "7873ELB"


def test_parse_three_digits():
    r = parse_plate("123ABD")
    assert r.valid
    assert r.latin == "123ABD"


def test_parse_invalid():
    r = parse_plate("12345ABC")
    assert not r.valid
    assert "expected" in r.reason


def test_parse_variable_saudi_formats():
    # Saudi plates are not limited to 3 letters + 3/4 digits.
    for text, digits, letters in (
        ("1A", "1", "A"),
        ("12ABD", "12", "ABD"),
        ("1234A", "1234", "A"),
        ("7XZ", "7", "XZ"),
    ):
        r = parse_plate(text)
        assert r.valid, text
        assert r.digits == digits
        assert r.letters == letters
        assert "non-standard" in r.reason


def test_reading_has_no_country_or_type_fields():
    payload = parse_plate("7873ELB", 0.9).to_dict()
    removed = {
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
    assert removed.isdisjoint(payload)


def test_parse_requires_both_digits_and_letters():
    assert not parse_plate("123").valid
    assert not parse_plate("ABC").valid
    assert not parse_plate("12345ABC").valid
    assert not parse_plate("1234ABDJ").valid


def test_arabic_mapping_z_is_meem():
    # م is transliterated as Z on Saudi plates.
    assert to_arabic("1234Z") == "م ١٢٣٤"


def test_nms_suppresses_overlap():
    boxes = np.array([[0, 0, 10, 10], [1, 1, 11, 11], [50, 50, 60, 60]], dtype=np.float32)
    scores = np.array([0.9, 0.8, 0.7], dtype=np.float32)
    cls = np.array([0, 0, 0], dtype=np.int64)
    keep = nms(boxes, scores, cls, 0.5)
    assert keep == [0, 2]


def test_nms_class_aware():
    boxes = np.array([[0, 0, 10, 10], [0, 0, 10, 10]], dtype=np.float32)
    scores = np.array([0.9, 0.8], dtype=np.float32)
    cls = np.array([0, 1], dtype=np.int64)
    keep = nms(boxes, scores, cls, 0.5)
    assert len(keep) == 2

def _capture_from_models(monkeypatch, tmp_path):
    captured = {}

    def fake_init(self, *args, **kwargs):
        captured["args"] = args
        captured.update(kwargs)

    monkeypatch.setattr(SaudiPlateReader, "__init__", fake_init)
    return captured


def test_from_models_loads_alt_for_saudi(monkeypatch, tmp_path):
    (tmp_path / "char_classes.txt").write_text("\n".join(LATIN_CLASSES) + "\n", encoding="utf-8")
    (tmp_path / "char_det_512.onnx").write_bytes(b"not-a-real-model")
    captured = _capture_from_models(monkeypatch, tmp_path)
    SaudiPlateReader.from_models(tmp_path)
    assert captured["char_model_alt"] == tmp_path / "char_det_512.onnx"
    assert "char_class_names" not in captured


def test_from_models_rejects_non_saudi_alphabet(monkeypatch, tmp_path):
    (tmp_path / "char_classes.txt").write_text(
        "\n".join(str(i) for i in range(10)) + "\nABCDEFGHIJKLMNOPQRSTUVWXYZ\n",
        encoding="utf-8",
    )
    _capture_from_models(monkeypatch, tmp_path)
    with pytest.raises(ValueError):
        SaudiPlateReader.from_models(tmp_path)
