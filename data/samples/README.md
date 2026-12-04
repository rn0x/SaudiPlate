# Real sample images and video

These eight images are **real source images selected from the local dataset**. They are not generated or synthetic. The street clip is a real, user-supplied video used for the README video example.

```text
images/sample_01.jpg ... sample_08.jpg
labels/sample_01.txt ... sample_08.txt   YOLO plate boxes
expected.json                             source stem and expected Latin reading
video/street_clip.mp4                     12.3 s street scene for the video example
```

## Purpose

- smoke-test the CLI and API,
- show real detector/reader output in the documentation,
- provide a tiny visual reference for the data domain.

They are not a benchmark. The frozen test split under `data/full/` is the evaluation set.

## Source and rights

The images came from public marketplace listings. They are included as documentation examples only and are **not relicensed under the AGPL**. Review source rights, privacy, and applicable law before publishing them. If you redistribute this project, consider replacing these images with ones you have explicit permission to use.

The video was supplied by a project user for documentation. It is not relicensed under the AGPL. Review privacy and source rights before redistributing it or the derived GIF and contact sheet.

## Expected readings

| File | Latin |
|---|---|
| `sample_01.jpg` | `4311LRR` |
| `sample_02.jpg` | `5387KSR` |
| `sample_03.jpg` | `7685GLD` |
| `sample_04.jpg` | `5422KSD` |
| `sample_05.jpg` | `7009GHD` |
| `sample_06.jpg` | `6561TSS` |
| `sample_07.jpg` | `5105ZHA` |
| `sample_08.jpg` | `5297XZR` |

The default production bundle reads all eight correctly at the time of release. Treat that as a smoke test, not a guarantee.
