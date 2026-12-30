#!/usr/bin/env python3
"""Build a square, lossless Android launcher icon from the untouched uploaded artwork."""
from pathlib import Path
from PIL import Image

root = Path(__file__).resolve().parents[1]
source = root / "android/src/main/res/drawable-nodpi/castdoo_logo.png"
destination = root / "android/src/main/res/mipmap-xxxhdpi/castdoo_launcher.png"
with Image.open(source) as original:
    original.load()
    artwork = original.convert("RGBA")
    side = max(artwork.size)
    # Do not scale or crop the user artwork; only pad to a square.
    square = Image.new("RGBA", (side, side), (249, 245, 235, 255))
    square.alpha_composite(artwork, ((side - artwork.width) // 2, (side - artwork.height) // 2))
    destination.parent.mkdir(parents=True, exist_ok=True)
    square.save(destination, format="PNG", optimize=False)
    assert square.width == square.height
    print(f"Launcher icon: {artwork.size} -> {square.size}; original artwork unchanged")
