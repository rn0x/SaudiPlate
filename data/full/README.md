# Full local training data

This directory is **local-only**. It is excluded from git and is not part of the public source release.

## Layout

```text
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

## Size and counts

- About **1.64 GB**, **27,784 files**.
- Metadata database: about **65 MB**, **8,134** source rows.
- Plate detector: train 6,541 / val 754 / test 839.
- Character detector: train 4,563 / val 629 / test 564; character boxes: 31,479 / 4,382 / 3,886.
- `metadata.db` legacy `local_path` / `plate_path` values were normalized to `legacy/...`; source URLs and timestamps remain because this database is local-only and is used for provenance.

## Provenance

The dataset was assembled from public marketplace listings for Saudi vehicles. Images were filtered for vehicles/plates. Character crops were constructed from stored plate text plus a detector and are **pseudo-labelled**; they are not a fully human-audited OCR benchmark.

## Licensing and privacy

The source images are not relicensed by SaudiPlate. Do not publish this directory, the metadata database, or derived crops without reviewing:

- source terms and copyright,
- privacy and plate-number sensitivity,
- local surveillance and data-protection law,
- any request to remove a listing.

The public release ships code, models, documentation, and a small set of real sample images only.

## Reproduction limitation

The production plate checkpoint was fine-tuned with a mixed-replay corpus whose data is not included. Training on the included split reproduces a strong specialist, not the exact production checkpoint. Always report both all-image and parse-valid full-scene accuracy.
