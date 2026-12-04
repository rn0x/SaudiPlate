# Documentation assets

All screenshots and sample figures are built from the shipped models and **real source images** from the local dataset. No synthetic sample generator is used in this release. The `app/` screenshots were captured from the Android app; the full car photos shown in the detail screens are real training samples imported through the app's gallery import flow, and the plate readings are the on-device engine's output.

| File | What it shows |
|---|---|
| `hero.png` | Real source image, project title, headline metrics |
| `sample_detection.jpg` | Real full-scene detection with the production INT8 bundle |
| `sample_characters.jpg` | Character boxes on the real plate crop |
| `sample_grid.jpg` | Eight real samples with model output |
| `sample_output.json` | Full example response |
| `metrics_summary.png` | Detector and reader quality |
| `latency_benchmark.png` | FP32 vs INT8 CPU latency |
| `dataset_split.png` | Train/val/test counts |
| `class_distribution.png` | Character class balance |
| `training_time.png` | Training duration |
| `pipeline.svg` | Inference pipeline |
| `model_architecture.svg` | Detector architecture |
| `deployment_topology.svg` | PC/ARM deployment |
| `demo.gif` | Animated real-sample demo |
| `video_example.gif` | Annotated street-clip video example |
| `video_example.jpg` | Key video frames with plate boxes |
| `video_example.json` | Per-second video detections and metadata |
| `app/` | Android app screenshots: records, plate detail, import, watchlist, settings |

## Rights

The real source images and the user-supplied street video are documentation examples only and are not relicensed under the AGPL. Review source rights and privacy before redistribution. The diagrams and charts are part of the project documentation.

## Rebuild

```powershell
python scripts\make_docs_assets.py
python scripts\make_video_example.py
```

The first script reads `data/samples/expected.json` and the shipped models. The second reads `data/samples/video/street_clip.mp4`. Both write deterministic figures with the same composition and metrics.
