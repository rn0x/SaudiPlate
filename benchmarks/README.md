# Benchmarks and evaluation summaries

These files are machine-readable snapshots used by the documentation.

| File | Contents |
|---|---|
| `summary.json` | Headline numbers |
| `benchmark_fp32.json` | FP32 plate/character/pipeline latency |
| `benchmark_int8.json` | INT8 plate/character/pipeline latency |
| `detector_fp32.json` | Detector precision/recall at IoU 0.5, FP32 |
| `detector_int8.json` | Detector precision/recall at IoU 0.5, INT8 |
| `reader_character_test.json` | Character-only exact match and CER |
| `reader_full_scene_fp32.json` | Full-scene exact/parse-valid, FP32 |
| `reader_full_scene_int8.json` | Full-scene exact/parse-valid, INT8 |
| `orangepi_zero2w/summary.json` | Orange Pi Zero 2W ARM64 latency, thermals, and thread scaling |

## Speed reference

- CPU: Intel Core i5-12450H
- Execution provider: `CPUExecutionProvider`
- Threads: 4
- Plate input: 640
- Character input: 640
- Median over 30 runs after 2 warm-up runs
- Images: 839 test frames

| Stage | FP32 median | INT8 median |
|---|---:|---:|
| Plate detector | 56.36 ms | 32.70 ms |
| Character detector | 50.85 ms | 32.33 ms |
| Plate + character pipeline | 99.12 ms | 64.74 ms |

INT8 p95 pipeline is 69.88 ms, about 15.4 FPS. FP32 has occasional large outliers on this laptop; report the median and p95 together.

## Orange Pi Zero 2W (ARM64)

- SoC: Allwinner H618, 4× Cortex-A53 up to 1416 MHz
- RAM: 3.8 GiB; OS: Armbian 26.11 trixie; kernel 6.18.63-current-sunxi64
- Runtime: Python 3.13.5, ONNX Runtime 1.32.0, OpenCV 5.1.0
- Governor: `performance`; cooling: passive, no fan
- Images: 30 test frames; 30 runs after 2 warm-up runs
- Plate and character input: 640; threads: 1, 2, 4

| Bundle | Threads | Pipeline median | Full reader median |
|---|---:|---:|---:|
| production INT8 | 1 | 3509.85 ms | — |
| production INT8 | 2 | 1941.68 ms | — |
| production INT8 | 4 | 1455.24 ms | 1442.76 ms |
| accuracy FP32 | 1 | 4981.83 ms | — |
| accuracy FP32 | 2 | 2701.13 ms | — |
| accuracy FP32 | 4 | 1898.99 ms | 1908.85 ms |

Peak thermal-zone readings during the 4-thread stage runs were 87.8 °C for
production and 91.3 °C for accuracy. The full-reader runs reached 89.2 °C and
89.3 °C respectively. The reported CPU frequency stayed at 1416 MHz at the end
of each stage run. See `orangepi_zero2w/summary.json` for p95, TTA, and per-run
thermal metadata.

## Accuracy reference

Detector test split: precision 98.45%, recall 98.51%, mAP50 98.67%, mAP50-95 76.75%.

Character reader test split: 94.15% exact, CER 1.20%.

Full scene: 72.71% exact on all images, 84.49% exact on parse-valid images, CER 8.24%.

Full-scene reference text is pseudo-GT and often truncated. Use the character-only test for fair OCR comparison. See `docs/evaluation.md`.
