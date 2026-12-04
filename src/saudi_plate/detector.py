"""Lightweight YOLOv8 ONNX detector (CPU or CUDA via ONNX Runtime).

No PyTorch / Ultralytics dependency at inference time.  This is the code that
will run on the Orange Pi.
"""
from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
from typing import List, Optional, Sequence, Tuple

import cv2
import numpy as np


@dataclass
class Box:
    x1: float
    y1: float
    x2: float
    y2: float
    score: float
    class_id: int
    class_name: str

    @property
    def width(self) -> float:
        return max(0.0, self.x2 - self.x1)

    @property
    def height(self) -> float:
        return max(0.0, self.y2 - self.y1)

    @property
    def center_x(self) -> float:
        return (self.x1 + self.x2) / 2

    @property
    def center_y(self) -> float:
        return (self.y1 + self.y2) / 2

    def as_tuple(self) -> Tuple[float, float, float, float]:
        return self.x1, self.y1, self.x2, self.y2


def letterbox(image: np.ndarray, new_size: int = 640,
              color: Tuple[int, int, int] = (114, 114, 114)) -> Tuple[np.ndarray, float, Tuple[int, int]]:
    """Resize with unchanged aspect ratio and pad to a square."""
    h, w = image.shape[:2]
    r = min(new_size / h, new_size / w)
    new_w, new_h = int(round(w * r)), int(round(h * r))
    if (new_w, new_h) != (w, h):
        image = cv2.resize(image, (new_w, new_h), interpolation=cv2.INTER_LINEAR)
    dw = (new_size - new_w) / 2
    dh = (new_size - new_h) / 2
    top, bottom = int(round(dh - 0.1)), int(round(dh + 0.1))
    left, right = int(round(dw - 0.1)), int(round(dw + 0.1))
    image = cv2.copyMakeBorder(image, top, bottom, left, right, cv2.BORDER_CONSTANT, value=color)
    return image, r, (left, top)


def nms(boxes: np.ndarray, scores: np.ndarray, class_ids: np.ndarray,
        iou_threshold: float = 0.5, max_boxes: int = 300) -> List[int]:
    """Class-aware NMS.  boxes: (N,4) xyxy.

    Uses OpenCV's C++ batched NMS when available (fast on CPU); falls back to a
    vectorised NumPy loop.  The candidate list is capped to the top ``max_boxes``
    scores first, which is what Ultralytics does too.
    """
    if len(boxes) == 0:
        return []
    if len(scores) > max_boxes:
        top = np.argpartition(-scores, max_boxes)[:max_boxes]
        boxes, scores, class_ids = boxes[top], scores[top], class_ids[top]
    try:
        xywh = np.stack(
            [boxes[:, 0], boxes[:, 1], boxes[:, 2] - boxes[:, 0], boxes[:, 3] - boxes[:, 1]],
            axis=1,
        )
        ids = cv2.dnn.NMSBoxesBatched(
            xywh.tolist(), scores.tolist(), class_ids.tolist(), 0.0, float(iou_threshold)
        )
        keep = [int(i) for i in np.asarray(ids).ravel().tolist()]
        keep.sort(key=lambda i: float(scores[i]), reverse=True)
        return keep
    except Exception:
        pass

    # Fallback: offset boxes per class so different classes do not suppress each other.
    offsets = class_ids.astype(np.float32)[:, None] * 4096.0
    shifted = boxes + offsets
    order = scores.argsort()[::-1]
    keep: List[int] = []
    while order.size > 0:
        i = int(order[0])
        keep.append(i)
        if order.size == 1:
            break
        rest = order[1:]
        xx1 = np.maximum(shifted[i, 0], shifted[rest, 0])
        yy1 = np.maximum(shifted[i, 1], shifted[rest, 1])
        xx2 = np.minimum(shifted[i, 2], shifted[rest, 2])
        yy2 = np.minimum(shifted[i, 3], shifted[rest, 3])
        w = np.maximum(0.0, xx2 - xx1)
        h = np.maximum(0.0, yy2 - yy1)
        inter = w * h
        area_i = (shifted[i, 2] - shifted[i, 0]) * (shifted[i, 3] - shifted[i, 1])
        area_r = (shifted[rest, 2] - shifted[rest, 0]) * (shifted[rest, 3] - shifted[rest, 1])
        union = area_i + area_r - inter
        iou = inter / np.maximum(union, 1e-9)
        order = rest[iou <= iou_threshold]
    return keep


