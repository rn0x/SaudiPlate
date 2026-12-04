"""Build the documentation figures from the shipped models and real samples.

    python scripts/make_docs_assets.py
"""
from __future__ import annotations

import json
import sys
from pathlib import Path

import cv2
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))
ASSETS = ROOT / "docs" / "assets"
SAMPLES = ROOT / "data" / "samples"
MODELS = ROOT / "models" / "production"

ASSETS.mkdir(parents=True, exist_ok=True)
plt.rcParams.update({
    "font.family": "DejaVu Sans",
    "axes.edgecolor": "#c9d1d9",
    "axes.labelcolor": "#24292f",
    "xtick.color": "#24292f",
    "ytick.color": "#24292f",
    "text.color": "#24292f",
    "figure.facecolor": "white",
    "axes.facecolor": "white",
})


def font(size: int, bold: bool = True) -> ImageFont.FreeTypeFont:
    names = ["arialbd.ttf" if bold else "arial.ttf", "DejaVuSans-Bold.ttf",
             "DejaVuSans.ttf"]
    for name in names:
        for path in (Path(r"C:\Windows\Fonts") / name, Path(name)):
            try:
                return ImageFont.truetype(str(path), size)
            except OSError:
                pass
    return ImageFont.load_default()


def fit_image(image: np.ndarray, width: int, height: int, pad: int = 10) -> Image.Image:
    h, w = image.shape[:2]
    scale = min((width - 2 * pad) / w, (height - 2 * pad) / h)
    nw, nh = max(1, int(w * scale)), max(1, int(h * scale))
    resized = cv2.resize(image, (nw, nh), interpolation=cv2.INTER_AREA)
    canvas = np.full((height, width, 3), 246, dtype=np.uint8)
    y = (height - nh) // 2
    x = (width - nw) // 2
    canvas[y:y + nh, x:x + nw] = resized
    return Image.fromarray(cv2.cvtColor(canvas, cv2.COLOR_BGR2RGB))


def annotate_result(image: np.ndarray, result) -> np.ndarray:
    from saudi_plate.reader import annotate
    return annotate(image, [result])


