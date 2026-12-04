# Architecture

## System overview

![Inference pipeline](assets/pipeline.svg)

SaudiPlate uses two small YOLOv8n-family detectors:

1. **Plate detector** — one class (`license_plate`), static 640×640 input, output `1×5×8400`.
2. **Character detector** — 27 classes, static 640×640 input, output `1×31×8400`.

The plate crop is deskewed when needed, padded, and letterboxed before the character model. Character boxes are ordered by reading direction, filtered, and passed to the Saudi plate parser. The parser produces the Latin transliteration, the Arabic display form, digits, letters, confidence, validity, and a reason.

## Why two stages

| Approach | Strength | Weakness |
|---|---|---|
| Single end-to-end OCR | One network, fewer moving parts | Harder to debug; character errors are entangled with localisation |
| Plate detector + character detector | Inspectable boxes, replaceable stages, strong small-text accuracy | Two passes; crop geometry matters |

The two-stage design was chosen because the target deployment is CPU/ARM and because character-level boxes make failure analysis practical.

## Detector architecture

![Detector architecture](assets/model_architecture.svg)

Both detectors are anchor-free, decoupled-head YOLOv8n models:

| Property | Plate detector | Character detector |
|---|---:|---:|
| Parameters | 3,138,003 | 3,016,113 |
| Fused layers | 73 | 73 |
| Input | 1×3×640×640 | 1×3×640×640 |
| Output | 1×5×8400 | 1×31×8400 |
| Classes | 1 | 27 |
| GFLOPs (approx.) | 8.6 | 8.6 |
| FP32 ONNX size | 12.8 MB | 12.3 MB |
| INT8 ONNX size | 6.1 MB | 5.6 MB |

### Backbone

- Convolutional stem.
- C2f blocks for feature reuse.
- SPPF for a larger receptive field.
- Strides 8, 16, and 32 produce P3/P4/P5 features.

### Neck

- PAN-FPN-style top-down and bottom-up fusion.
- Three output scales: P3, P4, P5.
- The plate is usually a medium object; the character model sees a tight crop, so small-object behaviour matters more there.

### Head

- Anchor-free, decoupled classification and box regression.
- 8,400 candidates at 640 input.
- NMS is applied after decoding.
- The plate detector is class-agnostic by default because there is one class.

## Input preprocessing

- BGR image from OpenCV.
- Letterbox to 640×640 with preserved aspect ratio.
- Normalize to `[0, 1]` and convert to NCHW.
- No horizontal or vertical flip at any stage.

The ONNX models have a **static** 640 input. Passing 768 produces an ONNX Runtime dimension error. This is intentional: static shapes are faster and simpler on CPU.

## Plate crop geometry

For each detected plate:

1. take the box with a small margin,
2. estimate skew/rotation when the crop is strongly tilted,
3. rotate only if it improves the reading,
4. resize to a fixed character-detector canvas,
5. retain the crop transform so character boxes can be mapped back to the original image.

Horizontal flipping is never used for character-image augmentation or inference. Flipping changes the identity of letters such as `B` and `D` and is not a valid text augmentation.

## Character reading

The character model returns boxes with class names from:

```text
0 1 2 3 4 5 6 7 8 9 A B D E G H J K L N R S T U V X Z
```

The reader:

- filters low-confidence boxes,
- suppresses duplicate boxes,
- orders characters by position,
- handles known confusions (for example `B/D/R`, `G/6`, `S/5`),
- optionally votes across scales,
- validates the Saudi digit/letter format,
- returns a stable Latin reading.

The 27 classes are the Latin transliteration used on Saudi plates. Arabic script is not OCR'd directly; the Arabic display string is derived by the parser.

## Saudi validation

The parser is not a simple regex. It uses:

- digit and letter counts,
- the Saudi 1-4 digit / 1-3 letter rule,
- a preference for the common 3 letters + 3/4 digits format,
- validity reasons such as `ok` or `expected 1-4 digits + 1-3 letters`.

It does not infer administrative or vehicle categories. This keeps the output and the model focused on the Saudi plate reading.

## Reporting convention

Two numbers are always reported for full-scene evaluation:

- **all images** — every test image, including ones whose reference text cannot form a valid Saudi format;
- **parse-valid** — only images whose reference text is a valid Saudi plate format.

The second number is higher because malformed reference text is excluded. It is not a replacement for the first. The character-only test is the cleanest OCR comparison because it removes detector and crop errors.

## Failure modes

| Mode | Symptom | Mitigation |
|---|---|---|
| Tiny plate | detector miss | higher-resolution capture, tiling, larger plate input |
| Motion blur | character boxes merge | shorter exposure, multi-frame voting |
| Extreme angle | crop distortion | deskew, perspective correction |
| Arabic-only plate | empty/partial Latin | out of scope |
| Truncated source text | full-scene exact mismatch | report parse-valid separately |
| Domain shift | confidence drop | fine-tune on local data, validate before deployment |

## Related documents

- [Model card](model_card.md)
- [Evaluation](evaluation.md)
- [Deployment](deployment.md)
- [Configuration](configuration.md)
