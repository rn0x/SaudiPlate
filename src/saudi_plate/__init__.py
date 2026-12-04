"""Saudi plate recognition package."""

__version__ = "1.0.0"

from .classes import (  # noqa: F401
    ARABIC_BY_LATIN,
    LATIN_CLASSES,
    PlateReading,
    canonical_latin,
    parse_plate,
    to_arabic,
)