def main() -> int:
    from saudi_plate.reader import SaudiPlateReader

    expected = json.loads((SAMPLES / "expected.json").read_text(encoding="utf-8"))
    reader = SaudiPlateReader.from_models(MODELS)
    images = {}
    results = {}
    for name, meta in expected.items():
        path = SAMPLES / "images" / f"{name}.jpg"
        image = cv2.imread(str(path))
        if image is None:
            raise SystemExit(f"cannot read {path}")
        images[name] = image
        results[name] = reader.read(image)

    # 1) Primary detection figure (real source image, model output).
    hero_name = "sample_03"
    primary = annotate_result(images[hero_name], results[hero_name][0])
    primary = cv2.resize(primary, (1200, int(primary.shape[0] * 1200 / primary.shape[1])),
                         interpolation=cv2.INTER_AREA)
    cv2.imwrite(str(ASSETS / "sample_detection.jpg"), primary,
                [cv2.IMWRITE_JPEG_QUALITY, 94])

    # 2) Character boxes on the plate crop.
    result = results[hero_name][0]
    crop = result.crop.copy() if result.crop is not None else images[hero_name]
    scale = 3
    crop = cv2.resize(crop, None, fx=scale, fy=scale, interpolation=cv2.INTER_CUBIC)
    for box in result.char_boxes:
        x1, y1 = int(box.x1 * scale), int((result.char_top + box.y1) * scale)
        x2, y2 = int(box.x2 * scale), int((result.char_top + box.y2) * scale)
        cv2.rectangle(crop, (x1, y1), (x2, y2), (46, 190, 92), 2, cv2.LINE_AA)
        label = box.class_name
        (tw, th), _ = cv2.getTextSize(label, cv2.FONT_HERSHEY_SIMPLEX, 0.55, 2)
        cv2.rectangle(crop, (x1, max(0, y1 - th - 8)), (x1 + tw + 6, y1), (46, 190, 92), -1)
        cv2.putText(crop, label, (x1 + 3, max(14, y1 - 5)), cv2.FONT_HERSHEY_SIMPLEX,
                    0.55, (12, 12, 12), 2, cv2.LINE_AA)
    cv2.imwrite(str(ASSETS / "sample_characters.jpg"), crop,
                [cv2.IMWRITE_JPEG_QUALITY, 95])

    # 3) Eight real samples as an annotated contact sheet.
    cols, rows = 4, 2
    cell_w, cell_h = 420, 345
    sheet = Image.new("RGB", (cols * cell_w, rows * cell_h), (246, 246, 246))
    draw = ImageDraw.Draw(sheet)
    for i, (name, meta) in enumerate(expected.items()):
        r, c = divmod(i, cols)
        vis = annotate_result(images[name], results[name][0]) if results[name] else images[name]
        tile = fit_image(vis, cell_w, cell_h - 36, pad=8)
        sheet.paste(tile, (c * cell_w, r * cell_h + 30))
        draw.rectangle([c * cell_w, r * cell_h, (c + 1) * cell_w, r * cell_h + 30],
                       fill=(24, 30, 38))
        draw.text((c * cell_w + 10, r * cell_h + 7),
                  f"{meta['latin']}   real source image", font=font(15),
                  fill=(235, 240, 245))
    sheet.save(ASSETS / "sample_grid.jpg", quality=92)

    # 4) Hero banner using the primary real image.
    banner = cv2.resize(images[hero_name], (1600, 760), interpolation=cv2.INTER_AREA)
    overlay = banner.copy()
    cv2.rectangle(overlay, (0, 0), (1600, 760), (9, 14, 20), -1)
    banner = cv2.addWeighted(overlay, 0.58, banner, 0.42, 0)
    hero = Image.fromarray(cv2.cvtColor(banner, cv2.COLOR_BGR2RGB))
    hd = ImageDraw.Draw(hero)
    hd.text((74, 92), "SaudiPlate", font=font(92), fill=(255, 255, 255))
    hd.text((80, 205), "Saudi license plate detection and recognition",
            font=font(31, bold=False), fill=(218, 230, 240))
    hd.text((80, 250), "ONNX Runtime · CPU-first · private deployment",
            font=font(27, bold=False), fill=(178, 199, 214))
    stats = [
        ("94.15%", "character exact"),
        ("84.49%", "full-scene exact\n(parse-valid)"),
        ("15.4 FPS", "CPU INT8"),
    ]
    for i, (value, label) in enumerate(stats):
        x = 80 + i * 430
        hd.text((x, 500), value, font=font(54), fill=(86, 224, 137))
        hd.text((x, 570), label, font=font(24, bold=False), fill=(212, 225, 235))
    hero.save(ASSETS / "hero.png")

    # 5) Demo GIF: real image + scanning line and stable reading.
    annotated = annotate_result(images[hero_name], result)
    gif_base = cv2.resize(annotated, (640, int(annotated.shape[0] * 640 / annotated.shape[1])),
                          interpolation=cv2.INTER_AREA)
    box = result.plate_box
    sx = gif_base.shape[1] / images[hero_name].shape[1]
    sy = gif_base.shape[0] / images[hero_name].shape[0]
    x1, y1, x2, y2 = [int(v) for v in (box.x1 * sx, box.y1 * sy, box.x2 * sx, box.y2 * sy)]
    frames = []
    for i in range(18):
        frame = gif_base.copy()
        t = i / 17
        xx = int(x1 + (x2 - x1) * (0.5 + 0.5 * np.sin(t * 2 * np.pi)))
        cv2.line(frame, (xx, max(0, y1 - 18)), (xx, min(frame.shape[0] - 1, y2 + 18)),
                 (70, 235, 120), 2, cv2.LINE_AA)
        cv2.rectangle(frame, (10, 10), (330, 48), (12, 17, 23), -1)
        cv2.putText(frame, "SaudiPlate  |  ONNX CPU", (20, 37),
                    cv2.FONT_HERSHEY_SIMPLEX, 0.58, (90, 230, 140), 2, cv2.LINE_AA)
        frames.append(Image.fromarray(cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)))
    frames[0].save(ASSETS / "demo.gif", save_all=True, append_images=frames[1:],
                   duration=90, loop=0, optimize=True)

    # 6) Metrics figure.
    summary = json.loads((ROOT / "models" / "training" / "training_summary.json")
                         .read_text(encoding="utf-8"))
    det = summary["stages"]["detector"]["test_metrics"]
    chars = summary["stages"]["chars"]["test_metrics"]
    fig, axes = plt.subplots(1, 2, figsize=(15, 5.8), gridspec_kw={"width_ratios": [1.25, 1]})
    ax = axes[0]
    names = ["Precision", "Recall", "mAP50", "mAP50-95"]
    values = [det["metrics/precision(B)"], det["metrics/recall(B)"],
              det["metrics/mAP50(B)"], det["metrics/mAP50-95(B)"]]
    bars = ax.bar(names, [v * 100 for v in values], color=["#2f81f7", "#2f81f7", "#2f81f7", "#8250df"])
    ax.set_ylim(0, 108)
    ax.set_ylabel("percent")
    ax.set_title("Plate detector — frozen test split", fontsize=13, pad=12)
    for bar, value in zip(bars, values):
        ax.text(bar.get_x() + bar.get_width() / 2, bar.get_height() + 2,
                f"{value*100:.2f}", ha="center", va="bottom", fontsize=10)
    ax.grid(axis="y", alpha=0.22)
    ax.spines[["top", "right"]].set_visible(False)

    ax = axes[1]
    labels = ["Character test\n(exact)", "Full scene\n(all images)", "Full scene\n(parse-valid)"]
    vals = [94.15, 72.71, 84.49]
    bars = ax.bar(labels, vals, color=["#1f883d", "#bc4c00", "#bf8700"])
    ax.set_ylim(0, 108)
    ax.set_ylabel("exact-match percent")
    ax.set_title("End-to-end reader", fontsize=13, pad=12)
    for bar, value in zip(bars, vals):
        ax.text(bar.get_x() + bar.get_width() / 2, bar.get_height() + 2,
                f"{value:.2f}%", ha="center", va="bottom", fontsize=10)
    ax.grid(axis="y", alpha=0.22)
    ax.spines[["top", "right"]].set_visible(False)
    fig.suptitle("Quality summary", fontsize=17, fontweight="bold", y=1.02)
    fig.tight_layout()
    fig.savefig(ASSETS / "metrics_summary.png", dpi=180, bbox_inches="tight")
    plt.close(fig)

    # 7) Latency figure.
    fp = json.loads((ROOT / "benchmarks" / "benchmark_fp32.json").read_text(encoding="utf-8"))
    it = json.loads((ROOT / "benchmarks" / "benchmark_int8.json").read_text(encoding="utf-8"))
    stages = [("Plate detector", fp["plate_only"]["median_ms"], it["plate_only"]["median_ms"]),
              ("Character detector", fp["char_only"]["median_ms"], it["char_only"]["median_ms"]),
              ("End-to-end", fp["end_to_end"]["median_ms"], it["end_to_end"]["median_ms"])]
    fig, ax = plt.subplots(figsize=(10.5, 5.6))
    x = np.arange(len(stages))
    width = 0.36
    b1 = ax.bar(x - width / 2, [s[1] for s in stages], width, label="FP32", color="#2f81f7")
    b2 = ax.bar(x + width / 2, [s[2] for s in stages], width, label="INT8", color="#1f883d")
    ax.set_xticks(x, [s[0] for s in stages])
    ax.set_ylabel("median latency (ms, lower is better)")
    ax.set_title("CPU latency — Intel Core i5-12450H, 4 threads", fontsize=13, pad=12)
    ax.legend(frameon=False)
    ax.grid(axis="y", alpha=0.22)
    ax.spines[["top", "right"]].set_visible(False)
    for bars in (b1, b2):
        for bar in bars:
            ax.text(bar.get_x() + bar.get_width() / 2, bar.get_height() + 1.2,
                    f"{bar.get_height():.1f}", ha="center", va="bottom", fontsize=9)
    ax.set_ylim(0, max(s[1] for s in stages) * 1.18)
    fig.tight_layout()
    fig.savefig(ASSETS / "latency_benchmark.png", dpi=180, bbox_inches="tight")
    plt.close(fig)

    # 8) Dataset split and class distribution.
    stats = json.loads((ROOT / "data" / "full" / "stats.json").read_text(encoding="utf-8"))
    fig, ax = plt.subplots(figsize=(10, 4.6))
    det_counts = stats["detector"]["counts"]
    char_counts = stats["chars"]["counts"]
    groups = ["Plate detector", "Character detector"]
    train = [det_counts["train"], char_counts["train"]]
    val = [det_counts["val"], char_counts["val"]]
    test = [det_counts["test"], char_counts["test"]]
    ax.barh(groups, train, color="#2f81f7", label="train")
    ax.barh(groups, val, left=train, color="#bf8700", label="val")
    ax.barh(groups, test, left=np.array(train) + np.array(val), color="#8250df", label="test")
    for i, (a, b, c) in enumerate(zip(train, val, test)):
        ax.text(a / 2, i, str(a), va="center", ha="center", color="white", fontsize=10)
        ax.text(a + b / 2, i, str(b), va="center", ha="center", color="white", fontsize=9)
        ax.text(a + b + c / 2, i, str(c), va="center", ha="center", color="white", fontsize=9)
    ax.set_xlabel("images")
    ax.set_title("Dataset split sizes", fontsize=13, pad=12)
    ax.legend(ncol=3, frameon=False, loc="lower right")
    ax.spines[["top", "right"]].set_visible(False)
    fig.tight_layout()
    fig.savefig(ASSETS / "dataset_split.png", dpi=180, bbox_inches="tight")
    plt.close(fig)

    fig, ax = plt.subplots(figsize=(13, 4.8))
    class_counts = stats["chars"]["class_counts"]
    order = list("0123456789ABDEGHJKLNRSTUVXZ")
    counts = [class_counts.get(c, 0) for c in order]
    ax.bar(order, counts, color="#2f81f7")
    ax.set_ylabel("labelled character boxes")
    ax.set_title("Character class distribution (train + val + test)", fontsize=13, pad=12)
    ax.grid(axis="y", alpha=0.22)
    ax.spines[["top", "right"]].set_visible(False)
    fig.tight_layout()
    fig.savefig(ASSETS / "class_distribution.png", dpi=180, bbox_inches="tight")
    plt.close(fig)

    fig, ax = plt.subplots(figsize=(9.5, 3.8))
    vals = [3253.2 / 60, 2882.9 / 60]
    ax.barh(["Plate detector", "Character detector"], vals, color=["#2f81f7", "#1f883d"])
    for i, v in enumerate(vals):
        ax.text(v + 1, i, f"{v:.1f} min", va="center", fontsize=10)
    ax.set_xlabel("training time (minutes)")
    ax.set_title("Training time on the reference GPU", fontsize=13, pad=12)
    ax.spines[["top", "right"]].set_visible(False)
    ax.grid(axis="x", alpha=0.22)
    fig.tight_layout()
    fig.savefig(ASSETS / "training_time.png", dpi=180, bbox_inches="tight")
    plt.close(fig)

    # 9) Diagrams.
    (ASSETS / "pipeline.svg").write_text(PIPELINE_SVG, encoding="utf-8")
    (ASSETS / "model_architecture.svg").write_text(ARCH_SVG, encoding="utf-8")
    (ASSETS / "deployment_topology.svg").write_text(DEPLOY_SVG, encoding="utf-8")

    # 10) Example response for the docs.
    example = results[hero_name][0].to_dict()
    (ASSETS / "sample_output.json").write_text(
        json.dumps({"image": "sample_03.jpg", "plates": [example]}, indent=2,
                   ensure_ascii=False) + "\n", encoding="utf-8")

    print("wrote documentation assets to", ASSETS)
    return 0


