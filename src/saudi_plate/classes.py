"""Saudi (KSA) licence-plate classes and normalisation.

The Latin transliteration used on Saudi plates has exactly 27 symbols:
10 digits + 17 letters.  The Arabic letters are mapped according to the
official table (see Wikipedia: Vehicle registration plates of Saudi Arabia).

    ا A   ب B   ح J   د D   ر R   س S   ص X   ط T   ع E
    ق G   ك K   ل L   م Z   ن N   هـ H   و U   ى V

Note that م is transliterated as **Z**, not M.  That is why M is absent and
Z is present in the class list.
"""
from __future__ import annotations

from dataclasses import dataclass, asdict
from typing import Dict, List, Optional, Tuple

# Order MUST match the training labels (0..26).
LATIN_CLASSES: List[str] = [
    "0", "1", "2", "3", "4", "5", "6", "7", "8", "9",
    "A", "B", "D", "E", "G", "H", "J", "K", "L", "N",
    "R", "S", "T", "U", "V", "X", "Z",
]

DIGITS = set("0123456789")
LETTERS = set("ABDEGHJKLNRSTUVXZ")

ARABIC_BY_LATIN: Dict[str, str] = {
    "A": "ا",
    "B": "ب",
    "J": "ح",
    "D": "د",
    "R": "ر",
    "S": "س",
    "X": "ص",
    "T": "ط",
    "E": "ع",
    "G": "ق",
    "K": "ك",
    "L": "ل",
    "Z": "م",
    "N": "ن",
    "H": "هـ",
    "U": "و",
    "V": "ى",
}

LATIN_BY_ARABIC: Dict[str, str] = {v: k for k, v in ARABIC_BY_LATIN.items()}

ARABIC_DIGITS = {
    "0": "٠", "1": "١", "2": "٢", "3": "٣", "4": "٤",
    "5": "٥", "6": "٦", "7": "٧", "8": "٨", "9": "٩",
}

# Common OCR confusions.  Used only for *soft* correction, never silently.
CONFUSIONS: Dict[str, Tuple[str, ...]] = {
    "0": ("O", "D", "Q"),
    "1": ("I", "L", "7"),
    "2": ("Z", "7"),
    "3": ("8", "B"),
    "4": ("A", "H"),
    "5": ("S", "6"),
    "6": ("5", "G", "8"),
    "7": ("1", "2", "T"),
    "8": ("3", "B", "6"),
    "9": ("4", "G"),
    "A": ("4", "H"),
    "B": ("8", "D", "R"),
    "D": ("0", "B", "O"),
    "E": ("F", "3"),
    "G": ("6", "9", "Q"),
    "H": ("A", "M", "N"),
    "J": ("I", "1"),
    "K": ("X", "R"),
    "L": ("1", "I"),
    "N": ("H", "M"),
    "R": ("B", "K", "P"),
    "S": ("5", "8"),
    "T": ("7", "1"),
    "U": ("V", "0"),
    "V": ("U", "Y"),
    "X": ("K", "Y"),
    "Z": ("2", "7"),
}


@dataclass
class PlateReading:
    """A normalised reading of one Saudi plate."""

    latin: str
    digits: str
    letters: str
    arabic: str
    valid: bool
    confidence: float
    reason: str = ""
    raw: str = ""
    bbox: Optional[Tuple[float, float, float, float]] = None

    def to_dict(self) -> dict:
        d = asdict(self)
        if self.bbox is not None:
            d["bbox"] = [round(float(v), 2) for v in self.bbox]
        d["confidence"] = round(float(self.confidence), 4)
        return d


def clean_latin(text: str) -> str:
    """Keep only the 27 legal Latin symbols, uppercase."""
    return "".join(ch for ch in (text or "").upper() if ch in DIGITS or ch in LETTERS)


def split_latin(text: str) -> Tuple[str, str]:
    """Return (digits, letters) in the order they appear, each cleaned."""
    text = clean_latin(text)
    digits = "".join(ch for ch in text if ch in DIGITS)
    letters = "".join(ch for ch in text if ch in LETTERS)
    return digits, letters


def _order_candidates(raw: str) -> List[str]:
    """Possible canonical orders for a noisy string.

    Saudi plates are printed with numbers then letters in Latin (left to
    right).  OCR may return letters first, so we test both.
    """
    digits, letters = split_latin(raw)
    if not digits or not letters:
        return [raw]
    return [digits + letters, letters + digits]


def saudi_layout_score(digits: str, letters: str) -> float:
    """How typical a Saudi plate format is.

    Saudi plates are not limited to the modern 3 letters + 3/4 digits format.
    Older and special plates can have 1-4 digits and 1-3 letters.  The common
    format gets a higher score so OCR still prefers it, but other legal formats
    are accepted instead of being rejected.
    """
    if not (1 <= len(digits) <= 4 and 1 <= len(letters) <= 3):
        return 0.0
    if len(letters) == 3 and len(digits) in (3, 4):
        return 1.0
    return 0.5


def parse_plate(raw: str, confidence: float = 1.0,
                bbox: Optional[Tuple[float, float, float, float]] = None) -> PlateReading:
    """Parse a raw OCR string into a validated Saudi plate reading.

    Accepted Saudi formats are 1-4 digits and 1-3 letters.  The common
    ``3 letters + 3/4 digits`` format is preferred when both orders are
    possible, but it is not the only valid format.
    """
    raw_clean = clean_latin(raw)
    best: Optional[PlateReading] = None
    best_score = -1.0
    for candidate in _order_candidates(raw_clean):
        digits, letters = split_latin(candidate)
        format_score = saudi_layout_score(digits, letters)
        arabic_letters = " ".join(ARABIC_BY_LATIN.get(ch, ch) for ch in letters)
        arabic_digits = "".join(ARABIC_DIGITS.get(ch, ch) for ch in digits)
        arabic = f"{arabic_letters} {arabic_digits}".strip()
        if format_score > 0:
            reading = PlateReading(
                latin=digits + letters,
                digits=digits,
                letters=letters,
                arabic=arabic,
                valid=True,
                confidence=confidence,
                reason="ok" if format_score >= 1.0 else "ok (non-standard format)",
                raw=raw,
                bbox=bbox,
            )
        else:
            reading = PlateReading(
                latin=digits + letters,
                digits=digits,
                letters=letters,
                arabic=arabic,
                valid=False,
                confidence=confidence,
                reason=(f"expected 1-4 digits + 1-3 letters, got "
                        f"{len(digits)} digits + {len(letters)} letters"),
                raw=raw,
                bbox=bbox,
            )
        score = format_score * 2.0 + 0.01 * (len(digits) + len(letters))
        if score > best_score:
            best_score = score
            best = reading
    if best is not None:
        return best
    return PlateReading(
        latin="", digits="", letters="", arabic="", valid=False,
        confidence=confidence, reason="empty", raw=raw, bbox=bbox,
    )


def canonical_latin(text: str) -> str:
    """Best-effort canonical Latin plate string (digits then letters)."""
    return parse_plate(text).latin


def to_arabic(latin: str) -> str:
    """Convert a canonical Latin plate string to its Arabic display form."""
    return parse_plate(latin).arabic