class YoloOnnx:
    """A minimal YOLOv8 ONNX detector."""

    def __init__(
        self,
        model_path: str | Path,
        class_names: Sequence[str],
        imgsz: int = 640,
        conf: float = 0.25,
        iou: float = 0.5,
        providers: Optional[Sequence[str]] = None,
        max_det: int = 100,
        agnostic_nms: bool = False,
        intra_op_threads: Optional[int] = None,
        inter_op_threads: Optional[int] = None,
    ) -> None:
        import onnxruntime as ort

        self.model_path = Path(model_path)
        self.class_names = list(class_names)
        self.imgsz = int(imgsz)
        self.conf = float(conf)
        self.iou = float(iou)
        self.max_det = int(max_det)
        self.agnostic_nms = bool(agnostic_nms)
        if not self.model_path.exists():
            raise FileNotFoundError(self.model_path)

        available = ort.get_available_providers()
        if providers is None:
            providers = ["CPUExecutionProvider"]
            if "CUDAExecutionProvider" in available:
                providers = ["CUDAExecutionProvider", "CPUExecutionProvider"]
        sess_options = ort.SessionOptions()
        sess_options.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
        if intra_op_threads is not None:
            sess_options.intra_op_num_threads = max(1, int(intra_op_threads))
        if inter_op_threads is not None:
            sess_options.inter_op_num_threads = max(1, int(inter_op_threads))
        self.session = ort.InferenceSession(
            str(self.model_path), sess_options=sess_options, providers=list(providers)
        )
        inp = self.session.get_inputs()[0]
        self.input_name = inp.name
        self.input_shape = inp.shape
        self.dynamic = any(isinstance(v, str) for v in inp.shape)
        self.model_imgsz = inp.shape[2] if len(inp.shape) > 2 and isinstance(inp.shape[2], int) else None
        self.output_names = [o.name for o in self.session.get_outputs()]
        self.providers = self.session.get_providers()

    def preprocess(self, image: np.ndarray) -> Tuple[np.ndarray, float, Tuple[int, int]]:
        padded, ratio, pad = letterbox(image, self.imgsz)
        # blobFromImage does swapRB + scale + NCHW conversion in C++ and is a
        # few milliseconds faster than the equivalent NumPy transpose.
        try:
            tensor = cv2.dnn.blobFromImage(
                padded, 1.0 / 255.0, (self.imgsz, self.imgsz), swapRB=True, crop=False
            )
        except Exception:
            rgb = cv2.cvtColor(padded, cv2.COLOR_BGR2RGB)
            tensor = rgb.transpose(2, 0, 1)[None].astype(np.float32) / 255.0
            tensor = np.ascontiguousarray(tensor)
        return tensor, ratio, pad

    def detect(self, image: np.ndarray,
               classes: Optional[Sequence[int]] = None,
               tile: bool = False,
               tile_size: Optional[int] = None,
               tile_overlap: float = 0.25) -> List[Box]:
        if image is None or image.size == 0:
            return []
        if not tile:
            return self._detect_once(image, classes=classes)
        h0, w0 = image.shape[:2]
        ts = int(tile_size or self.imgsz)
        ts = max(64, min(ts, max(h0, w0)))
        stride = max(1, int(ts * (1.0 - float(tile_overlap))))
        collected: List[Box] = []
        ys = list(range(0, max(1, h0 - ts + 1), stride))
        xs = list(range(0, max(1, w0 - ts + 1), stride))
        if not ys or ys[-1] + ts < h0:
            ys.append(max(0, h0 - ts))
        if not xs or xs[-1] + ts < w0:
            xs.append(max(0, w0 - ts))
        for y in ys:
            for x in xs:
                y2 = min(h0, y + ts)
                x2 = min(w0, x + ts)
                if y2 - y < 32 or x2 - x < 32:
                    continue
                tile_img = image[y:y2, x:x2]
                for b in self._detect_once(tile_img, classes=classes):
                    collected.append(Box(
                        b.x1 + x, b.y1 + y, b.x2 + x, b.y2 + y,
                        b.score, b.class_id, b.class_name))
        if not collected:
            return []
        arr = np.asarray([b.as_tuple() for b in collected], dtype=np.float32)
        scores = np.asarray([b.score for b in collected], dtype=np.float32)
        cls_ids = np.asarray([b.class_id for b in collected], dtype=np.int64)
        keep = nms(arr, scores, cls_ids, self.iou, max_boxes=self.max_det)
        return [collected[i] for i in keep]

    def _detect_once(self, image: np.ndarray,
                     classes: Optional[Sequence[int]] = None) -> List[Box]:
        if image is None or image.size == 0:
            return []
        h0, w0 = image.shape[:2]
        tensor, ratio, (pad_x, pad_y) = self.preprocess(image)
        outputs = self.session.run(self.output_names, {self.input_name: tensor})
        pred = np.asarray(outputs[0])
        if pred.ndim == 3:
            pred = pred[0]
        # Expected: (4+nc, N) or (N, 4+nc)
        nc = len(self.class_names)
        if pred.shape[0] in (4 + nc, 5 + nc) and pred.shape[1] > pred.shape[0]:
            pred = pred.T
        if pred.shape[1] not in (4 + nc, 5 + nc):
            # Fall back: take the first 4+nc columns.
            if pred.shape[1] > 4 + nc:
                pred = pred[:, : 4 + nc]
            else:
                return []

        boxes_xywh = pred[:, :4].astype(np.float32)
        raw_scores = pred[:, 4:].astype(np.float32)
        if raw_scores.shape[1] == nc + 1:
            obj = raw_scores[:, :1]
            raw_scores = raw_scores[:, 1:] * obj
        elif raw_scores.shape[1] != nc:
            raw_scores = raw_scores[:, :nc]

        if classes is not None:
            # Constrained classification: pick the best allowed class for each
            # region instead of dropping regions whose top class is disallowed.
            allowed = np.asarray(sorted({int(c) for c in classes
                                         if 0 <= int(c) < raw_scores.shape[1]}),
                                 dtype=np.int64)
            if allowed.size == 0:
                return []
            masked = np.full_like(raw_scores, -np.inf)
            masked[:, allowed] = raw_scores[:, allowed]
            raw_scores = masked

        class_ids = raw_scores.argmax(axis=1)
        scores = raw_scores[np.arange(len(raw_scores)), class_ids]
        mask = scores >= self.conf
        if not np.any(mask):
            return []
        boxes_xywh = boxes_xywh[mask]
        scores = scores[mask]
        class_ids = class_ids[mask]

        x, y, w, h = boxes_xywh.T
        boxes = np.stack([x - w / 2, y - h / 2, x + w / 2, y + h / 2], axis=1)
        nms_classes = np.zeros_like(class_ids) if self.agnostic_nms else class_ids
        keep = nms(boxes, scores, nms_classes, self.iou)
        if len(keep) > self.max_det:
            keep = keep[: self.max_det]

        result: List[Box] = []
        for i in keep:
            x1, y1, x2, y2 = boxes[i]
            # Undo letterbox.
            x1 = (x1 - pad_x) / ratio
            x2 = (x2 - pad_x) / ratio
            y1 = (y1 - pad_y) / ratio
            y2 = (y2 - pad_y) / ratio
            x1 = float(np.clip(x1, 0, w0 - 1)); x2 = float(np.clip(x2, 0, w0 - 1))
            y1 = float(np.clip(y1, 0, h0 - 1)); y2 = float(np.clip(y2, 0, h0 - 1))
            if x2 <= x1 or y2 <= y1:
                continue
            cid = int(class_ids[i])
            result.append(Box(x1, y1, x2, y2, float(scores[i]), cid,
                              self.class_names[cid] if cid < len(self.class_names) else str(cid)))
        result.sort(key=lambda b: b.score, reverse=True)
        return result

    def warmup(self) -> None:
        dummy = np.zeros((self.imgsz, self.imgsz, 3), dtype=np.uint8)
        self.detect(dummy)


