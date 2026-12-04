# Model card — SaudiPlate 1.0.0

## Model details

| Item | Value |
|---|---|
| Project | SaudiPlate |
| Version | 1.0.0 |
| Tasks | Plate detection + 27-class character detection |
| Architecture | YOLOv8n-family, anchor-free, decoupled head |
| Runtime | ONNX Runtime, CPU execution provider |
| Input | 1×3×640×640, static |
| Plate output | 1×5×8400 |
| Character output | 1×31×8400 |
| Plate classes | 1 (`license_plate`) |
| Character classes | 27 Latin symbols |
| Plate parameters | 3,138,003 |
| Character parameters | 3,016,113 |
| Fused layers | 73 per model |
| Released files | `models/production`, `models/accuracy`, `models/training` |
| License | AGPL-3.0-only |

### Character class order

```text
0 1 2 3 4 5 6 7 8 9 A B D E G H J K L N R S T U V X Z
```

## Intended use

- Reading Saudi plates in still images and video frames.
- Private/local deployment on a PC or ARM SBC.
- Research, prototyping, access-control experiments, and dataset tooling.
- Human-reviewed workflows where a plate reading is one signal among others.

## Out of scope

- Arabic-script OCR. The model reads Latin transliteration; `arabic` is a display form produced by the parser.
- General-purpose OCR or non-plate text.
- Face recognition, person identification, or demographic inference.
- Automated enforcement decisions without human review.
- Safety-critical access control without a fallback.
- Surveillance in jurisdictions where the deployment is unlawful.

## Training data

- Source: public marketplace listings for Saudi vehicles, assembled locally.
- Full local dataset: about 1.64 GB, 27,784 files, 8,134 metadata rows.
- Detector split: 6,541 train / 754 val / 839 test.
- Character split: 4,563 train / 629 val / 564 test; 31,479 / 4,382 / 3,886 character boxes.
- Character crops are pseudo-labelled from stored plate text plus a detector. They are not a fully human-audited OCR benchmark.
- The production plate checkpoint used a mixed-replay fine-tune. The replay corpus is **not** included, so retraining on the included data does not reproduce the exact production weights.

See [dataset card](dataset_card.md).

## Evaluation

### Plate detector — frozen test split

| Metric | Value |
|---|---:|
| Precision | 98.45% |
| Recall | 98.51% |
| mAP50 | 98.67% |
| mAP50-95 | 76.75% |

### Character detector — frozen test split

| Metric | Value |
|---|---:|
| Precision | 98.50% |
| Recall | 98.59% |
| mAP50 | 99.33% |
| mAP50-95 | 90.25% |

### Reader

| Test | Exact | CER | Note |
|---|---:|---:|---|
| Character-only test | 94.15% | 1.20% | Fair OCR comparison |
| Full scene, all images | 72.71% | 8.24% | Includes malformed/truncated reference text |
| Full scene, parse-valid | 84.49% | 8.24% | Excludes invalid reference formats |

### Speed — reference CPU

Intel Core i5-12450H, `CPUExecutionProvider`, 4 threads, 640 inputs, median of 30 runs after warm-up.

| Stage | FP32 | INT8 |
|---|---:|---:|
| Plate | 56.36 ms | 32.70 ms |
| Character | 50.85 ms | 32.33 ms |
| Plate + character pipeline | 99.12 ms | 64.74 ms |

INT8 p95 pipeline: 69.88 ms; about 15.4 FPS.

Orange Pi Zero 2W (Allwinner H618, 4× Cortex-A53, 4 threads, passive cooling):
production INT8 full reader median **1442.76 ms** (about **0.65 FPS**) and
accuracy FP32 median **1908.85 ms**. Peak thermal-zone reading was **91.3 °C**;
see [benchmarks](benchmarks.md).

## Limitations

- Latin transliteration only; Arabic-only plates are unsupported.
- Small, blurred, occluded, or extremely tilted plates remain hard.
- Character crops are pseudo-labelled; rare classes and unusual fonts are under-represented.
- Full-scene text is often truncated, so full-scene exact match understates reading quality on valid crops.
- The production checkpoint used a replay corpus not included in the release.
- ARM latency is board-specific. The measured Orange Pi Zero 2W result is about 0.65 FPS for the full INT8 reader; the laptop number is not an SBC promise.
- Threshold choices affect precision/recall; calibrate on your own data.
- The model can be wrong confidently. Use human review for consequential decisions.

## Ethical and legal considerations

- Plate numbers can be personal data. Store and retain them lawfully.
- Do not use this project for mass surveillance, tracking, or discriminatory enforcement.
- Obtain permission for camera installations and marketplace imagery.
- Provide a human appeal/review path for any automated decision.
- The AGPL applies to the code, documentation, and released weights. The source dataset is not relicensed.

## Files

| Path | Contents |
|---|---|
| `models/production/` | INT8 plate + INT8 character ONNX |
| `models/accuracy/` | FP32 plate + FP32 character ONNX |
| `models/training/` | PyTorch checkpoints and training summary |
| `models/checksums.sha256` | SHA-256 checksums |

## Citation

See `CITATION.cff`.
