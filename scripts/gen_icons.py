#!/usr/bin/env python3
"""
Generate installer icons from the Ortol artwork in branding/ortol-icon.png.

Usage:
  python3 scripts/gen_icons.py

Outputs (desktopApp/src/desktopMain/resources/):
  logo.png  - 512x512                 (Linux AppImage, window and tray icon)
  logo.ico  - multi-size ICO          (Windows, on Windows runners)
  MSIX_ASSETS_DIR/Logo{44,50,150}.png (Windows, when that variable is set)

The committed icons come from scripts/gen_brand_assets.py; this script only
regenerates the installer copies in CI so they always match the artwork.
"""

import os
import platform
from pathlib import Path

REPO_ROOT = Path(__file__).parent.parent
SOURCE = REPO_ROOT / "branding" / "ortol-icon.png"
RESOURCES = REPO_ROOT / "desktopApp" / "src" / "desktopMain" / "resources"

ICO_SIZES = [16, 24, 32, 48, 64, 128, 256]


def main():
    try:
        from PIL import Image
    except ImportError as error:
        raise SystemExit("Pillow is required; install the pinned icon-generation dependency first") from error

    source = Image.open(SOURCE).convert("RGBA")
    print(f"Generating installer icons (platform={platform.system()})...")

    source.resize((512, 512), Image.LANCZOS).save(RESOURCES / "logo.png")
    print(f"  logo.png -> {RESOURCES / 'logo.png'}")

    if platform.system() == "Windows":
        source.resize((256, 256), Image.LANCZOS).save(
            RESOURCES / "logo.ico", format="ICO", sizes=[(s, s) for s in ICO_SIZES]
        )
        print(f"  logo.ico -> {RESOURCES / 'logo.ico'}")
        if assets := os.environ.get("MSIX_ASSETS_DIR"):
            directory = Path(assets)
            directory.mkdir(parents=True, exist_ok=True)
            for size in (44, 50, 150):
                source.resize((size, size), Image.LANCZOS).save(directory / f"Logo{size}.png")

    print("Done.")


if __name__ == "__main__":
    main()
