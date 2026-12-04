# Benchmarks

![Latency](assets/latency_benchmark.png)

## Reference machine

| Item | Value |
|---|---|
| CPU | Intel Core i5-12450H |
| Execution provider | `CPUExecutionProvider` |
| Threads | 4 |
| Plate input | 640 |
| Character input | 640 |
| Test images | 839 |
| Runs | 30 after 2 warm-up runs |
| Statistic | median; p95 also reported |

## Results

| Stage | FP32 median | INT8 median |
|---|---:|---:|
| Plate detector | 56.36 ms | 32.70 ms |
| Character detector | 50.85 ms | 32.33 ms |
| Plate + character pipeline | 99.12 ms | 64.74 ms |

| INT8 detail | Value |
|---|---:|
| Median | 64.74 ms |
| p95 | 69.88 ms |
| Throughput | 15.42 FPS |

FP32 shows occasional large outliers on this laptop. The median and p95 are both reported; a single mean would be misleading.

## Orange Pi Zero 2W (ARM64)

Measured on **2026-11-30** with the INT8 production and FP32 accuracy bundles.

| Item | Value |
|---|---|
| Board | Orange Pi Zero 2W |
| SoC | Allwinner H618 |
| CPU | 4× ARM Cortex-A53, up to 1416 MHz |
| RAM | 3.8 GiB |
| OS / kernel | Armbian 26.11.0-trunk.130 trixie / 6.18.63-current-sunxi64 |
| Runtime | Python 3.13.5, ONNX Runtime 1.32.0, OpenCV 5.1.0, NumPy 2.5.5 |
| Execution provider | `CPUExecutionProvider` |
| Governor | `performance` during the run; `ondemand` restored afterwards |
| Cooling | passive, no fan; ambient temperature not controlled |
| Image set | 30 frames from the local `plate_det` test split |
| Runs | 30 after 2 warm-up runs |
| Input | plate 640, character 640 |
| Stage timing | plate detector + first character pass; parser excluded |
| Full reader | `SaudiPlateReader.read()`, including parsing and fallback |

### Thread scaling

Median milliseconds. The pipeline column is the plate detector plus the first
character pass.

| Bundle | Threads | Plate | Character | Pipeline | Pipeline + TTA |
|---|---:|---:|---:|---:|---:|
| production INT8 | 1 | 1802.93 | 1706.78 | 3509.85 | 5215.56 |
| production INT8 | 2 | 993.52 | 948.27 | 1941.68 | 2889.00 |
| production INT8 | 4 | 733.39 | 719.37 | 1455.24 | 2042.81 |
| accuracy FP32 | 1 | 2544.84 | 2436.82 | 4981.83 | 7417.27 |
| accuracy FP32 | 2 | 1378.81 | 1322.35 | 2701.13 | 4022.04 |
| accuracy FP32 | 4 | 957.71 | 945.23 | 1898.99 | 2719.49 |

Four threads are clearly best. On the production bundle, two threads are about
**1.81×** faster than one, and four threads are about **2.41×** faster than one.
The board does not scale close to 4× because the Cortex-A53 cores share memory
bandwidth and the SoC is thermally limited under sustained load.

### Full reader

Full `read()` latency at **4 threads**, including plate detection, character
reading, fallback logic, and parsing:

| Bundle | Median | p95 | Throughput |
|---|---:|---:|---:|
| production INT8 | 1442.76 ms | 2612.05 ms | 0.65 FPS |
| accuracy FP32 | 1908.85 ms | 3538.53 ms | 0.48 FPS |

The full-reader p95 is dominated by a small number of images that trigger a
retry/fallback path. The median is the better estimate for a typical frame; the
p95 shows the cost of the slow path on this board. Production INT8 is about
**1.32×** faster than FP32 at 4 threads.

### Thermal observations

| Stage run | Peak CPU thermal zone | Frequency at end |
|---|---:|---:|
| production INT8, 4 threads | 87.8 °C | 1416 MHz |
| accuracy FP32, 4 threads | 91.3 °C | 1416 MHz |

The separate full-reader runs reached 89.2 °C (production) and 89.3 °C
(accuracy). The reported CPU frequency stayed at 1416 MHz at the end of each
stage run. The board was still hot after the run, and the accuracy bundle
reached **91.3 °C** with passive cooling. For sustained 4-thread use, add a heatsink and fan and
re-measure; do not assume these numbers apply inside a closed enclosure.

### Interpretation

- Production INT8 runs at roughly **1.5 s per frame** (about **0.69 FPS** for the
  detector pipeline and **0.65 FPS** for the full reader) on this board.
- The accuracy bundle runs at roughly **1.9 s per frame**.
- This is suitable for still images, snapshots, and low-rate sampling, not
  real-time 640×640 video. Skip frames or use a faster board for live streams.
- The ARM gap between INT8 and FP32 is smaller than on the laptop. Validate both
  bundles on the actual board before choosing accuracy over speed.

## What is measured

- Plate detector: preprocess + ONNX forward + decode + NMS.
- Character detector: crop preprocessing + ONNX forward + decode + NMS.
- Plate + character pipeline: both stages, first character pass only. The parser
  is not included in this number.
- Full reader: `SaudiPlateReader.read()` on one image, including parsing and
  character fallback. This is the number that matches the CLI/API result.
- No disk I/O or video decoding is included in the per-image timing.

## Commands

```powershell
# INT8 production bundle (laptop)
python scripts\benchmark.py `
  --plate-model models\production\plate_det.onnx `
  --char-model models\production\char_det.onnx `
  --images data\full\plate_det\images\test `
  --plate-imgsz 640 `
  --char-imgsz 640 `
  --threads 4 `
  --n 30 `
  --out benchmarks\benchmark_int8.json

# FP32 accuracy bundle
python scripts\benchmark.py `
  --plate-model models\accuracy\plate_det.onnx `
  --char-model models\accuracy\char_det.onnx `
  --images data\full\plate_det\images\test `
  --plate-imgsz 640 `
  --char-imgsz 640 `
  --threads 4 `
  --n 30 `
  --out benchmarks\benchmark_fp32.json
```

```bash
# Orange Pi / ARM64: stage benchmark
python scripts/benchmark.py \
  --plate-model models/production/plate_det.onnx \
  --char-model models/production/char_det.onnx \
  --images data/benchmark30 \
  --plate-imgsz 640 --char-imgsz 640 \
  --threads 4 --n 30 \
  --out benchmarks/orangepi_zero2w/stage_production_t4.json

# Orange Pi / ARM64: full reader, including parsing
python scripts/benchmark_reader.py \
  --models models/production \
  --images data/benchmark30 \
  --threads 4 --n 30 \
  --out benchmarks/orangepi_zero2w/reader_production_t4.json
```

The ARM commands above use a local 30-frame directory (`data/benchmark30`).
Point `--images` at any fixed image set when repeating the run.

## Interpretation (reference laptop)

- On the laptop CPU, INT8 is roughly **1.5× faster** than FP32 end-to-end.
- INT8 model size is roughly **half** of FP32.
- The character stage is about half of the pipeline cost; optimizing only the
  plate detector leaves significant work on the table.
- The 15.4 FPS number is for the reference laptop, not an SBC.
- On ARM, measure with the exact board, cooling, power mode, and thread count.
  Do not assume x86 latency scales linearly.

## Files

Machine-readable results are in `benchmarks/`. The Orange Pi run is recorded in
[`benchmarks/orangepi_zero2w/summary.json`](../benchmarks/orangepi_zero2w/summary.json),
with the raw stage and reader JSON files in the same directory. See
[benchmarks README](../benchmarks/README.md).
