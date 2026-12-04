# SaudiPlate documentation

SaudiPlate is a CPU-first, two-stage Saudi license plate reader. This hub links the technical documents, usage guides, and legal notes.

![SaudiPlate](assets/hero.png)

## Start here

| If you want to… | Read |
|---|---|
| install and run one image | [README quick start](../README.md) · [CLI](cli.md) |
| use the Android app | [SaudiPlate Android app](../android/README.md) · [Download APK](https://github.com/rn0x/SaudiPlate/releases/latest) |
| see a video example | [README video example](../README.md#video-example) |
| call the Python API | [CLI and Python usage](cli.md) |
| run the HTTP service | [API](api.md) |
| run without Python | [Standalone engine](engine.md) |
| understand the model | [Architecture](architecture.md) · [Model card](model_card.md) |
| understand the data | [Dataset card](dataset_card.md) |
| reproduce training | [Training](training.md) |
| compare accuracy fairly | [Evaluation](evaluation.md) |
| measure speed | [Benchmarks](benchmarks.md) |
| deploy on PC or ARM | [Deployment](deployment.md) |
| configure thresholds and paths | [Configuration](configuration.md) |
| fix a problem | [Troubleshooting](troubleshooting.md) |
| review licensing and privacy | [Legal](legal.md) · [Third-party notices](third_party_notices.md) |

## What the project does

```text
full scene image
      │
      ▼
plate detector (1 class, 640)
      │
      ▼
plate crop → deskew → letterbox
      │
      ▼
character detector (27 Latin symbols, 640)
      │
      ▼
ordering + confusion handling + Saudi format validation
      │
      ▼
digits · letters · Latin · Arabic display · confidence · validity
```

## Headline numbers

| Item | Result |
|---|---:|
| Plate detector mAP50 / mAP50-95 | 98.67% / 76.75% |
| Character detector mAP50 / mAP50-95 | 99.33% / 90.25% |
| Character-only exact / CER | 94.15% / 1.20% |
| Full-scene exact all / parse-valid | 72.71% / 84.49% |
| CPU INT8 end-to-end median / p95 | 64.74 ms / 69.88 ms |
| INT8 throughput (laptop) | ≈15.4 FPS |
| Orange Pi Zero 2W INT8 full reader median | 1442.76 ms (≈0.65 FPS) |

## Visual tour

![Pipeline](assets/pipeline.svg)

![Real sample demo](assets/demo.gif)

![Sample grid](assets/sample_grid.jpg)

![Metrics](assets/metrics_summary.png)

## Design principles

1. **CPU first.** The shipped runtime needs ONNX Runtime, not PyTorch.
2. **Two stages, not one.** A plate detector plus a character detector is easier to train, inspect, and replace than a single end-to-end OCR model.
3. **Text-safe geometry.** Horizontal and vertical flips are disabled. Rotation and perspective are allowed only when they preserve reading order.
4. **Honest reporting.** Full-scene accuracy is reported both on all images and on parse-valid images.
5. **Private by default.** The API is a local service. It is not a hosted multi-tenant product.
6. **Replaceable data.** The full dataset is local-only; the source release ships code, models, docs, and a small set of real samples.