PIPELINE_SVG = """<svg xmlns="http://www.w3.org/2000/svg" width="1240" height="280" viewBox="0 0 1240 280">
<defs><marker id="a" markerWidth="10" markerHeight="10" refX="9" refY="5" orient="auto"><path d="M0,0 L10,5 L0,10 z" fill="#57606a"/></marker></defs>
<rect width="1240" height="280" fill="#f6f8fa"/>
<text x="40" y="44" font-family="Segoe UI, Arial" font-size="23" font-weight="700" fill="#24292f">SaudiPlate inference pipeline</text>
<text x="40" y="72" font-family="Segoe UI, Arial" font-size="15" fill="#57606a">One full-scene image → one structured plate reading. The heavy work is two small ONNX models.</text>
<g font-family="Segoe UI, Arial">
<rect x="40" y="112" width="170" height="86" rx="12" fill="#ffffff" stroke="#2f81f7" stroke-width="2"/>
<text x="125" y="147" text-anchor="middle" font-size="16" font-weight="700" fill="#24292f">Image / frame</text>
<text x="125" y="171" text-anchor="middle" font-size="13" fill="#57606a">BGR or RGB</text>
<line x1="210" y1="155" x2="280" y2="155" stroke="#57606a" stroke-width="2" marker-end="url(#a)"/>
<rect x="290" y="112" width="200" height="86" rx="12" fill="#ffffff" stroke="#2f81f7" stroke-width="2"/>
<text x="390" y="147" text-anchor="middle" font-size="16" font-weight="700" fill="#24292f">Plate detector</text>
<text x="390" y="171" text-anchor="middle" font-size="13" fill="#57606a">YOLOv8n · 640 · 1 class</text>
<line x1="490" y1="155" x2="560" y2="155" stroke="#57606a" stroke-width="2" marker-end="url(#a)"/>
<rect x="570" y="112" width="220" height="86" rx="12" fill="#ffffff" stroke="#bf8700" stroke-width="2"/>
<text x="680" y="147" text-anchor="middle" font-size="16" font-weight="700" fill="#24292f">Plate crop</text>
<text x="680" y="171" text-anchor="middle" font-size="13" fill="#57606a">deskew · rotate · resize</text>
<line x1="790" y1="155" x2="860" y2="155" stroke="#57606a" stroke-width="2" marker-end="url(#a)"/>
<rect x="870" y="112" width="210" height="86" rx="12" fill="#ffffff" stroke="#8250df" stroke-width="2"/>
<text x="975" y="147" text-anchor="middle" font-size="16" font-weight="700" fill="#24292f">Character detector</text>
<text x="975" y="171" text-anchor="middle" font-size="13" fill="#57606a">27 Latin symbols · 640</text>
<line x1="1080" y1="155" x2="1135" y2="155" stroke="#57606a" stroke-width="2" marker-end="url(#a)"/>
<rect x="1140" y="112" width="70" height="86" rx="12" fill="#1f883d" stroke="#1f883d"/>
<text x="1175" y="151" text-anchor="middle" font-size="15" font-weight="700" fill="#ffffff">JSON</text>
<text x="1175" y="174" text-anchor="middle" font-size="11" fill="#d7f5df">read</text>
<text x="40" y="238" font-size="13" fill="#57606a">Saudi parser → digits · letters · Latin transliteration · Arabic display form · confidence · validity reason.</text>
</g></svg>"""

