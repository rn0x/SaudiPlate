"""Allow ``python -m saudiplate_engine`` in source and frozen builds."""
from __future__ import annotations

from .cli import main

raise SystemExit(main())