class TorchYolo:
    """Same interface as :class:`YoloOnnx`, backed by Ultralytics/PyTorch.

    Used for evaluation before ONNX export, and for users who prefer PyTorch.
    """

    def __init__(
        self,
        model_path: str | Path,
        class_names: Sequence[str],
        imgsz: int = 640,
        conf: float = 0.25,
        iou: float = 0.5,
        device: str | int = 0,
        max_det: int = 100,
        agnostic_nms: bool = False,
    ) -> None:
        from ultralytics import YOLO

        self.model = YOLO(str(model_path))
        self.class_names = list(class_names)
        self.imgsz = int(imgsz)
        self.conf = float(conf)
        self.iou = float(iou)
        self.device = device
        self.max_det = int(max_det)
        self.agnostic_nms = bool(agnostic_nms)

    def detect(self, image: np.ndarray,
               classes: Optional[Sequence[int]] = None) -> List[Box]:
        if image is None or image.size == 0:
            return []
        predict_kwargs = {}
        if classes is not None:
            predict_kwargs["classes"] = [int(c) for c in classes]
        res = self.model.predict(
            image, conf=self.conf, iou=self.iou, imgsz=self.imgsz,
            device=self.device, max_det=self.max_det, verbose=False,
            agnostic_nms=self.agnostic_nms, **predict_kwargs,
        )[0]
        boxes = res.boxes
        if boxes is None or len(boxes) == 0:
            return []
        xyxy = boxes.xyxy.cpu().numpy()
        cls = boxes.cls.cpu().numpy().astype(int)
        scores = boxes.conf.cpu().numpy()
        out: List[Box] = []
        for (x1, y1, x2, y2), cid, score in zip(xyxy, cls, scores):
            name = self.class_names[cid] if 0 <= cid < len(self.class_names) else str(cid)
            out.append(Box(float(x1), float(y1), float(x2), float(y2), float(score), int(cid), name))
        out.sort(key=lambda b: b.score, reverse=True)
        return out

    def warmup(self) -> None:
        dummy = np.zeros((self.imgsz, self.imgsz, 3), dtype=np.uint8)
        self.detect(dummy)