ARCH_SVG = """<svg xmlns="http://www.w3.org/2000/svg" width="1360" height="560" viewBox="0 0 1360 560">
<defs><marker id="a" markerWidth="10" markerHeight="10" refX="9" refY="5" orient="auto"><path d="M0,0 L10,5 L0,10 z" fill="#57606a"/></marker></defs>
<rect width="1360" height="560" fill="#f6f8fa"/>
<text x="40" y="44" font-family="Segoe UI, Arial" font-size="23" font-weight="700" fill="#24292f">YOLOv8n detector architecture</text>
<text x="40" y="72" font-family="Segoe UI, Arial" font-size="15" fill="#57606a">The plate and character models share the same small anchor-free detector family. Only the output width changes.</text>
<g font-family="Segoe UI, Arial">
<rect x="40" y="150" width="150" height="150" rx="14" fill="#ffffff" stroke="#2f81f7" stroke-width="2"/>
<text x="115" y="198" text-anchor="middle" font-size="17" font-weight="700" fill="#24292f">Input</text>
<text x="115" y="226" text-anchor="middle" font-size="14" fill="#57606a">640 × 640 × 3</text>
<text x="115" y="250" text-anchor="middle" font-size="12" fill="#57606a">letterboxed</text>
<line x1="190" y1="225" x2="255" y2="225" stroke="#57606a" stroke-width="2" marker-end="url(#a)"/>
<rect x="265" y="120" width="260" height="210" rx="14" fill="#ffffff" stroke="#2f81f7" stroke-width="2"/>
<text x="395" y="160" text-anchor="middle" font-size="17" font-weight="700" fill="#24292f">Backbone</text>
<text x="395" y="190" text-anchor="middle" font-size="13" fill="#57606a">Conv · C2f · SPPF</text>
<text x="395" y="216" text-anchor="middle" font-size="13" fill="#57606a">stride 8 / 16 / 32 features</text>
<text x="395" y="242" text-anchor="middle" font-size="13" fill="#57606a">3.0–3.1 M parameters</text>
<text x="395" y="268" text-anchor="middle" font-size="13" fill="#57606a">73 fused layers</text>
<line x1="525" y1="225" x2="590" y2="225" stroke="#57606a" stroke-width="2" marker-end="url(#a)"/>
<rect x="600" y="120" width="240" height="210" rx="14" fill="#ffffff" stroke="#bf8700" stroke-width="2"/>
<text x="720" y="160" text-anchor="middle" font-size="17" font-weight="700" fill="#24292f">Neck</text>
<text x="720" y="190" text-anchor="middle" font-size="13" fill="#57606a">PAN-FPN</text>
<text x="720" y="216" text-anchor="middle" font-size="13" fill="#57606a">multi-scale fusion</text>
<text x="720" y="242" text-anchor="middle" font-size="13" fill="#57606a">P3 · P4 · P5</text>
<line x1="840" y1="225" x2="905" y2="225" stroke="#57606a" stroke-width="2" marker-end="url(#a)"/>
<rect x="915" y="120" width="250" height="210" rx="14" fill="#ffffff" stroke="#8250df" stroke-width="2"/>
<text x="1040" y="160" text-anchor="middle" font-size="17" font-weight="700" fill="#24292f">Anchor-free head</text>
<text x="1040" y="190" text-anchor="middle" font-size="13" fill="#57606a">decoupled classification</text>
<text x="1040" y="216" text-anchor="middle" font-size="13" fill="#57606a">+ box regression</text>
<text x="1040" y="242" text-anchor="middle" font-size="13" fill="#57606a">8400 candidates</text>
<line x1="1165" y1="225" x2="1225" y2="225" stroke="#57606a" stroke-width="2" marker-end="url(#a)"/>
<rect x="1235" y="112" width="90" height="226" rx="12" fill="#1f883d"/>
<text x="1280" y="180" text-anchor="middle" font-size="14" font-weight="700" fill="#ffffff">Output</text>
<text x="1280" y="207" text-anchor="middle" font-size="12" fill="#d7f5df">1 × 5 ×</text>
<text x="1280" y="226" text-anchor="middle" font-size="12" fill="#d7f5df">8400</text>
<text x="1280" y="260" text-anchor="middle" font-size="12" fill="#d7f5df">plate</text>
<text x="1280" y="302" text-anchor="middle" font-size="12" fill="#d7f5df">1 × 31 ×</text>
<text x="1280" y="321" text-anchor="middle" font-size="12" fill="#d7f5df">8400</text>
<text x="1280" y="340" text-anchor="middle" font-size="12" fill="#d7f5df">chars</text>
</g>
<rect x="40" y="390" width="1240" height="120" rx="14" fill="#ffffff" stroke="#d0d7de"/>
<text x="62" y="424" font-family="Segoe UI, Arial" font-size="15" font-weight="700" fill="#24292f">Why this shape works on CPU</text>
<text x="62" y="454" font-family="Segoe UI, Arial" font-size="14" fill="#57606a">The detector is small enough for a laptop or SBC, while the two-stage crop keeps the character model focused on text instead of the whole scene.</text>
<text x="62" y="480" font-family="Segoe UI, Arial" font-size="14" fill="#57606a">INT8 quantization cuts the model size roughly in half and brings end-to-end CPU latency to about 65 ms on the reference machine.</text>
</svg>"""

