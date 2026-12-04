#!/usr/bin/env python3
"""Build the standalone ``saudiplate-engine`` on the current machine.

PyInstaller is the primary builder.  ``--nuitka`` is the documented fallback
for Linux ARM64 when PyInstaller cannot package the ONNX Runtime/OpenCV
wheels.  PyInstaller and Nuitka do not cross-compile: run this script on the
target OS and CPU architecture.  No Docker or CI is involved.
"""
from __future__ import annotations

import argparse
import os
import platform
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "src"
ENTRYPOINT = ROOT / "scripts" / "engine" / "entrypoint.py"
DIST = ROOT / "dist"

TARGETS = {
    "windows-x64": ("saudiplate-engine", "windows"),
    "linux-x64": ("saudiplate-engine", "linux"),
    "linux-arm64": ("saudiplate-engine-arm64", "linux"),
}

EXCLUDES = [
    "torch",
    "torchvision",
    "ultralytics",
    "matplotlib",
    "PIL",
    "Pillow",
    "pandas",
    "scipy",
    "sklearn",
    "onnx",
    "fastapi",
    "uvicorn",
    "starlette",
    "pydantic",
    "httpx",
    "pytest",
    "IPython",
    "notebook",
    "jupyter",
]


def normalized_host() -> str:
    system = platform.system().lower()
    machine = platform.machine().lower()
    if system == "windows":
        return "windows-x64" if machine in ("amd64", "x86_64") else f"windows-{machine}"
    if system == "linux":
        if machine in ("x86_64", "amd64"):
            return "linux-x64"
        if machine in ("aarch64", "arm64"):
            return "linux-arm64"
        return f"linux-{machine}"
    if system == "darwin":
        return f"macos-{machine}"
    return f"{system}-{machine}"


def add_data_arg(source: Path, destination: str) -> str:
    return f"{source}{os.pathsep}{destination}"


def add_file_data_arg(source: Path, destination: str, destination_name: str | None = None) -> str:
    """Add one file to a PyInstaller destination directory.

    PyInstaller treats the right side of ``--add-data`` as a directory.  Copy a
    file with the desired name into a staging directory when the source name
    differs, so the archive gets an actual file instead of a nested directory.
    """
    name = destination_name or source.name
    staged = source
    if name != source.name:
        staged = ROOT / "build" / "engine-data" / destination / name
        staged.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, staged)
    return add_data_arg(staged, destination)


def ensure_import(module: str, package: str, install: bool) -> None:
    try:
        __import__(module)
    except Exception as exc:
        if install:
            subprocess.run(
                [sys.executable, "-m", "pip", "install", "-e", str(ROOT), package],
                cwd=ROOT,
                check=True,
            )
            return
        raise SystemExit(
            f"missing build dependency '{package}' ({exc}).\n"
            f"Install it with:\n  {sys.executable} -m pip install -e . \"{package}\""
        )


def common_data_args() -> list[str]:
    args: list[str] = []
    for name in ("production", "accuracy"):
        args += ["--add-data", add_data_arg(ROOT / "models" / name, f"models/{name}")]
    args += [
        "--add-data",
        add_file_data_arg(ROOT / "models" / "engine_manifest.json", "models"),
        "--add-data",
        add_file_data_arg(ROOT / "LICENSE", "licenses"),
        "--add-data",
        add_file_data_arg(ROOT / "NOTICE", "licenses"),
        "--add-data",
        add_file_data_arg(
            ROOT / "docs" / "third_party_notices.md",
            "licenses",
            "THIRD_PARTY_NOTICES.md",
        ),
        "--add-data",
        add_file_data_arg(ROOT / "docs" / "engine.md", "docs"),
    ]
    return args


def build_pyinstaller(name: str, target: str, install: bool, clean: bool) -> Path:
    ensure_import("PyInstaller", "pyinstaller>=6.0", install)
    work = ROOT / "build" / f"engine-{target}"
    work.mkdir(parents=True, exist_ok=True)
    DIST.mkdir(parents=True, exist_ok=True)

    command = [
        sys.executable,
        "-m",
        "PyInstaller",
        "--noconfirm",
        "--onefile",
        "--console",
        "--name",
        name,
        "--distpath",
        str(DIST),
        "--workpath",
        str(work),
        "--specpath",
        str(work),
        "--paths",
        str(SRC),
        "--hidden-import",
        "onnxruntime",
        "--hidden-import",
        "onnxruntime.capi._pybind_state",
        "--hidden-import",
        "cv2",
        "--hidden-import",
        "numpy",
        "--collect-binaries",
        "onnxruntime",
        *common_data_args(),
    ]
    if clean:
        command.append("--clean")
    for module in EXCLUDES:
        command += ["--exclude-module", module]
    command.append(str(ENTRYPOINT))

    print("running:", " ".join(command), flush=True)
    subprocess.run(command, cwd=ROOT, check=True)
    artifact = DIST / (name + ".exe" if os.name == "nt" else name)
    if not artifact.is_file():
        raise SystemExit(f"build finished but artifact is missing: {artifact}")
    return artifact


