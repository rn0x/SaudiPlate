# Deployment

![Deployment topology](assets/deployment_topology.svg)

SaudiPlate is designed for local, CPU-only inference. The runtime does not need PyTorch, CUDA, or a GPU.

## PC deployment

### 1. Install

```powershell
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -e ".[api]"
```

Linux:

```bash
python3 -m venv .venv
source .venv/bin/activate
pip install -e ".[api]"
```

### 2. Choose a bundle

| Bundle | Use |
|---|---|
| `models/production` | Default; INT8, lower latency |
| `models/accuracy` | FP32, higher accuracy, slower |

Set the bundle for the API:

```powershell
$env:SAUDI_PLATE_MODELS = "models/production"
```

### 3. Run the API

```powershell
uvicorn saudi_plate.api:app --host 127.0.0.1 --port 8090
```

For a LAN-only service:

```powershell
uvicorn saudi_plate.api:app --host 0.0.0.0 --port 8090
```

Do not expose the demo server directly to the public internet. Put it behind a reverse proxy with authentication, upload limits, and rate limits.

### 4. Run the CLI

```powershell
saudi-plate read data\samples\images\sample_03.jpg --out runs\demo
```

### 5. Service notes

- The API loads the reader lazily and keeps it in memory.
- Set environment variables before starting the process.
- Use one worker per CPU-bound process; ONNX Runtime already uses threads.
- Log plate readings carefully; they may be personal data.
- Verify checksums before replacing models.

## Standalone engine (no Python on the target)

Build a one-file executable on the target OS/CPU with the local scripts:

```powershell
python -m pip install -e ".[engine]"
powershell -ExecutionPolicy Bypass -File scripts\engine\build_windows.ps1 -Smoke
```

```bash
python3 -m pip install -e ".[engine]"
bash scripts/engine/build_linux_x64.sh
bash scripts/engine/build_linux_arm64.sh
```

The artifacts are `dist/saudiplate-engine.exe`, `dist/saudiplate-engine`, and
`dist/saudiplate-engine-arm64`. PyInstaller and Nuitka do not cross-compile, so
each artifact must be built on its matching host. The executable embeds both
model bundles and the runtime; `--models PATH` can still select an external
bundle. It exposes `read`, `batch`, `info`, `doctor`, and `serve` with the same
`SAUDI_PLATE_*` environment variables and `{"image", "plates"}` HTTP contract.

```powershell
dist\saudiplate-engine.exe serve --host 127.0.0.1 --port 8090
dist\saudiplate-engine.exe doctor
```

See [standalone engine](engine.md) for the complete reference. The one-file
binary is AGPL-3.0-only, like the rest of the project.

## Orange Pi / ARM64

An Orange Pi Zero 2W (Allwinner H618, 4× Cortex-A53, 3.8 GiB RAM, Armbian
26.11, kernel 6.18.63) was measured with the production INT8 and accuracy FP32
bundles:

| Bundle | Threads | Pipeline median | Full reader median |
|---|---:|---:|---:|
| production INT8 | 4 | 1455 ms | 1443 ms |
| accuracy FP32 | 4 | 1899 ms | 1909 ms |

That is about **0.65 FPS** for the full INT8 reader, suitable for still images
and low-rate sampling rather than real-time 640×640 video. Peak thermal-zone
readings were **87.8 °C** (production) and **91.3 °C** (accuracy) at 4 threads
with passive cooling. Add a heatsink and fan for sustained use. Full thread
scaling and p95 numbers are in [benchmarks](benchmarks.md).

Porting steps:

1. Install 64-bit Python and `onnxruntime` for ARM64 Linux, or use the
   standalone `dist/saudiplate-engine-arm64` artifact.
2. Copy `models/production` (INT8) and the package.
3. Set the model directory for the API (the benchmark takes threads explicitly):

```bash
export SAUDI_PLATE_MODELS=models/production
export SAUDI_PLATE_THREADS=4
```

4. Run a fixed-image benchmark:

```bash
python scripts/benchmark.py \
  --plate-model models/production/plate_det.onnx \
  --char-model models/production/char_det.onnx \
  --images data/benchmark30 \
  --plate-imgsz 640 --char-imgsz 640 \
  --threads 4 --n 30 \
  --out runs/arm_benchmark.json
```

5. Report median, p95, board model, RAM, kernel, power mode, and cooling.

### ARM expectations

- INT8 is the right starting point.
- 4 threads is a reasonable first setting; tune to performance cores.
- Memory bandwidth and thermal throttling matter more than on a laptop.
- If the board is too slow, reduce input size only after re-exporting and re-validating. The shipped ONNX files are static 640.
- Skip frames or sample snapshots when using video on this class of board.

## Resource profile

| Item | Value |
|---|---:|
| Plate INT8 | 6.1 MB |
| Character INT8 | 5.6 MB |
| Plate FP32 | 12.8 MB |
| Character FP32 | 12.3 MB |
| Runtime | ONNX Runtime + OpenCV + NumPy |
| GPU | not required |

## Configuration

See [configuration](configuration.md) for environment variables and thresholds.

## What is not included

- Docker images.
- CI pipelines.
- Kubernetes manifests.
- Hosted multi-tenant hardening.

This is a local-first release. Add those layers for your own environment after a security review.

## Security checklist

- [ ] Verify `models/checksums.sha256`.
- [ ] Bind the API to localhost or a trusted LAN.
- [ ] Add authentication and upload limits before exposure.
- [ ] Do not log raw images by default.
- [ ] Treat plate numbers as potentially identifying data.
- [ ] Review [legal](legal.md) before deployment.
