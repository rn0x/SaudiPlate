"""End-to-end Saudi plate reader: plate detector -> crop -> character reader."""
from __future__ import annotations

from dataclasses import dataclass, field
from itertools import combinations
from pathlib import Path
from typing import List, Optional, Sequence, Tuple

import cv2
import numpy as np

from .classes import LATIN_CLASSES, LETTERS, PlateReading, parse_plate
from .detector import Box, TorchYolo, YoloOnnx

PLATE_DETECTOR_CLASSES = ["license_plate"]


@dataclass
class PlateResult:
    reading: PlateReading
    plate_box: Optional[Box] = None
    char_boxes: List[Box] = field(default_factory=list)
    crop: Optional[np.ndarray] = None
    # Geometry needed to map character boxes back onto the original image.
    crop_origin: Tuple[int, int] = (0, 0)
    crop_scale: float = 1.0
    char_top: int = 0
    rotated: bool = False

    def to_dict(self, include_crop: bool = False) -> dict:
        d = self.reading.to_dict()
        if self.plate_box is not None:
            d["plate_box"] = [round(float(v), 2) for v in self.plate_box.as_tuple()]
            d["plate_score"] = round(float(self.plate_box.score), 4)
        d["char_count"] = len(self.char_boxes)
        if include_crop and self.crop is not None:
            d["crop_shape"] = list(self.crop.shape)
        return d


