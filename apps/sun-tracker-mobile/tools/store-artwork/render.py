#!/usr/bin/env python3
"""Renders Sun Tracker's Play listing graphics.

Icon and feature graphic come from the SVGs here (needs `rsvg-convert`). Phone screenshots
are real emulator captures (Pixel 8 class, 1080 × 2400) passed as arguments in listing
order; they are cropped to 1080 × 2160 (Play's 2:1 limit) by removing the status bar and
gesture area, and saved without metadata.

Usage: python3 -I render.py [capture.png ...]
"""
import pathlib
import subprocess
import sys

from PIL import Image

HERE = pathlib.Path(__file__).resolve().parent
OUT = HERE.parent.parent / "androidApp/src/main/play/listings/en-US/graphics"
NAMES = ["01-sky-golden-hour", "02-map-sun-directions-shadow", "03-sun-charts", "04-year-strip", "05-night-sky"]


def svg(source, target, width, height):
    target.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(["rsvg-convert", "-w", str(width), "-h", str(height), "-o", str(target), str(source)], check=True)
    Image.open(target).convert("RGB").save(target)  # Play rejects alpha in the feature graphic.


def main(captures):
    svg(HERE / "icon.svg", OUT / "icon/icon.png", 512, 512)
    svg(HERE / "feature-graphic.svg", OUT / "feature-graphic/feature-graphic.png", 1024, 500)
    shots = OUT / "phone-screenshots"
    shots.mkdir(parents=True, exist_ok=True)
    for name, capture in zip(NAMES, captures):
        image = Image.open(capture).convert("RGB")
        if image.size != (1080, 2400):
            sys.exit(f"{capture}: expected 1080 × 2400, got {image.size}")
        image.crop((0, 120, 1080, 2280)).save(shots / f"{name}.png", optimize=True)


if __name__ == "__main__":
    main(sys.argv[1:])