def build_nuitka(name: str, target: str, install: bool) -> Path:
    ensure_import("nuitka", "nuitka", install)
    DIST.mkdir(parents=True, exist_ok=True)
    work = ROOT / "build" / f"nuitka-{target}"
    work.mkdir(parents=True, exist_ok=True)

    command = [
        sys.executable,
        "-m",
        "nuitka",
        "--onefile",
        "--assume-yes-for-downloads",
        "--remove-output",
        "--output-dir",
        str(DIST),
        "--output-filename",
        name,
        "--include-package",
        "saudi_plate",
        "--include-package",
        "saudiplate_engine",
        "--include-package",
        "onnxruntime",
        "--include-package",
        "cv2",
        "--enable-plugin",
        "numpy",
        "--include-data-dir",
        f"{ROOT / 'models' / 'production'}=models/production",
        "--include-data-dir",
        f"{ROOT / 'models' / 'accuracy'}=models/accuracy",
        "--include-data-file",
        f"{ROOT / 'models' / 'engine_manifest.json'}=models/engine_manifest.json",
        "--include-data-file",
        f"{ROOT / 'LICENSE'}=licenses/LICENSE",
        "--include-data-file",
        f"{ROOT / 'NOTICE'}=licenses/NOTICE",
        "--include-data-file",
        f"{ROOT / 'docs' / 'third_party_notices.md'}=licenses/THIRD_PARTY_NOTICES.md",
        "--include-data-file",
        f"{ROOT / 'docs' / 'engine.md'}=docs/engine.md",
        "--nofollow-import-to=torch,torchvision,ultralytics,matplotlib,PIL,pandas,scipy,sklearn,onnx,fastapi,uvicorn,starlette,pydantic,httpx,pytest",
        str(ENTRYPOINT),
    ]
    print("running:", " ".join(command), flush=True)
    subprocess.run(command, cwd=ROOT, check=True)
    suffix = ".exe" if os.name == "nt" else ""
    artifact = DIST / (name + suffix)
    if not artifact.is_file():
        # Nuitka may add .bin on some ARM distributions.
        candidates = list(DIST.glob(name + "*"))
        if not candidates:
            raise SystemExit(f"build finished but artifact is missing: {artifact}")
        artifact = candidates[0]
    return artifact


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--target",
        choices=sorted(TARGETS) + ["auto"],
        default="auto",
        help="target name; must match the current OS/CPU because these builders do not cross-compile",
    )
    parser.add_argument("--nuitka", action="store_true", help="use Nuitka instead of PyInstaller")
    parser.add_argument("--name", default=None, help="override executable name")
    parser.add_argument("--install-deps", action="store_true", help="pip install missing build dependencies")
    parser.add_argument("--no-clean", action="store_true", help="do not pass --clean to PyInstaller")
    parser.add_argument("--smoke", action="store_true", help="run the artifact smoke test after building")
    args = parser.parse_args(argv)

    host = normalized_host()
    target = host if args.target == "auto" else args.target
    if target not in TARGETS:
        raise SystemExit(f"unsupported target {target!r}; supported: {', '.join(TARGETS)}")
    if target != host:
        raise SystemExit(
            f"cannot build {target} on {host}: PyInstaller/Nuitka do not cross-compile.\n"
            "Run this script on the target machine (or a matching native builder)."
        )

    default_name, _ = TARGETS[target]
    name = args.name or default_name

    # Keep the checked-in manifest in sync with the models before freezing.
    subprocess.run(
        [sys.executable, str(ROOT / "scripts" / "engine" / "make_manifest.py")],
        cwd=ROOT,
        check=True,
    )

    if args.nuitka:
        artifact = build_nuitka(name, target, args.install_deps)
    else:
        artifact = build_pyinstaller(name, target, args.install_deps, clean=not args.no_clean)

    size_mb = artifact.stat().st_size / (1024 * 1024)
    print(f"built: {artifact} ({size_mb:.1f} MiB)")
    if args.smoke:
        command = [sys.executable, str(ROOT / "scripts" / "engine" / "smoke_test.py"), "--engine", str(artifact)]
        subprocess.run(command, cwd=ROOT, check=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
