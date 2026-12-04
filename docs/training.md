# Training

## Reference environment

| Item | Value |
|---|---|
| GPU | NVIDIA GeForce RTX 2050, 4 GB |
| Framework | Ultralytics YOLOv8 |
| Python | 3.10+ |
| Plate input | 640 |
| Character input | 640 |
| Detector epochs | 20 |
| Character epochs | 25 |
| Batch size | 4 |
| Workers | 2 |
| Optimizer | AdamW, cosine LR |
| Seed | 42 |

The production plate checkpoint also received a short mixed-replay fine-tune (5 epochs, 1,442.3 s). The replay corpus is not included in this release. See [reproduction limitation](#reproduction-limitation).

## Install training dependencies

```powershell
pip install -e ".[train]"
```

## Train

The full split is already in `data/full/`. The training script expects:

```text
data/full/plate_det/data.yaml
data/full/chars/data.yaml
models/training/yolov8n.pt
models/training/char_detector.pt
```

Run both stages:

```powershell
python scripts\train.py `
  --stage all `
  --data-root data\full `
  --models-dir models\training `
  --model models\training\yolov8n.pt `
  --char-model models\training\char_detector.pt `
  --epochs 20 --char-epochs 25 `
  --imgsz 640 --char-imgsz 640 `
  --batch 4 --char-batch 4 `
  --device 0 --workers 2 `
  --patience 8 --char-patience 10
```

Train one stage:

```powershell
python scripts\train.py --stage detector --device 0
python scripts\train.py --stage chars --device 0
```

The script writes:

- Ultralytics run directories under `runs/detect/`;
- `progress.json` per stage;
- `models/training/plate_detector.pt`;
- `models/training/char_detector.pt`;
- `models/training/plate_det.onnx` and `char_det.onnx` (unless `--no-export`);
- `models/training/training_summary.json`.

Watch progress in a second terminal:

```powershell
python scripts\watch_training.py
```

## Actual timings

| Stage | Epochs | Time | Minutes |
|---|---:|---:|---:|
| Plate detector | 20 | 3,253.2 s | 54.2 |
| Character detector | 25 | 2,882.9 s | 48.0 |
| Short mixed-replay fine-tune | 5 | 1,442.3 s | 24.0 |
| Total for the two main stages | — | 6,136.1 s | 102.3 |

![Training time](assets/training_time.png)

## Text-safe augmentation

The training configuration deliberately uses:

```python
fliplr=0.0
flipud=0.0
```

Horizontal flipping changes the identity of characters. Vertical flipping changes the plate format. Both are excluded. Rotation, translation, scale, shear, perspective, mosaic, mixup, copy-paste, and erasing are allowed within limits.

## Export to ONNX

```powershell
python scripts\export_onnx.py `
  --model models\training\plate_detector.pt `
  --imgsz 640 `
  --out models\accuracy\plate_det.onnx

python scripts\export_onnx.py `
  --model models\training\char_detector.pt `
  --imgsz 640 `
  --out models\accuracy\char_det.onnx
```

The export is static 640. Do not use dynamic shapes for the production bundle.

## Quantize to INT8

Static quantization needs calibration images; dynamic quantization is not the deployment path for convolution-heavy YOLO models on CPU.

```powershell
python scripts\quantize_onnx.py `
  --input models\accuracy\plate_det.onnx `
  --output models\production\plate_det.onnx `
  --mode static `
  --calib data\full\plate_det\images\train `
  --per-channel `
  --exclude-output-concat

python scripts\quantize_onnx.py `
  --input models\accuracy\char_det.onnx `
  --output models\production\char_det.onnx `
  --mode static `
  --calib data\full\chars\images\train `
  --per-channel `
  --exclude-output-concat
```

`--exclude-output-concat` keeps the final YOLO `Concat` in float. Without it, a single activation scale can collapse the 0..1 class scores while box coordinates survive.

## Verify

```powershell
python scripts\evaluate_onnx_detector.py `
  --model models\production\plate_det.onnx `
  --data data\full\plate_det `
  --split test `
  --out runs\detector_int8.json

python scripts\evaluate_reader.py `
  --models models\production `
  --data data\full\chars `
  --plate-data data\full\plate_det `
  --split test `
  --out runs\reader_int8

python scripts\evaluate_full_scene.py `
  --plate-model models\production\plate_det.onnx `
  --char-model models\production\char_det.onnx `
  --out runs\full_scene_int8
```

## Reproduction limitation

The production plate checkpoint used a mixed-replay fine-tune. The replay corpus is not included. Training on the included split reproduces a strong Saudi specialist, not the exact production checkpoint. Report the data used and the limitation explicitly when publishing a new checkpoint.

## Dataset notes

- Character crops are pseudo-labelled. Stored text is the sequence truth; the detector supplies boxes.
- Splits are deterministic; do not shuffle silently when comparing runs.
- The full data is local-only and excluded from git.
- See the [dataset card](dataset_card.md) for counts, provenance, and bias notes.
