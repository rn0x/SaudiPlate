# Roadmap

## 1.0.0 — shipped

- Two-stage Saudi plate detector/reader.
- INT8 production and FP32 accuracy ONNX bundles.
- CPU-first CLI, Python API, and FastAPI service.
- Saudi plate parsing, GT-valid/all-image reporting.
- Real sample images, full local dataset, training/eval scripts.
- Documentation and third-party notices.

## Next, in priority order

### 1. ARM/Orange Pi benchmark — completed

Measured on an Orange Pi Zero 2W: production INT8 full reader median 1.44 s
(≈0.65 FPS) and accuracy FP32 1.91 s at 4 threads, with peak thermal-zone
readings up to 91.3 °C. Remaining work: measure memory and board power, and
repeat with active cooling. See [benchmarks](benchmarks.md).

### 2. Human-audited OCR test

Build a small, permissioned, human-reviewed character test set. The current character test is pseudo-labelled. A human set would make the headline OCR number stronger and would expose stored-text errors.

### 3. Confidence calibration

Fit temperature/isotonic calibration per stage and report expected calibration error. Current confidence is a detector score, not a calibrated probability.

### 4. Multi-frame voting

For video, aggregate character boxes across frames and require agreement. This should reduce flicker and improve exact match on motion-blurred plates.

### 5. Small-plate tiling

Add optional tiled inference for wide scenes where the plate occupies a tiny fraction of the frame. Measure the latency/accuracy trade-off.

### 6. Packaging

Provide a signed wheel/sdist and a reproducible model bundle manifest. Keep the local-only data out of the package.

### 7. Arabic-script evaluation

The current model reads Latin transliteration. A future Arabic OCR path would need a separate class set, labels, and a human-audited test. It is not part of 1.0.

## Not planned for 1.0.x

- Docker images or hosted CI (this is a local-first release).
- A cloud service.
- Face recognition or person tracking.
- Automated enforcement without human review.
- Claims of legal compliance.

## How to propose a change

Open an issue with the use case, the data/privacy implications, and a measurable acceptance criterion. Model changes need before/after metrics on a frozen split.
