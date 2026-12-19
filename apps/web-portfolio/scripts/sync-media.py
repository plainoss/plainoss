#!/usr/bin/env python3
"""Optimize app icons and Play listing screenshots into public/media as compact WebP files."""

from pathlib import Path
from PIL import Image

REPO_ROOT = Path(__file__).resolve().parents[3]
OUT_DIR = Path(__file__).resolve().parents[1] / "public" / "media"

ASSETS = {
    "ar-ruler": {
        "dir": "apps/ar-ruler-mobile/androidApp/src/main/play/listings/en-US/graphics",
        "shots": [
            ("01-camera-distance.png", "1.webp"),
            ("02-measurement-modes.png", "2.webp"),
            ("03-local-history.png", "3.webp"),
            ("04-measurement-units.png", "4.webp"),
        ],
    },
    "sun-tracker": {
        "dir": "apps/sun-tracker-mobile/androidApp/src/main/play/listings/en-US/graphics",
        "shots": [
            ("01-sky-golden-hour.png", "1.webp"),
            ("02-map-sun-directions-shadow.png", "2.webp"),
            ("03-sun-charts.png", "3.webp"),
            ("04-year-strip.png", "4.webp"),
            ("05-night-sky.png", "5.webp"),
        ],
    },
    "speedometer": {
        "dir": "apps/speedometer-mobile/androidApp/src/main/play/listings/en-US/graphics",
        "shots": [
            ("01-live-speed.png", "1.webp"),
            ("02-float-over-navigation.png", "2.webp"),
            ("03-hud-mirror.png", "3.webp"),
            ("04-speed-alert.png", "4.webp"),
            ("05-trip-summary.png", "5.webp"),
        ],
    },
    "plain-tuner": {
        "dir": "apps/guitar-tuner-mobile/androidApp/src/main/play/listings/en-US/graphics",
        "shots": [
            ("01-dial.png", "1.webp"),
            ("02-strobe.png", "2.webp"),
            ("03-dropd.png", "3.webp"),
            ("04-field.png", "4.webp"),
            ("05-trace.png", "5.webp"),
        ],
    },
    "baby-monitor": {
        "dir": "apps/baby-monitor-mobile/androidApp/src/main/play/listings/en-US/graphics",
        "shots": [
            ("1.png", "1.webp"),
            ("2.png", "2.webp"),
            ("3.png", "3.webp"),
            ("4.png", "4.webp"),
        ],
    },
}


def save_webp(src: Path, dst: Path, max_width: int, quality: int) -> int:
    dst.parent.mkdir(parents=True, exist_ok=True)
    with Image.open(src) as im:
        im = im.convert("RGBA" if im.mode in ("RGBA", "LA") else "RGB")
        if im.width > max_width:
            ratio = max_width / im.width
            im = im.resize((max_width, round(im.height * ratio)), Image.LANCZOS)
        im.save(dst, format="WEBP", quality=quality, method=6)
    return dst.stat().st_size


def main() -> None:
    total = 0
    for slug, cfg in ASSETS.items():
        base = REPO_ROOT / cfg["dir"]
        total += save_webp(base / "icon" / "icon.png", OUT_DIR / slug / "icon.webp", 160, 86)
        for src_name, dst_name in cfg["shots"]:
            total += save_webp(
                base / "phone-screenshots" / src_name,
                OUT_DIR / slug / dst_name,
                600,
                82,
            )
    print(f"Wrote optimized WebP media to {OUT_DIR} ({total / 1024:.1f} KB total)")


if __name__ == "__main__":
    main()
