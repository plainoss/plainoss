#!/usr/bin/env python3
"""Optimize app icons and raw app screenshots into public/media as compact WebP files."""

from pathlib import Path
from PIL import Image

REPO_ROOT = Path(__file__).resolve().parents[3]
OUT_DIR = Path(__file__).resolve().parents[1] / "public" / "media"

ASSETS = {
    "ar-ruler": {
        "icon": "apps/ar-ruler-mobile/androidApp/src/main/play/listings/en-US/graphics/icon/icon.png",
        "shots": [
            ("apps/ar-ruler-mobile/iosApp/appstore/en-US/screenshots/iphone-6.9/01-distance.png", "1.webp"),
            ("apps/ar-ruler-mobile/iosApp/appstore/en-US/screenshots/iphone-6.9/02-path.png", "2.webp"),
            ("apps/ar-ruler-mobile/iosApp/appstore/en-US/screenshots/iphone-6.9/05-history.png", "3.webp"),
            ("apps/ar-ruler-mobile/iosApp/appstore/en-US/screenshots/iphone-6.9/03-area.png", "4.webp"),
        ],
    },
    "sun-tracker": {
        "icon": "apps/sun-tracker-mobile/androidApp/src/main/play/listings/en-US/graphics/icon/icon.png",
        "shots": [
            ("apps/sun-tracker-mobile/androidApp/src/main/play/listings/en-US/graphics/phone-screenshots/01-sky-golden-hour.png", "1.webp"),
            ("apps/sun-tracker-mobile/androidApp/src/main/play/listings/en-US/graphics/phone-screenshots/02-map-sun-directions-shadow.png", "2.webp"),
            ("apps/sun-tracker-mobile/androidApp/src/main/play/listings/en-US/graphics/phone-screenshots/03-sun-charts.png", "3.webp"),
            ("apps/sun-tracker-mobile/androidApp/src/main/play/listings/en-US/graphics/phone-screenshots/04-year-strip.png", "4.webp"),
            ("apps/sun-tracker-mobile/androidApp/src/main/play/listings/en-US/graphics/phone-screenshots/05-night-sky.png", "5.webp"),
        ],
    },
    "speedometer": {
        "icon": "apps/speedometer-mobile/androidApp/src/main/play/listings/en-US/graphics/icon/icon.png",
        "shots": [
            ("apps/speedometer-mobile/androidApp/src/main/play/listings/en-US/graphics/phone-screenshots/01-live-speed.png", "1.webp"),
            ("apps/speedometer-mobile/androidApp/src/main/play/listings/en-US/graphics/phone-screenshots/02-float-over-navigation.png", "2.webp"),
            ("apps/speedometer-mobile/androidApp/src/main/play/listings/en-US/graphics/phone-screenshots/03-hud-mirror.png", "3.webp"),
            ("apps/speedometer-mobile/androidApp/src/main/play/listings/en-US/graphics/phone-screenshots/04-speed-alert.png", "4.webp"),
            ("apps/speedometer-mobile/androidApp/src/main/play/listings/en-US/graphics/phone-screenshots/05-trip-summary.png", "5.webp"),
        ],
    },
    "plain-tuner": {
        "icon": "apps/guitar-tuner-mobile/androidApp/src/main/play/listings/en-US/graphics/icon/icon.png",
        "shots": [
            ("apps/guitar-tuner-mobile/iosApp/appstore/en-US/screenshots/iphone-6.9/01-dial.png", "1.webp"),
            ("apps/guitar-tuner-mobile/iosApp/appstore/en-US/screenshots/iphone-6.9/02-strobe.png", "2.webp"),
            ("apps/guitar-tuner-mobile/iosApp/appstore/en-US/screenshots/iphone-6.9/05-dropd.png", "3.webp"),
            ("apps/guitar-tuner-mobile/iosApp/appstore/en-US/screenshots/iphone-6.9/03-field.png", "4.webp"),
            ("apps/guitar-tuner-mobile/iosApp/appstore/en-US/screenshots/iphone-6.9/04-trace.png", "5.webp"),
        ],
    },
    "baby-monitor": {
        "icon": "apps/baby-monitor-mobile/androidApp/src/main/play/listings/en-US/graphics/icon/icon.png",
        "shots": [
            ("apps/baby-monitor-mobile/androidApp/src/test/roborazzi/debug/app.plainoss.babymonitor.ui.BabyMonitorRoborazziTest.captureParentMonitoringMoonlight.png", "1.webp"),
            ("apps/baby-monitor-mobile/iosApp/appstore/en-US/screenshots/iphone-6.9/04-parent-alert-horizon.png", "2.webp"),
            ("apps/baby-monitor-mobile/androidApp/src/test/roborazzi/debug/app.plainoss.babymonitor.ui.BabyMonitorRoborazziTest.captureParentVideoWatching.png", "3.webp"),
            ("apps/baby-monitor-mobile/iosApp/appstore/en-US/screenshots/iphone-6.9/02-nursery-pair.png", "4.webp"),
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
        total += save_webp(REPO_ROOT / cfg["icon"], OUT_DIR / slug / "icon.webp", 160, 86)
        for src_path, dst_name in cfg["shots"]:
            total += save_webp(
                REPO_ROOT / src_path,
                OUT_DIR / slug / dst_name,
                600,
                82,
            )
    print(f"Wrote optimized WebP media to {OUT_DIR} ({total / 1024:.1f} KB total)")


if __name__ == "__main__":
    main()