class SaudiPlateReader:
    def __init__(
        self,
        plate_model: str | Path,
        char_model: str | Path,
        plate_imgsz: int = 640,
        char_imgsz: int = 640,
        plate_conf: float = 0.30,
        char_conf: float = 0.25,
        iou: float = 0.5,
        providers: Optional[Sequence[str]] = None,
        assume_plate_crop: bool = False,
        retry_rotations: bool = True,
        char_top_crop: float = 0.0,
        char_scales: Sequence[int] = (640,),
        char_vote: Optional[bool] = None,
        char_strategy: str = "fallback",
        char_early_conf: float = 0.85,
        char_tta: bool = False,
        confusion_classifier: Optional[str | Path] = None,
        confusion_classes: Sequence[str] = ("B", "D", "R"),
        char_model_alt: Optional[str | Path] = None,
        fallback_plate_model: Optional[str | Path] = None,
        fallback_char_model: Optional[str | Path] = None,
        fallback_conf_threshold: float = 0.0,
        char_imgsz_alt: int = 512,
        backend: str = "onnx",
        device: str | int = 0,
        threads: int = 0,
        plate_agnostic_nms: bool = True,
    ) -> None:
        detector_cls = TorchYolo if backend == "torch" else YoloOnnx
        self.detector_class_names = list(PLATE_DETECTOR_CLASSES)
        self.char_detector_classes = list(LATIN_CLASSES)
        if backend == "torch":
            self.plate_detector = detector_cls(
                plate_model, self.detector_class_names, imgsz=plate_imgsz,
                conf=plate_conf, iou=iou, device=device, max_det=20,
                agnostic_nms=plate_agnostic_nms,
                intra_op_threads=(threads or None),
            )
            self.char_detector = detector_cls(
                char_model, self.char_detector_classes, imgsz=char_imgsz,
                conf=char_conf, iou=iou, device=device, max_det=30,
                intra_op_threads=(threads or None),
            )
        else:
            self.plate_detector = detector_cls(
                plate_model, self.detector_class_names, imgsz=plate_imgsz,
                conf=plate_conf, iou=iou, providers=providers, max_det=20,
                agnostic_nms=plate_agnostic_nms,
                intra_op_threads=(threads or None),
            )
            self.char_detector = detector_cls(
                char_model, self.char_detector_classes, imgsz=char_imgsz,
                conf=char_conf, iou=iou, providers=providers, max_det=30,
                intra_op_threads=(threads or None),
            )
        self.char_detector_alt = None
        self.char_imgsz_alt = int(char_imgsz_alt)
        if char_model_alt:
            if backend == "torch":
                self.char_detector_alt = detector_cls(
                    char_model_alt, self.char_detector_classes, imgsz=char_imgsz_alt,
                    conf=char_conf, iou=iou, device=device, max_det=30,
                    intra_op_threads=(threads or None),
                )
            else:
                self.char_detector_alt = detector_cls(
                    char_model_alt, self.char_detector_classes, imgsz=char_imgsz_alt,
                    conf=char_conf, iou=iou, providers=providers, max_det=30,
                    intra_op_threads=(threads or None),
                )
        self.plate_detector_fallback = None
        self.char_detector_fallback = None
        if fallback_plate_model:
            if backend == "torch":
                self.plate_detector_fallback = detector_cls(
                    fallback_plate_model, self.detector_class_names, imgsz=plate_imgsz,
                    conf=plate_conf, iou=iou, device=device, max_det=20,
                    agnostic_nms=plate_agnostic_nms,
                )
            else:
                self.plate_detector_fallback = detector_cls(
                    fallback_plate_model, self.detector_class_names, imgsz=plate_imgsz,
                    conf=plate_conf, iou=iou, providers=providers, max_det=20,
                    agnostic_nms=plate_agnostic_nms,
                    intra_op_threads=(threads or None),
                )
        if fallback_char_model:
            if backend == "torch":
                self.char_detector_fallback = detector_cls(
                    fallback_char_model, self.char_detector_classes, imgsz=char_imgsz,
                    conf=char_conf, iou=iou, device=device, max_det=30,
                )
            else:
                self.char_detector_fallback = detector_cls(
                    fallback_char_model, self.char_detector_classes, imgsz=char_imgsz,
                    conf=char_conf, iou=iou, providers=providers, max_det=30,
                    intra_op_threads=(threads or None),
                )
        self.fallback_conf_threshold = float(fallback_conf_threshold)
        self.assume_plate_crop = assume_plate_crop
        self.retry_rotations = retry_rotations
        self.char_top_crop = float(char_top_crop)
        self.char_scales = tuple(int(s) for s in char_scales) or (char_imgsz,)
        if char_vote is not None:
            char_strategy = "vote" if char_vote else "fallback"
        self.char_strategy = str(char_strategy).lower()
        if self.char_strategy not in ("fallback", "vote"):
            self.char_strategy = "fallback"
        self.char_early_conf = float(char_early_conf)
        self.char_tta = bool(char_tta)
        self.confusion_classes = list(confusion_classes)
        self.confusion_session = None
        self.confusion_input = None
        if confusion_classifier:
            try:
                import onnxruntime as ort
                self.confusion_session = ort.InferenceSession(str(confusion_classifier),
                                                            providers=["CPUExecutionProvider"])
                self.confusion_input = self.confusion_session.get_inputs()[0].name
            except Exception:
                self.confusion_session = None
    @classmethod
    def from_models(cls, models_dir: str | Path = "models/production", **kwargs) -> "SaudiPlateReader":
        models_dir = Path(models_dir)
        char_file = models_dir / "char_classes.txt"
        if char_file.exists():
            names = [line.strip() for line in char_file.read_text(encoding="utf-8").splitlines()
                     if line.strip() and not line.strip().startswith("#")]
            if names and names != LATIN_CLASSES:
                raise ValueError(
                    f"{char_file} must contain the 27 Saudi character classes in canonical order"
                )
        plate_file = models_dir / "plate_classes.txt"
        if plate_file.exists():
            names = [line.strip() for line in plate_file.read_text(encoding="utf-8").splitlines()
                     if line.strip() and not line.strip().startswith("#")]
            if names and names != PLATE_DETECTOR_CLASSES:
                raise ValueError(f"{plate_file} must contain exactly one class: license_plate")
        alt = models_dir / "char_det_512.onnx"
        if alt.exists() and "char_model_alt" not in kwargs:
            kwargs["char_model_alt"] = alt
            kwargs.setdefault("char_imgsz_alt", 512)
            # The primary model is fixed at 640; the 512 model is only a fallback.
            kwargs.setdefault("char_scales", (kwargs.get("char_imgsz", 640),))
        return cls(models_dir / "plate_det.onnx", models_dir / "char_det.onnx", **kwargs)

    @classmethod
    def from_torch(cls, plate_model: str | Path, char_model: str | Path, **kwargs) -> "SaudiPlateReader":
        kwargs.setdefault("backend", "torch")
        return cls(plate_model, char_model, **kwargs)

    @staticmethod
    def _dedupe(boxes: List[Box]) -> List[Box]:
        """Drop boxes that overlap the same character (different classes survive NMS)."""
        boxes = sorted(boxes, key=lambda b: b.score, reverse=True)
        kept: List[Box] = []
        for b in boxes:
            duplicate = False
            for k in kept:
                ix = max(0.0, min(b.x2, k.x2) - max(b.x1, k.x1))
                iy = max(0.0, min(b.y2, k.y2) - max(b.y1, k.y1))
                inter = ix * iy
                union = b.width * b.height + k.width * k.height - inter
                smaller = min(b.width * b.height, k.width * k.height)
                ix_frac = ix / max(1.0, min(b.width, k.width))
                iy_frac = iy / max(1.0, min(b.height, k.height))
                low_conf_overlap = (
                    ix_frac > 0.60 and iy_frac > 0.50
                    and min(b.score, k.score) < 0.55 * max(b.score, k.score)
                )
                if union > 0 and (inter / union > 0.45
                                  or (smaller > 0 and inter / smaller > 0.65)
                                  or low_conf_overlap):
                    duplicate = True
                    break
            if not duplicate:
                kept.append(b)
        return kept

    def _select_sequence(self, boxes: List[Box], w: int, h: int,
                         relaxed: bool = False) -> List[Box]:
        """Pick the most plausible Saudi character sequence from detections.

        Normal mode prefers the common Saudi 3 letters + 3/4 digits format.
        ``relaxed`` is used only when re-reading an already-isolated Saudi
        letter group: it keeps every plausible character box instead of
        enforcing the full plate format.
        """
        boxes = self._dedupe(boxes)
        if relaxed:
            filtered = []
            for b in boxes:
                if b.height < 0.12 * h:
                    continue
                if b.width > 0.55 * w:
                    continue
                if b.width / max(1.0, b.height) > 2.2:
                    continue
                # Drop a separate small Arabic row above the Latin row.
                if b.center_y < 0.18 * h and b.height < 0.28 * h:
                    continue
                filtered.append(b)
            if filtered:
                boxes = filtered
            boxes.sort(key=lambda b: b.center_x)
            return boxes[:12]
        # Characters on a Saudi plate are tall and occupy most of the row.
        filtered = []
        for b in boxes:
            if b.height < 0.18 * h:
                continue
            if b.width > 0.45 * w:
                continue
            if b.width / max(1.0, b.height) > 1.8:
                continue
            # Remove the Arabic row when the crop contains the whole plate.
            if b.center_y < 0.20 * h and b.height < 0.30 * h:
                continue
            filtered.append(b)
        if filtered:
            boxes = filtered
        boxes.sort(key=lambda b: b.center_x)
        if len(boxes) <= 7:
            return boxes

        pool = boxes if len(boxes) <= 12 else sorted(boxes, key=lambda b: b.score, reverse=True)[:12]
        pool.sort(key=lambda b: b.center_x)
        best: Optional[Tuple[Box, ...]] = None
        best_score = -1.0
        # Saudi formats vary: 1-4 digits and 1-3 letters.  Try every plausible
        # sequence length, but give the common 7-character format a small bonus
        # so a noisy extra box does not beat a clean standard plate.
        #
        # Score the format directly from the class counts instead of calling
        # parse_plate() for every combination.  With up to 12 boxes this is the
        # difference between a fast low-confidence retry and a combinatorial
        # blow-up (12 choose 7 * 6 lengths per OCR pass).
        for size in (7, 6, 5, 4, 3, 2):
            if len(pool) < size:
                continue
            for combo in combinations(pool, size):
                n_digits = sum(1 for b in combo if b.class_name.isdigit())
                n_letters = size - n_digits
                if not (1 <= n_digits <= 4 and 1 <= n_letters <= 3):
                    format_score = 0.0
                elif n_letters == 3 and n_digits in (3, 4):
                    format_score = 1.0
                else:
                    format_score = 0.5
                score = sum(b.score for b in combo)
                score += 2.0 * format_score
                score += 0.15 if size == 7 else 0.0
                score += 0.03 * size
                if score > best_score:
                    best_score = score
                    best = combo
        return list(best) if best is not None else boxes[:7]

    def _char_text_at(self, crop: np.ndarray, scale: int,
                      detector=None, relaxed: bool = False
                      ) -> Tuple[str, float, List[Box]]:
        detector = detector or self.char_detector
        old = detector.imgsz
        try:
            detector.imgsz = int(scale)
            boxes = detector.detect(crop)
        except Exception:
            return "", 0.0, []
        finally:
            detector.imgsz = old
        if not boxes:
            return "", 0.0, []
        h, w = crop.shape[:2]
        kept = self._select_sequence(boxes, w, h, relaxed=relaxed)
        text = "".join(b.class_name for b in kept)
        mean_conf = sum(b.score for b in kept) / max(1, len(kept))
        return text, mean_conf, kept

    def _char_text(self, crop: np.ndarray,
                   relaxed: bool = False,
                   use_tta: Optional[bool] = None) -> Tuple[str, float, List[Box]]:
        """Read Saudi characters with a fast primary pass and a fallback pass.

        ``fallback`` (default): run the primary model (640).  If the reading is a
        valid Saudi plate with high confidence, return it immediately.  Otherwise
        try the secondary model/scale (512) and keep the most confident valid
        reading.  This is both faster and more accurate than always running both
        models, and it lets the 512 model fix low-confidence 640 mistakes.

        ``vote``: run every model/scale and vote per character position.

        ``relaxed`` is only used when reading an already-isolated Saudi letter
        group.  It keeps all plausible characters and the most confident pass
        wins; the full plate format is validated by the caller.
        """
        if use_tta is None:
            use_tta = self.char_tta
        passes = [(self.char_detector, self.char_scales)]
        if self.char_detector_alt is not None:
            passes.append((self.char_detector_alt, (self.char_imgsz_alt,)))

        if relaxed:
            raw_candidates: List[Tuple[str, float, List[Box]]] = []
            for detector, scales in passes:
                for scale in scales:
                    text, conf, kept = self._char_text_at(
                        crop, scale, detector, relaxed=True)
                    if kept:
                        raw_candidates.append((text, conf, kept))
            if use_tta:
                for variant in self._tta_variants(crop):
                    text, conf, kept = self._char_text_at(
                        variant, self.char_scales[0] if self.char_scales else 640,
                        self.char_detector, relaxed=True)
                    if kept:
                        raw_candidates.append((text, conf, kept))
            if not raw_candidates:
                return "", 0.0, []
            return max(raw_candidates, key=lambda c: c[1])

        candidates: List[Tuple[str, float, List[Box], bool, int]] = []
        for pass_idx, (detector, scales) in enumerate(passes):
            for scale in scales:
                text, conf, kept = self._char_text_at(crop, scale, detector)
                if not kept:
                    continue
                reading = parse_plate(text)
                valid = reading.valid
                standard = reading.reason == "ok"
                candidates.append((text, conf, kept, valid, pass_idx))
                if (self.char_strategy == "fallback" and standard
                        and conf >= self.char_early_conf and not use_tta):
                    return text, conf, kept

        # TTA: run the primary model on a few photometric/geometric variants.
        # Boxes are not mapped back; these candidates contribute text/confidence
        # votes only.
        if use_tta:
            for variant in self._tta_variants(crop):
                text, conf, kept = self._char_text_at(
                    variant, self.char_scales[0] if self.char_scales else 640,
                    self.char_detector)
                if kept:
                    candidates.append((text, conf, kept, parse_plate(text).valid, 0))

        # Sequence completion (existing behaviour).
        six = next((c for c in candidates
                    if c[4] == 0 and len(c[0]) == 6 and len(c[2]) == 6), None)
        seven = next((c for c in candidates
                      if c[4] == 1 and len(c[0]) == 7 and len(c[2]) == 7), None)
        if six is not None and seven is not None:
            six_reading = parse_plate(six[0])
            last_char = seven[0][-1]
            matches = sum(a == b for a, b in zip(six[0], seven[0][:6]))
            if (len(six_reading.digits) in (3, 4)
                    and len(six_reading.letters) == 2
                    and last_char in LETTERS
                    and matches >= 5):
                completed = six[0] + last_char
                if parse_plate(completed).valid:
                    candidates.append(
                        (completed, six[1], six[2] + [seven[2][-1]], True, 0)
                    )

        # Per-position voting across candidates of the same length.  This is more
        # robust than whole-string confidence max for one hard character.
        by_len: dict[int, list] = {}
        for c in candidates:
            by_len.setdefault(len(c[0]), []).append(c)
        for length, group in by_len.items():
            if len(group) < 2 or length < 2:
                continue
            voted: List[str] = []
            voted_scores: List[float] = []
            for i in range(length):
                counts: dict[str, int] = {}
                score_sum: dict[str, float] = {}
                for (text, conf, kept, valid, _) in group:
                    if len(text) != length:
                        continue
                    ch = text[i]
                    counts[ch] = counts.get(ch, 0) + 1
                    score_sum[ch] = score_sum.get(ch, 0) + float(conf)
                if not counts:
                    continue
                ch = max(counts, key=lambda k: (counts[k], score_sum[k]))
                voted.append(ch)
                voted_scores.append(score_sum[ch] / max(1, counts[ch]))
            voted_text = "".join(voted)
            if not voted_text:
                continue
            rep = max(group, key=lambda c: c[1])[2]
            voted_conf = sum(c[1] for c in group) / max(1, len(group))
            candidates.append(
                (voted_text, voted_conf, rep, parse_plate(voted_text).valid, -1))

        if not candidates:
            return "", 0.0, []
        if self.char_strategy == "vote" and len(candidates) > 1 and len({len(c[2]) for c in candidates}) == 1:
            n = len(candidates[0][2])
            chars: List[str] = []
            scores: List[float] = []
            for i in range(n):
                best_box = max((c[2][i] for c in candidates), key=lambda b: b.score)
                chars.append(best_box.class_name)
                scores.append(best_box.score)
            rep = max(candidates, key=lambda c: c[1])[2]
            return "".join(chars), sum(scores) / max(1, n), rep
        standard = [c for c in candidates if parse_plate(c[0]).reason == "ok"]
        valid = [c for c in candidates if c[3]]
        best = max(standard or valid or candidates, key=lambda c: c[1])
        return best[0], best[1], best[2]

    def _tta_variants(self, crop: np.ndarray) -> List[np.ndarray]:
        """Cheap photometric/geometric variants for OCR voting."""
        variants: List[np.ndarray] = []
        try:
            lab = cv2.cvtColor(crop, cv2.COLOR_BGR2LAB)
            l, a, b = cv2.split(lab)
            clahe = cv2.createCLAHE(clipLimit=2.0, tileGridSize=(8, 8))
            l = clahe.apply(l)
            variants.append(cv2.cvtColor(cv2.merge((l, a, b)), cv2.COLOR_LAB2BGR))
        except Exception:
            pass
        for gamma in (0.75, 1.25):
            try:
                table = np.array([min(255, max(0, int(((i / 255.0) ** gamma) * 255)))
                                  for i in range(256)], dtype=np.uint8)
                variants.append(cv2.LUT(crop, table))
            except Exception:
                pass
        h, w = crop.shape[:2]
        for angle in (-4.0, 4.0):
            try:
                matrix = cv2.getRotationMatrix2D((w / 2, h / 2), angle, 1.0)
                variants.append(cv2.warpAffine(
                    crop, matrix, (w, h), flags=cv2.INTER_CUBIC,
                    borderMode=cv2.BORDER_REPLICATE))
            except Exception:
                pass
        return variants

    def _classify_confusable(self, crop: np.ndarray, box: Box) -> Tuple[Optional[str], float]:
        if self.confusion_session is None:
            return None, 0.0
        h, w = crop.shape[:2]
        x1 = max(0, int(box.x1) - 4)
        y1 = max(0, int(box.y1) - 4)
        x2 = min(w, int(box.x2) + 4)
        y2 = min(h, int(box.y2) + 4)
        if x2 - x1 < 4 or y2 - y1 < 4:
            return None, 0.0
        char_crop = crop[y1:y2, x1:x2]
        rgb = cv2.cvtColor(char_crop, cv2.COLOR_BGR2RGB)
        rgb = cv2.resize(rgb, (64, 64), interpolation=cv2.INTER_CUBIC)
        arr = rgb.astype(np.float32) / 255.0
        mean = np.array([0.485, 0.456, 0.406], dtype=np.float32)
        std = np.array([0.229, 0.224, 0.225], dtype=np.float32)
        arr = (arr - mean) / std
        arr = np.transpose(arr, (2, 0, 1))[None].astype(np.float32)
        try:
            logits = self.confusion_session.run(None, {self.confusion_input: arr})[0]
        except Exception:
            return None, 0.0
        logits = np.asarray(logits).reshape(-1)
        e = np.exp(logits - np.max(logits))
        prob = e / np.sum(e)
        idx = int(np.argmax(prob))
        if idx >= len(self.confusion_classes):
            return None, 0.0
        return self.confusion_classes[idx], float(prob[idx])

    def _recover_letter_tail(self, crop: np.ndarray, text: str, conf: float,
                             boxes: List[Box], content_right: Optional[float]
                             ) -> Tuple[str, float, List[Box]]:
        """Re-read the letter group when the tail character was missed.

        The character detector sometimes drops the last letter of a Saudi
        plate (for example ``2068ARB`` -> ``2068AR``).  The plate crop is wide,
        so the letters are small.  If there is a clear gap after the last
        detected letter and the reading has fewer than three letters, crop the
        letter group only and read it again at full resolution.  Digits are
        kept from the original reading, so this cannot change the number.
        """
        if content_right is None or not boxes:
            return text, conf, boxes
        reading = parse_plate(text)
        if not reading.valid or not reading.digits or not reading.letters:
            return text, conf, boxes
        if len(reading.letters) >= 3:
            return text, conf, boxes
        letter_boxes = [b for b in boxes if b.class_name in LETTERS]
        if not letter_boxes:
            return text, conf, boxes
        h, w = crop.shape[:2]
        content_x = int(round(float(content_right) * w))
        content_x = max(1, min(w, content_x))
        last_letter_x2 = max(b.x2 for b in letter_boxes)
        widths = sorted(b.width for b in boxes if b.width > 0)
        med_w = widths[len(widths) // 2] if widths else w * 0.1
        right_margin = content_x - last_letter_x2
        if right_margin < max(0.55 * med_w, 0.035 * w):
            return text, conf, boxes
        first_letter_x1 = min(b.x1 for b in letter_boxes)
        x1 = int(max(0, first_letter_x1 - 0.25 * med_w))
        x2 = int(min(w, content_x + 0.04 * w))
        if x2 - x1 < max(12, int(0.15 * w)):
            return text, conf, boxes
        sub = crop[:, x1:x2]
        if sub.size == 0:
            return text, conf, boxes
        t2, c2, b2 = self._char_text(sub, relaxed=True)
        keep = [b for b in b2 if b.class_name in LETTERS]
        keep.sort(key=lambda b: b.x1)
        letters2 = "".join(b.class_name for b in keep)
        if len(letters2) <= len(reading.letters):
            return text, conf, boxes
        letters2 = letters2[:3]
        if len(letters2) != len(reading.letters) + 1:
            return text, conf, boxes
        combined = reading.digits + letters2
        if not parse_plate(combined).valid:
            return text, conf, boxes
        # Keep the digit boxes and replace the old letter boxes with the
        # higher-resolution ones so annotated output stays coherent.
        digit_boxes = [b for b in boxes if b.class_name.isdigit()]
        shifted = [Box(b.x1 + x1, b.y1, b.x2 + x1, b.y2, b.score,
                       b.class_id, b.class_name) for b in keep]
        new_boxes = sorted(digit_boxes + shifted, key=lambda b: b.x1)
        return combined, (conf + c2) / 2.0, new_boxes

    def _read_crop(self, crop: np.ndarray,
                   content_right: Optional[float] = None
                   ) -> Tuple[str, float, List[Box], bool]:
        if self.char_top_crop > 0:
            h, _ = crop.shape[:2]
            top = int(h * self.char_top_crop)
            if top > 0 and h - top > 8:
                crop = crop[top:, :]
        text, conf, boxes = self._char_text(crop, use_tta=self.char_tta)
        text, conf, boxes = self._recover_letter_tail(
            crop, text, conf, boxes, content_right)
        valid = parse_plate(text).valid

        # If a character was missed, retry with a lower confidence threshold.
        if not valid or (parse_plate(text).reason != "ok" and len(boxes) < 7):
            old_conf = self.char_detector.conf
            old_alt_conf = (self.char_detector_alt.conf
                            if self.char_detector_alt is not None else None)
            try:
                self.char_detector.conf = min(old_conf, 0.12)
                if self.char_detector_alt is not None:
                    self.char_detector_alt.conf = min(old_alt_conf, 0.12)
                t2, c2, b2 = self._char_text(crop)
            finally:
                self.char_detector.conf = old_conf
                if self.char_detector_alt is not None:
                    self.char_detector_alt.conf = old_alt_conf
            t2_valid = parse_plate(t2).valid
            if (t2_valid and not valid) or (t2_valid == valid and c2 > conf + 0.03):
                text, conf, boxes, valid = t2, c2, b2, t2_valid

        if self.confusion_session is not None and boxes and parse_plate(text).valid:
            reading = parse_plate(text)
            if reading.letters:
                last_box = max(boxes, key=lambda b: b.x1)
                if last_box.class_name in ("D", "R"):
                    cls, cls_conf = self._classify_confusable(crop, last_box)
                    if cls == "B" and cls_conf >= 0.85:
                        text = text[:-1] + "B"
                        last_box.class_name = "B"
                        conf = max(conf, float(cls_conf))
                        valid = parse_plate(text).valid

        if self.retry_rotations and not valid:
            best = (text, conf, boxes)
            best_valid = valid
            h, w = crop.shape[:2]
            for angle in (-10.0, 10.0, -5.0, 5.0):
                matrix = cv2.getRotationMatrix2D((w / 2, h / 2), angle, 1.0)
                rotated = cv2.warpAffine(crop, matrix, (w, h), flags=cv2.INTER_CUBIC,
                                         borderMode=cv2.BORDER_REPLICATE)
                t, c, b = self._char_text(rotated)
                v = parse_plate(t).valid
                if (v and not best_valid) or (v == best_valid and c > best[1] + 0.05):
                    best = (t, c, b); best_valid = v
            return best[0], best[1], best[2], True
        return text, conf, boxes, False

    @staticmethod
    def _map_box_to_original(box: Box, code: int, w: int, h: int) -> Box:
        """Map a box from a rotated image back to the original coordinates."""
        x1, y1, x2, y2 = box.as_tuple()
        if code == cv2.ROTATE_90_CLOCKWISE:
            nx1, ny1, nx2, ny2 = y1, h - x2, y2, h - x1
        elif code == cv2.ROTATE_90_COUNTERCLOCKWISE:
            nx1, ny1, nx2, ny2 = w - y2, x1, w - y1, x2
        else:  # 180 degrees
            nx1, ny1, nx2, ny2 = w - x2, h - y2, w - x1, h - y1
        nx1 = max(0.0, min(w - 1.0, nx1)); nx2 = max(0.0, min(w - 1.0, nx2))
        ny1 = max(0.0, min(h - 1.0, ny1)); ny2 = max(0.0, min(h - 1.0, ny2))
        if nx2 < nx1:
            nx1, nx2 = nx2, nx1
        if ny2 < ny1:
            ny1, ny2 = ny2, ny1
        return Box(nx1, ny1, nx2, ny2, box.score, box.class_id, box.class_name)

    def _read_boxes(self, image: np.ndarray, plates: List[Box],
                    max_plates: int,
                    char_detector: Optional["YoloOnnx"] = None) -> List[PlateResult]:
        h, w = image.shape[:2]
        old_char = self.char_detector
        if char_detector is not None:
            self.char_detector = char_detector
        results: List[PlateResult] = []
        for pb in plates[:max_plates]:
            pad_x = 0.10 * pb.width
            pad_y = 0.16 * pb.height
            x1 = int(max(0, pb.x1 - pad_x)); x2 = int(min(w, pb.x2 + pad_x))
            y1 = int(max(0, pb.y1 - pad_y)); y2 = int(min(h, pb.y2 + pad_y))
            if x2 - x1 < 12 or y2 - y1 < 6:
                continue
            crop = image[y1:y2, x1:x2].copy()
            if crop.size == 0:
                continue
            orig_h, orig_w = crop.shape[:2]
            # Upscale small plates so characters have enough pixels.
            ch, cw = crop.shape[:2]
            if cw < 320:
                scale = 320.0 / cw
                crop = cv2.resize(crop, (int(cw * scale), int(ch * scale)), interpolation=cv2.INTER_CUBIC)
            elif cw > 1280:
                scale = 1280.0 / cw
                crop = cv2.resize(crop, (int(cw * scale), int(ch * scale)), interpolation=cv2.INTER_AREA)
            content_right = (pb.x2 - x1) / max(1.0, float(x2 - x1))
            content_right = max(0.05, min(0.98, content_right))
            text, conf, char_boxes, rotated = self._read_crop(
                crop, content_right=content_right)
            reading = parse_plate(text, confidence=conf, bbox=pb.as_tuple())
            crop_scale = crop.shape[1] / max(1, orig_w)
            char_top = 0
            if self.char_top_crop > 0:
                top = int(crop.shape[0] * self.char_top_crop)
                if top > 0 and crop.shape[0] - top > 8:
                    char_top = top
            results.append(PlateResult(
                reading=reading, plate_box=pb, char_boxes=char_boxes, crop=crop,
                crop_origin=(x1, y1), crop_scale=crop_scale, char_top=char_top,
                rotated=rotated,
            ))
        self.char_detector = old_char
        return results

    def read(self, image: np.ndarray, max_plates: int = 5) -> List[PlateResult]:
        if image is None or image.size == 0:
            return []
        h, w = image.shape[:2]
        if self.assume_plate_crop:
            # The caller already cropped the plate: skip detection so a
            # sub-region detector cannot trim real characters.
            plates = [Box(0, 0, w - 1, h - 1, 1.0, 0, "license_plate")]
            results = self._read_boxes(image, plates, max_plates)
            _conf = max((r.reading.confidence for r in results), default=0.0)
            if (self.char_detector_fallback is not None
                    and (not any(r.reading.valid for r in results)
                         or _conf < self.fallback_conf_threshold)):
                alt_results = self._read_boxes(
                    image, plates, max_plates,
                    char_detector=self.char_detector_fallback)
                if any(r.reading.valid for r in alt_results):
                    results = alt_results
            return results

        plates = self.plate_detector.detect(image)
        results = self._read_boxes(image, plates, max_plates)

        # Mixed-precision fallback: if the fast INT8 plate pass produced no
        # valid reading, retry the whole frame with the (slower) FP32 models.
        # This keeps the fast path for the common case while recovering the
        # few hard plates that INT8 mishandles.
        int8_conf = max((r.reading.confidence for r in results), default=0.0)
        if (self.plate_detector_fallback is not None
                and self.char_detector_fallback is not None
                and (not any(r.reading.valid for r in results)
                     or int8_conf < self.fallback_conf_threshold)):
            alt_plates = self.plate_detector_fallback.detect(image)
            alt_results = self._read_boxes(
                image, alt_plates, max_plates,
                char_detector=self.char_detector_fallback)
            if any(r.reading.valid for r in alt_results):
                results = alt_results

        # Rotation fallback for sideways/upside-down phone photos.  It only runs
        # when the normal pass produced no valid reading AND no confident plate
        # was found; an upright but blurry plate will not be fixed by rotating
        # the whole frame, so we avoid the extra cost there.  The blue-Ford
        # style 90-degree scene in the test set is recovered this way.
        best_plate_score = max((p.score for p in plates), default=0.0)
        if (self.retry_rotations and best_plate_score < 0.5
                and not any(r.reading.valid for r in results)):
            for code in (cv2.ROTATE_90_CLOCKWISE,
                         cv2.ROTATE_90_COUNTERCLOCKWISE,
                         cv2.ROTATE_180):
                rotated = cv2.rotate(image, code)
                rotated_plates = self.plate_detector.detect(rotated)
                if not rotated_plates:
                    continue
                rotated_results = self._read_boxes(rotated, rotated_plates, max_plates)
                for r in rotated_results:
                    if r.plate_box is not None:
                        mapped = self._map_box_to_original(r.plate_box, code, w, h)
                        r.plate_box = mapped
                        r.reading.bbox = mapped.as_tuple()
                    # Character boxes/crop belong to the rotated frame; do not
                    # use them to draw on the original image.
                    r.char_boxes = []
                    r.crop_origin = (0, 0)
                    r.crop_scale = 1.0
                    r.char_top = 0
                    r.rotated = True
                results.extend(rotated_results)
                if any(r.reading.valid for r in rotated_results):
                    break

        results.sort(key=lambda r: (r.reading.valid, r.reading.confidence), reverse=True)
        return results

    def read_file(self, path: str | Path, max_plates: int = 5) -> List[PlateResult]:
        image = cv2.imread(str(path))
        if image is None:
            raise FileNotFoundError(path)
        return self.read(image, max_plates=max_plates)


def annotate(image: np.ndarray, results: List[PlateResult]) -> np.ndarray:
    out = image.copy()
    for r in results:
        color = (60, 220, 60) if r.reading.valid else (60, 160, 255)
        if r.plate_box is not None:
            x1, y1, x2, y2 = [int(v) for v in r.plate_box.as_tuple()]
            cv2.rectangle(out, (x1, y1), (x2, y2), color, 2, cv2.LINE_AA)
            status = "ok" if r.reading.valid else "invalid"
            label = f"{r.reading.latin or r.reading.raw}  {r.reading.confidence:.2f}  {status}"
            (tw, th), _ = cv2.getTextSize(label, cv2.FONT_HERSHEY_SIMPLEX, 0.7, 2)
            cv2.rectangle(out, (x1, max(0, y1 - th - 10)), (x1 + tw + 8, y1), color, -1)
            cv2.putText(out, label, (x1 + 4, max(18, y1 - 6)), cv2.FONT_HERSHEY_SIMPLEX,
                        0.7, (15, 15, 15), 2, cv2.LINE_AA)
        if not r.rotated:
            ox, oy = r.crop_origin
            s = r.crop_scale or 1.0
            for b in r.char_boxes:
                bx1 = int(ox + b.x1 / s)
                bx2 = int(ox + b.x2 / s)
                by1 = int(oy + (r.char_top + b.y1) / s)
                by2 = int(oy + (r.char_top + b.y2) / s)
                cv2.rectangle(out, (bx1, by1), (bx2, by2), (255, 160, 40), 1, cv2.LINE_AA)
    return out
