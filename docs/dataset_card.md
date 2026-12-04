# Dataset card — SaudiPlate local training data

## Summary

| Item | Value |
|---|---|
| Name | SaudiPlate local training data |
| Version | 1.0.0 |
| Source | Public marketplace listings for Saudi vehicles |
| Size | About 1.64 GB, 27,784 files |
| Metadata | 8,134 source rows, 65 MB SQLite |
| Detector | 1 class, 6,541 / 754 / 839 train/val/test |
| Character | 27 classes, 4,563 / 629 / 564 train/val/test |
| Character boxes | 31,479 / 4,382 / 3,886 |
| Distribution | Local-only; not part of the public source release |
| Public samples | Eight real source images under `data/samples/` |

![Dataset splits](assets/dataset_split.png)

![Character class distribution](assets/class_distribution.png)

## Structure

```text
data/full/
  plate_det/
    images/{train,val,test}/
    labels/{train,val,test}/
    data.yaml
  chars/
    images/{train,val,test}/
    labels/{train,val,test}/
    data.yaml
  metadata.db
  stats.json
  dataset_summary.json
```

## Construction

1. Collect vehicle listing images.
2. Filter for a visible plate and a usable vehicle image.
3. Detect the plate and store the box.
4. Read the plate text and store the canonical Latin string.
5. Build the one-class detector split.
6. Crop plates and build character boxes from the stored text plus a character detector.
7. Split deterministically with a hash of the post id or plate text.

The character crop construction accepts a crop only when the detector's box count is consistent with the stored text; the strict mode also requires the predicted sequence to match. This reduces noise but does not make the labels human-perfect.

## Labels

### Plate detector

- One class: `license_plate`.
- YOLO format: `class cx cy w h`, normalized.

### Character detector

- 27 classes:
  `0 1 2 3 4 5 6 7 8 9 A B D E G H J K L N R S T U V X Z`.
- YOLO format per character box.
- Ordering is recovered by the reader from box positions, not from label order.

## Quality and bias

- **Pseudo-labelled characters.** Stored text is the source of truth for the class sequence; the detector supplies boxes. Errors in stored text propagate to the character labels.
- **Marketplace bias.** Listings are usually clean, well-lit vehicles. Rain, night, motion blur, extreme angles, and dirty plates are under-represented.
- **Class imbalance.** Digits are common; letters such as `H`, `K`, `L`, `V`, `T`, `N`, `U`, `Z`, `X`, and `G` are rarer.
- **Truncated source text.** Some full-scene reference strings are incomplete. This is why full-scene accuracy is reported both on all images and on parse-valid images.
- **No human audit of every crop.** Treat the character test as a strong regression set, not a legal-grade ground truth.

## Privacy and licensing

The dataset contains real vehicles and plate numbers. It is **not** redistributed under the AGPL. Before publishing or sharing:

- review source terms and copyright,
- consider plate-number sensitivity,
- follow data-protection and surveillance law,
- honor takedown requests,
- avoid images of people where possible.

The public release includes only code, models, docs, and a small set of real sample images. Those sample images are also not relicensed under the AGPL.

## Reproduction limitation

The production plate checkpoint used a mixed-replay fine-tune. The replay corpus is not included. Training on the included data reproduces the specialist pipeline, not the exact production checkpoint.

## Maintenance

- Re-run `scripts/train.py` for a new checkpoint.
- Re-export and re-quantize with `scripts/export_onnx.py` and `scripts/quantize_onnx.py`.
- Re-run `scripts/evaluate_reader.py`, `scripts/evaluate_onnx_detector.py`, and `scripts/evaluate_full_scene.py`.
- Keep the class order and split hashes fixed when comparing runs.
