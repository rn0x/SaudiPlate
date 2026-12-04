# Evaluation

## Definitions

| Term | Meaning |
|---|---|
| Exact | Normalized predicted string equals normalized reference string |
| CER | Character error rate: edit distance divided by reference length |
| GT-valid / parse-valid | Reference text forms a valid Saudi plate format |
| All-image | Every image in the split, including malformed reference text |
| mAP50 | Mean average precision at IoU 0.50 |
| mAP50-95 | Mean average precision averaged over IoU 0.50:0.05:0.95 |

Exact match is strict. `7685 GLD`, `7685GLD`, and `7685gld` all normalize to `7685GLD`. A single wrong character makes the image non-exact even if the rest is correct.

## Detector — frozen test split

| Metric | Value |
|---|---:|
| Images | 839 |
| Precision | 98.45% |
| Recall | 98.51% |
| mAP50 | 98.67% |
| mAP50-95 | 76.75% |

![Metrics summary](assets/metrics_summary.png)

## Character detector — frozen test split

| Metric | Value |
|---|---:|
| Images | 564 |
| Boxes | 3,886 |
| Precision | 98.50% |
| Recall | 98.59% |
| mAP50 | 99.33% |
| mAP50-95 | 90.25% |

## Reader — character-only test

This removes plate-detector and crop errors and is the fair OCR comparison.

| Model | Exact | CER | Images |
|---|---:|---:|---:|
| Production INT8 | 94.15% | 1.20% | 564 |
| Accuracy FP32 | 93.97% | 1.23% | 564 |

INT8 and FP32 are close on this split. Use the production bundle unless you have measured a reason to choose FP32.

## Reader — full scene

Full-scene reference text comes from the metadata database and is often truncated. The all-image number penalizes malformed reference text; the parse-valid number excludes it.

| Model | All images | Parse-valid | CER | Images |
|---|---:|---:|---:|---:|
| Production INT8 | 72.71% | 84.49% | 8.24% | 839 |
| Accuracy FP32 | 72.59% | 84.35% | 8.13% | 839 |

These numbers are a pipeline consistency check, not an independent human benchmark. Do not quote the parse-valid number alone.

## How to read the gap

The character-only test is 94.15% exact; full-scene all-image is 72.71%. The difference comes from:

- plate detector misses,
- crop geometry and small plates,
- truncated reference text,
- multi-plate scenes where the selected plate differs from the stored one,
- Saudi format parsing differences.

The gap is information, not a bug to hide.

## Reproduce

```powershell
# Detector precision/recall at IoU 0.5
python scripts\evaluate_onnx_detector.py `
  --model models\production\plate_det.onnx `
  --data data\full\plate_det `
  --split test `
  --out runs\detector_int8.json

# Character-only reader evaluation
python scripts\evaluate_reader.py `
  --models models\production `
  --data data\full\chars `
  --plate-data data\full\plate_det `
  --split test `
  --out runs\reader_int8

# Full-scene end-to-end
python scripts\evaluate_full_scene.py `
  --plate-model models\production\plate_det.onnx `
  --char-model models\production\char_det.onnx `
  --out runs\full_scene_int8
```

## Reporting checklist

When publishing a result, include:

- model bundle (`production` or `accuracy`),
- input size and thresholds,
- split and image count,
- all-image and parse-valid numbers for full scene,
- whether the reference is human-reviewed or pseudo-GT,
- hardware and thread count for speed,
- median and p95 latency, not only the mean.

## What not to do

- Do not quote full-scene parse-valid as if it were all-image accuracy.
- Do not compare a human-reviewed test set with a pseudo-labelled one.
- Do not tune thresholds on the test split and report the same split as held out.
- Do not add horizontal flip augmentation to text images and expect identity preservation.
- Do not mix class-order files between bundles.
