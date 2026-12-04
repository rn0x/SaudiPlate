# Contributing to SaudiPlate

Thanks for helping improve the project.

## Development setup

```powershell
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -e ".[dev,api]"
pytest -q
```

## Ground rules

- Keep inference CPU/ONNX-first. PyTorch belongs in training and export scripts only.
- Never enable horizontal flipping for plate or character images. It changes text identity.
- Keep the 27-class order exactly:
  `0 1 2 3 4 5 6 7 8 9 A B D E G H J K L N R S T U V X Z`.
- Do not mix class files between bundles. A 27-class model loaded with a 36-class alphabet silently mislabels output.
- Report both **all-image** and **parse-valid** full-scene accuracy. Do not hide parse-invalid images.
- Do not commit the full dataset. `data/full/` is local-only.
- Do not add real source images to documentation without checking rights and privacy.
- Keep model and data changes reproducible: record the command, split, and seed.

## Pull requests

1. Describe the problem and the change.
2. Include tests for parsing, geometry, class ordering, or API behaviour as applicable.
3. Run `pytest -q`.
4. For model changes, include before/after detector and reader metrics on the frozen split.
5. For performance changes, include hardware, thread count, batch size, and percentile method.

## Style

- Python 3.10+.
- Keep functions small and typed where practical.
- Prefer relative imports inside `src/saudi_plate/`.
- Avoid new runtime dependencies unless they are necessary for CPU deployment.

## License

By contributing, you agree that your contribution is licensed under the GNU Affero General Public License v3.0. Do not contribute code or data you cannot license.
