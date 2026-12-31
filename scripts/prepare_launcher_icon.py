#!/usr/bin/env python3
"""Generate compact Android image resources without changing the original artwork in Git."""
from pathlib import Path
from PIL import Image, ImageOps

root = Path(__file__).resolve().parents[1]
source = root / "android/src/main/res/drawable-nodpi/castdoo_logo.png"
launcher = root / "android/src/main/res/mipmap-xxxhdpi/castdoo_launcher.png"
optimized = source.with_suffix(".webp")

with Image.open(source) as original:
    original.load()
    artwork = original.convert("RGBA")
    side = max(artwork.size)
    square = Image.new("RGBA", (side, side), (249, 245, 235, 255))
    square.alpha_composite(artwork, ((side - artwork.width) // 2, (side - artwork.height) // 2))

    # The icon is displayed at Android launcher sizes; 512px preserves detail
    # without packaging a full-resolution copy of the artwork.
    launcher.parent.mkdir(parents=True, exist_ok=True)
    square.resize((512, 512), Image.Resampling.LANCZOS).save(
        launcher, format="PNG", optimize=True
    )

    # The drawable is referenced by the adaptive launcher foreground and app UI.
    # Replace the large PNG in the build workspace (not in Git) with a single
    # optimized WebP under the same Android resource name.
    display = artwork.copy()
    display.thumbnail((1024, 1024), Image.Resampling.LANCZOS)
    display.save(optimized, format="WEBP", quality=92, method=6)
    source.unlink()

    print(
        f"Launcher: {artwork.size} -> 512x512 PNG; "
        f"drawable: {display.size} WebP {optimized.stat().st_size:,} bytes; "
        "original source remains unchanged in Git"
    )
