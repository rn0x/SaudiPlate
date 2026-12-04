# FAQ

## Is this a complete ALPR product?

No. It is a strong Saudi plate detector/reader with a usable CLI and local API. Production use still needs authentication, storage policy, human review, monitoring, and legal review.

## Does it read Arabic script directly?

No. The character model has 27 Latin symbols. The `arabic` field is the display transliteration produced by the parser. Arabic-only plates are outside the supported class set.

## Why 640 and not 768?

The shipped ONNX files have a static 640×640 input. Passing 768 produces an ONNX Runtime dimension error. Static shapes are faster and simpler on CPU. Re-export and re-calibrate if you need another size.

## Which bundle should I use?

Start with `models/production` (INT8). It is faster and the accuracy is close on the frozen character test. Switch to `models/accuracy` (FP32) only if your own validation shows a gain that matters.

## Why is full-scene accuracy lower than character accuracy?

Full-scene evaluation includes detector misses, crop errors, and reference strings that are truncated or malformed. Character-only evaluation removes those factors. Report both all-image and parse-valid full-scene numbers; do not quote parse-valid alone.

## Is the full-scene reference human-verified?

No. It comes from stored marketplace metadata and is pseudo-GT. It is useful for regression testing, not for a legal-grade accuracy claim.

## Can I train on my own data?

Yes. See [training](training.md). Keep the class order, disable flips, and evaluate on a frozen split. The production checkpoint also used a replay corpus that is not included, so exact reproduction is not possible.

## Do I need a GPU?

For inference, no. ONNX Runtime CPU is the target. Training is much faster on a CUDA GPU.

## Will it run on an Orange Pi?

Yes. Measured on an Orange Pi Zero 2W (4× Cortex-A53, 3.8 GiB RAM): the
production INT8 full reader takes about **1.44 s per image** at 4 threads
(≈0.65 FPS), and the accuracy FP32 bundle takes about **1.91 s**. This is
suitable for stills and low-rate sampling, not real-time video. Passive cooling
reached 91.3 °C, so use a heatsink/fan for sustained runs. See
[benchmarks](benchmarks.md) for the full table.

## Does it work on video?

Yes, via `scripts/process_video.py` or by decoding frames and calling the reader. Use frame skipping and multi-frame voting for stability. See [deployment](deployment.md) and the [video example](../README.md#video-example).

## Why is the result invalid (`valid: false`)?

The parser found a Saudi format problem, for example the wrong digit/letter count. Inspect `reason`, the character boxes, and the crop. A low-quality crop can produce a plausible but invalid sequence.

## Can I use it commercially?

The project is AGPL-3.0. Network use has source-availability obligations. The models were trained with the Ultralytics YOLOv8 lineage, which is AGPL-3.0; a non-AGPL deployment needs an appropriate commercial license from Ultralytics and review of all dependencies. See [legal](legal.md).

## Can I redistribute the data or sample images?

The full dataset and the real sample images are **not** relicensed under the AGPL. Review source rights, privacy, and law before redistribution. The public release is code, models, docs, and a small set of real samples; the full data is local-only.

## Why are there no Docker/CI files?

This is a local-first release. The user asked for PC-first deployment without hosted CI or Docker. Add those layers for your own environment after a security review.

## Why is my installed package loading from another folder?

An older editable install can win on `sys.path`. Check:

```powershell
python -c "import saudi_plate; print(saudi_plate.__file__)"
```

It should point at this project. See [troubleshooting](troubleshooting.md).

## How do I cite it?

Use [`CITATION.cff`](../CITATION.cff). Include the version and the model bundle.
