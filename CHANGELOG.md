# Changelog

All notable changes to SaudiPlate are recorded here.

## Android app 1.0.0 — 2026-12-04

First public release of the SaudiPlate Android app (`com.rn0x.alpr`).

### Added

- On-device phone-camera ALPR with CameraX and display-aware rotation.
- RTSP dash-camera preview through LibVLC, frame capture for ALPR, full-frame
  safe-area display, portrait/landscape switching, and reload.
- MJPEG and HTTP-snapshot network-camera analysis.
- Arabic RTL Material 3 UI, day/night/system themes, splash screen, and
  edge-to-edge system-bar handling.
- Room history, duplicate tracking, search, watchlist notifications, and
  notification deep links.
- Offline GeoNames city/country labels, GPS, and a 1080×1660 share card with the
  real plate crop and the last five sightings.
- ZIP backup/restore for the database, images, settings, and camera preferences.
- Signed release APK, release keystore workflow, checksums, app screenshots, and
  documentation.

### Fixed

- System bars no longer overlap the top actions or bottom navigation after
  returning from the immersive dash-camera screen.
- The RTSP preview no longer grows and then shrinks after playback starts.

## 1.0.0 — 2026-11-30

First public release.

### Added

- Two-stage Saudi plate reader: plate detector + 27-class character detector.
- INT8 production bundle and FP32 accuracy bundle in ONNX format.
- Static 640 input with no horizontal or vertical character flipping.
- Saudi plate parser with digits, letters, Latin transliteration, Arabic display form, validity, and reason.
- CLI: `saudi-plate read`.
- Python API: `SaudiPlateReader.from_models(...)`.
- FastAPI service: `/`, `/health`, `/read`.
- Standalone `saudiplate-engine` one-file distribution with `read`, `batch`, `info`, `doctor`, and `serve`, built locally with PyInstaller (Nuitka ARM64 fallback).
- Engine manifest with model checksums, versions, and canonical class order.
- Training, export, INT8 quantization, evaluation, and benchmark scripts, including full-reader latency measurement with `scripts/benchmark_reader.py`.
- Full local training dataset, metadata database, and dataset summary.
- Eight real source sample images with labels and expected readings.
- README video example: annotated street clip, key-frame contact sheet, per-second JSON, and `scripts/make_video_example.py`.
- Documentation with architecture, model card, dataset card, metrics, latency, deployment, API, CLI, legal, and third-party notices.
- 21-test unit suite (core + engine).

### Changed

- Removed plate-type, plate-colour, country, and country-aware layout classification from the reader, CLI, API, engine, JSON output, annotation labels, documentation, and tests; the Saudi plate reading itself is unchanged.

### Fixed

- Standalone PyInstaller builds now embed `engine_manifest.json`, `LICENSE`, `NOTICE`, the third-party notice, and `docs/engine.md` as files at the documented paths instead of nested directories.

### Results

- Plate detector test mAP50 98.67%, mAP50-95 76.75%.
- Character detector test mAP50 99.33%, mAP50-95 90.25%.
- Character reader test exact 94.15%, CER 1.20%.
- Full-scene exact 72.71% all / 84.49% parse-valid.
- CPU INT8 end-to-end median 64.74 ms, p95 69.88 ms, about 15.4 FPS.
- Orange Pi Zero 2W ARM64: production INT8 full reader median 1442.76 ms (about 0.65 FPS); accuracy FP32 median 1908.85 ms at 4 threads. Peak thermal-zone reading 91.3 °C with passive cooling.

### Notes

- The full source data is local-only and excluded from git.
- The production checkpoint used a mixed-replay fine-tune whose replay corpus is not included.
- Arabic-only plates are outside the supported class set.
