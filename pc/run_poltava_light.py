from __future__ import annotations

import os
import traceback
from pathlib import Path

# Ensure PyInstaller bundles dynamic lxml submodules
import lxml._elementpath  # noqa: F401
import lxml.etree  # noqa: F401

from poltava_light.app import main

if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except SystemExit:
        raise
    except Exception:
        log_dir = Path(os.environ.get("LOCALAPPDATA") or Path.home()) / "PoltavaLight"
        log_dir.mkdir(parents=True, exist_ok=True)
        (log_dir / "crash.log").write_text(traceback.format_exc(), encoding="utf-8")
        raise