DEPLOY_SVG = """<svg xmlns="http://www.w3.org/2000/svg" width="1240" height="480" viewBox="0 0 1240 480">
<defs><marker id="a" markerWidth="10" markerHeight="10" refX="9" refY="5" orient="auto"><path d="M0,0 L10,5 L0,10 z" fill="#57606a"/></marker></defs>
<rect width="1240" height="480" fill="#f6f8fa"/>
<text x="40" y="44" font-family="Segoe UI, Arial" font-size="23" font-weight="700" fill="#24292f">Deployment topology</text>
<text x="40" y="72" font-family="Segoe UI, Arial" font-size="15" fill="#57606a">The same ONNX files run on a PC today and on an ARM SBC later. No PyTorch is needed at inference time.</text>
<g font-family="Segoe UI, Arial">
<rect x="40" y="115" width="200" height="115" rx="14" fill="#ffffff" stroke="#2f81f7" stroke-width="2"/>
<text x="140" y="153" text-anchor="middle" font-size="17" font-weight="700" fill="#24292f">Image or camera</text>
<text x="140" y="180" text-anchor="middle" font-size="13" fill="#57606a">file · webcam · RTSP</text>
<text x="140" y="204" text-anchor="middle" font-size="13" fill="#57606a">OpenCV decode</text>
<line x1="240" y1="172" x2="310" y2="172" stroke="#57606a" stroke-width="2" marker-end="url(#a)"/>
<rect x="320" y="105" width="300" height="135" rx="14" fill="#ffffff" stroke="#1f883d" stroke-width="2"/>
<text x="470" y="143" text-anchor="middle" font-size="17" font-weight="700" fill="#24292f">ONNX Runtime · CPU</text>
<text x="470" y="170" text-anchor="middle" font-size="13" fill="#57606a">INT8 plate + INT8 character</text>
<text x="470" y="194" text-anchor="middle" font-size="13" fill="#57606a">fixed 640 input · 4 threads</text>
<text x="470" y="218" text-anchor="middle" font-size="13" fill="#57606a">no GPU required</text>
<line x1="620" y1="172" x2="690" y2="172" stroke="#57606a" stroke-width="2" marker-end="url(#a)"/>
<rect x="700" y="105" width="220" height="135" rx="14" fill="#ffffff" stroke="#bf8700" stroke-width="2"/>
<text x="810" y="143" text-anchor="middle" font-size="17" font-weight="700" fill="#24292f">Application</text>
<text x="810" y="170" text-anchor="middle" font-size="13" fill="#57606a">CLI · FastAPI · Python</text>
<text x="810" y="194" text-anchor="middle" font-size="13" fill="#57606a">Saudi format parser</text>
<text x="810" y="218" text-anchor="middle" font-size="13" fill="#57606a">validity + reason</text>
<line x1="920" y1="172" x2="990" y2="172" stroke="#57606a" stroke-width="2" marker-end="url(#a)"/>
<rect x="1000" y="105" width="200" height="135" rx="14" fill="#8250df" stroke="#8250df"/>
<text x="1100" y="146" text-anchor="middle" font-size="17" font-weight="700" fill="#ffffff">Structured result</text>
<text x="1100" y="174" text-anchor="middle" font-size="13" fill="#f0e8ff">Latin + Arabic</text>
<text x="1100" y="198" text-anchor="middle" font-size="13" fill="#f0e8ff">confidence + bbox</text>
<text x="1100" y="222" text-anchor="middle" font-size="13" fill="#f0e8ff">JSON / annotated image</text>
<rect x="40" y="300" width="560" height="130" rx="14" fill="#ffffff" stroke="#d0d7de"/>
<text x="62" y="334" font-size="16" font-weight="700" fill="#24292f">PC first</text>
<text x="62" y="362" font-size="14" fill="#57606a">Windows / Linux · Python 3.10+ · onnxruntime · opencv-python</text>
<text x="62" y="388" font-size="14" fill="#57606a">FastAPI service or batch CLI; ~15 FPS end-to-end on the reference CPU.</text>
<text x="62" y="414" font-size="14" fill="#57606a">Use the accuracy bundle when speed is not the constraint.</text>
<rect x="640" y="300" width="560" height="130" rx="14" fill="#ffffff" stroke="#d0d7de"/>
<text x="662" y="334" font-size="16" font-weight="700" fill="#24292f">Orange Pi / ARM later</text>
<text x="662" y="362" font-size="14" fill="#57606a">ARM64 Linux · onnxruntime CPU · INT8 models · 4 threads</text>
<text x="662" y="388" font-size="14" fill="#57606a">Measure on the target board; do not assume laptop latency.</text>
<text x="662" y="414" font-size="14" fill="#57606a">Keep the same preprocessing and character order for parity.</text>
</g></svg>"""


if __name__ == "__main__":
    raise SystemExit(main())
