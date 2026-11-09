"""Container readiness check without loading a second model."""
from __future__ import annotations

import json
import os
from urllib.request import urlopen


def main() -> int:
    port = int(os.environ.get("NLP_PORT", "8765"))
    try:
        with urlopen(f"http://127.0.0.1:{port}/api/health", timeout=3) as response:
            result = json.load(response)
        return 0 if result.get("ready") is True else 1
    except (OSError, ValueError):
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
