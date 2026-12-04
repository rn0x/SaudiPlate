"""Call a local SaudiPlate API.

    pip install httpx
    python examples/api_client.py data/samples/images/sample_03.jpg
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import httpx


def _utf8_output() -> None:
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8")
        except (AttributeError, OSError):
            pass


def main() -> int:
    _utf8_output()
    ap = argparse.ArgumentParser()
    ap.add_argument("image")
    ap.add_argument("--url", default="http://127.0.0.1:8090/read")
    ap.add_argument("--assume-plate-crop", action="store_true")
    args = ap.parse_args()

    path = Path(args.image)
    with path.open("rb") as handle, httpx.Client(timeout=120) as client:
        response = client.post(
            args.url,
            params={"assume_plate_crop": str(args.assume_plate_crop).lower()},
            files={"file": (path.name, handle, "application/octet-stream")},
        )
    response.raise_for_status()
    print(json.dumps(response.json(), indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
